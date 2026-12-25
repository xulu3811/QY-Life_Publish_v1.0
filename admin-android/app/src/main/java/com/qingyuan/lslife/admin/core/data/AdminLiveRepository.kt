package com.qingyuan.lslife.admin.core.data

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.qingyuan.lslife.admin.core.model.*
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.realtime.AdminRealtimeManager
import com.qingyuan.lslife.admin.core.security.AdminClientCertManager
import com.qingyuan.lslife.admin.core.security.SecureVault
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 持久化离线优先实时快照：
 * 冷启动 0ms 反序列化至内存 StateFlow，实现原生 Android「秒开即见实时动态，切页零白屏零刷新条」。
 */
@Serializable
data class AdminLiveSnapshot(
    val dashboard: DashboardData? = null,
    val serverResp: ServerSecurityResponse? = null,
    val serviceResp: ServiceStatusResponse? = null,
    val alertsSummary: OpsAlertsSummary? = null,
    val securityOverview: SecurityCenterOverviewDto? = null,
    val publishPolicy: PublishPolicyDto? = null,
    val publishedPostsTotal: Int? = null,
    val publishedPostsMeta: PublishedPostsMetaDto? = null,
    val publishedPostsFirstPage: PublishedPostsPageDto? = null,
    val recentEvents: List<AdminRealtimeEvent> = emptyList(),
    val wechatQr: WechatQrConfig? = null,
    val pendingOrders: List<PaymentOrderItem> = emptyList(),
    val pendingPosts: List<AdminPostItem> = emptyList(),
    val pendingKyc: List<AdminKycItem> = emptyList(),
    val pendingMerchants: List<MerchantCertItem> = emptyList(),
    val pendingReports: List<ReportItem> = emptyList(),
    val lastSyncedAtMs: Long = 0L,
)

/**
 * 原生 Android 单一事实源实时数据引擎（Offline-First + WSS 推送驱动 + 前台静默保活脉冲）：
 * 1. 构造阶段 0ms 同步读取本地最新快照，冷启动与 Tab 切换瞬间出图，彻底告别网页式刷新白屏；
 * 2. 监听 WSS 实时推送事件（收款、待审、运维告警、发布策略），毫秒级写入动态流并后台静默增量同步；
 * 3. 绑定 ProcessLifecycleOwner：App 在前台时每 15 秒静默脉冲刷新核心遥测，切入后台自动停脉冲省电，由哨兵 WSS 接管。
 */
@Singleton
class AdminLiveRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val api: AdminApiService,
    private val vault: SecureVault,
    private val certManager: AdminClientCertManager,
    private val realtimeManager: AdminRealtimeManager,
    private val json: Json,
) : DefaultLifecycleObserver {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val coreSyncInFlight = AtomicBoolean(false)
    private val fullWarmInFlight = AtomicBoolean(false)

    @Volatile
    private var lastCoreSyncMs: Long = 0L

    @Volatile
    private var isInForeground: Boolean = false

    private var foregroundPulseJob: Job? = null
    private var lifecycleAttached = AtomicBoolean(false)

    private val _snapshot = MutableStateFlow(loadDiskSnapshot())
    val snapshot: StateFlow<AdminLiveSnapshot> = _snapshot.asStateFlow()

    /** 仅在用户主动手动刷新时短暂置 true；静默实时同步绝不触发进度条闪烁 */
    private val _manualRefreshing = MutableStateFlow(false)
    val manualRefreshing: StateFlow<Boolean> = _manualRefreshing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    init {
        // 监听实时 WSS 推送：立即写入动态流并静默更新对应模块数据
        scope.launch {
            realtimeManager.incomingEvents.collect { ev ->
                recordIncomingEvent(ev)
                syncCoreSilently(force = true)
                refreshApprovalsSilently()
            }
        }
        // 监听发布实名开关广播：毫秒级同步管控面板与本地快照
        scope.launch {
            realtimeManager.publishPolicyUpdates.collect { policy ->
                updateSnapshot { it.copy(publishPolicy = policy) }
            }
        }
        // WSS 建连或重连成功后，立刻静默拉取全量最新状态保持数据温热
        scope.launch {
            realtimeManager.connected.collect { isConnected ->
                if (isConnected) {
                    syncCoreSilently(force = false)
                }
            }
        }
    }

    fun attachProcessLifecycle() {
        if (lifecycleAttached.compareAndSet(false, true)) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        isInForeground = true
        if (canSync()) {
            syncCoreSilently(force = false)
            startForegroundPulse()
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        isInForeground = false
        foregroundPulseJob?.cancel()
        foregroundPulseJob = null
    }

    fun clearError() {
        _lastError.value = null
    }

    private fun canSync(): Boolean =
        !vault.cachedToken.isNullOrBlank() && certManager.status.value.bound

    private fun startForegroundPulse() {
        if (foregroundPulseJob?.isActive == true) return
        foregroundPulseJob = scope.launch {
            while (isActive && isInForeground) {
                delay(FOREGROUND_PULSE_MS)
                if (isInForeground && canSync()) {
                    syncCoreSilently(force = true)
                }
            }
        }
    }

    /** 登录后 / 哨兵启动时全量静默预热所有 5 个面板所需数据，让每次切页 0ms 出图 */
    fun warmUpAllSilently() {
        if (!canSync()) return
        if (isInForeground) startForegroundPulse()
        if (!fullWarmInFlight.compareAndSet(false, true)) return

        scope.launch {
            try {
                supervisorScope {
                    val dashDef = async { runCatching { api.getDashboard().data }.getOrNull() }
                    val srvDef = async { runCatching { api.getServerSecurity().data }.getOrNull() }
                    val svcDef = async { runCatching { api.getServiceStatus().data }.getOrNull() }
                    val alertsDef = async { runCatching { api.getOpsAlerts().data }.getOrNull() }
                    val secDef = async { runCatching { api.getSecurityCenterOverview().data }.getOrNull() }
                    val policyDef = async { runCatching { api.getPublishPolicy().data }.getOrNull() }
                    val metaDef = async { runCatching { api.getPublishedPostsMeta().data }.getOrNull() }
                    val postsDef = async { runCatching { api.getPublishedPosts(status = "PUBLISHED", page = 1, pageSize = 20).data }.getOrNull() }
                    val eventsDef = async { runCatching { api.getUnreadEvents(sinceSeq = 0, limit = 25).data }.getOrNull() }
                    val qrDef = async { runCatching { api.getWechatQr().data }.getOrNull() }
                    val ordersDef = async { runCatching { api.getPaymentOrders(status = "AWAITING_VERIFY").data?.items }.getOrNull() }
                    val auditPostsDef = async { runCatching { api.getPosts(status = "PENDING_MANUAL").data?.items }.getOrNull() }
                    val kycDef = async { runCatching { api.getKycRecords(status = "PENDING").data?.items }.getOrNull() }
                    val merchantsDef = async { runCatching { api.getMerchantCerts(status = "PENDING_REVIEW").data }.getOrNull() }
                    val reportsDef = async { runCatching { api.getReports(status = "PENDING").data }.getOrNull() }

                    val dash = dashDef.await()
                    val srv = srvDef.await()
                    val svc = svcDef.await()
                    val alerts = alertsDef.await()
                    val sec = secDef.await()
                    val policy = policyDef.await()
                    val meta = metaDef.await()
                    val pubPosts = postsDef.await()
                    val unread = eventsDef.await()
                    val qr = qrDef.await()
                    val orders = ordersDef.await()
                    val auditPosts = auditPostsDef.await()
                    val kyc = kycDef.await()
                    val merchants = merchantsDef.await()
                    val reports = reportsDef.await()

                    val now = System.currentTimeMillis()
                    lastCoreSyncMs = now
                    updateSnapshot { cur ->
                        val mergedEvents = mergeEvents(cur.recentEvents, unread?.events.orEmpty())
                        cur.copy(
                            dashboard = dash ?: cur.dashboard,
                            serverResp = srv ?: cur.serverResp,
                            serviceResp = svc ?: cur.serviceResp,
                            alertsSummary = alerts ?: cur.alertsSummary,
                            securityOverview = sec ?: cur.securityOverview,
                            publishPolicy = policy ?: cur.publishPolicy,
                            publishedPostsTotal = pubPosts?.stats?.totalPublished ?: cur.publishedPostsTotal,
                            publishedPostsMeta = meta ?: cur.publishedPostsMeta,
                            publishedPostsFirstPage = pubPosts ?: cur.publishedPostsFirstPage,
                            recentEvents = mergedEvents,
                            wechatQr = qr ?: cur.wechatQr,
                            pendingOrders = orders ?: cur.pendingOrders,
                            pendingPosts = auditPosts ?: cur.pendingPosts,
                            pendingKyc = kyc ?: cur.pendingKyc,
                            pendingMerchants = merchants ?: cur.pendingMerchants,
                            pendingReports = reports ?: cur.pendingReports,
                            lastSyncedAtMs = now,
                        )
                    }
                    if (unread != null) {
                        realtimeManager.updateCountsFromWarmup(unread.pendingCounts, alerts?.activeCount)
                    }
                }
            } finally {
                fullWarmInFlight.set(false)
            }
        }
    }

    /** 轻量核心实时同步（驾驶舱 + 宿主机 + 程序服务 + 告警 + 实时动态流），默认无感静默 */
    fun syncCoreSilently(force: Boolean = false, showManualSpinner: Boolean = false) {
        if (!canSync()) return
        val now = System.currentTimeMillis()
        if (!force && (now - lastCoreSyncMs) < MIN_CORE_SYNC_INTERVAL_MS && _snapshot.value.dashboard != null) {
            return
        }
        if (!coreSyncInFlight.compareAndSet(false, true)) return

        scope.launch {
            if (showManualSpinner) _manualRefreshing.value = true
            try {
                supervisorScope {
                    val dashDef = async { runCatching { api.getDashboard().data }.getOrNull() }
                    val srvDef = async { runCatching { api.getServerSecurity().data }.getOrNull() }
                    val svcDef = async { runCatching { api.getServiceStatus().data }.getOrNull() }
                    val alertsDef = async { runCatching { api.getOpsAlerts().data }.getOrNull() }
                    val eventsDef = async { runCatching { api.getUnreadEvents(sinceSeq = 0, limit = 25).data }.getOrNull() }

                    val dash = dashDef.await()
                    val srv = srvDef.await()
                    val svc = svcDef.await()
                    val alerts = alertsDef.await()
                    val unread = eventsDef.await()

                    if (dash != null || srv != null || svc != null || alerts != null) {
                        val syncedAt = System.currentTimeMillis()
                        lastCoreSyncMs = syncedAt
                        _lastError.value = null
                        updateSnapshot { cur ->
                            cur.copy(
                                dashboard = dash ?: cur.dashboard,
                                serverResp = srv ?: cur.serverResp,
                                serviceResp = svc ?: cur.serviceResp,
                                alertsSummary = alerts ?: cur.alertsSummary,
                                recentEvents = mergeEvents(cur.recentEvents, unread?.events.orEmpty()),
                                lastSyncedAtMs = syncedAt,
                            )
                        }
                        if (unread != null) {
                            realtimeManager.updateCountsFromWarmup(unread.pendingCounts, alerts?.activeCount)
                        }
                    } else if (showManualSpinner) {
                        _lastError.value = "未能连接至服务器，当前展示为本地缓存快照"
                    }
                }
            } finally {
                coreSyncInFlight.set(false)
                if (showManualSpinner) _manualRefreshing.value = false
            }
        }
    }

    /** 后台静默更新审批待办队列，保证用户点开审批页或点击通知立即看到新工单 */
    fun refreshApprovalsSilently() {
        if (!canSync()) return
        scope.launch {
            supervisorScope {
                val qrDef = async { runCatching { api.getWechatQr().data }.getOrNull() }
                val ordersDef = async { runCatching { api.getPaymentOrders(status = "AWAITING_VERIFY").data?.items }.getOrNull() }
                val postsDef = async { runCatching { api.getPosts(status = "PENDING_MANUAL").data?.items }.getOrNull() }
                val kycDef = async { runCatching { api.getKycRecords(status = "PENDING").data?.items }.getOrNull() }
                val merchantsDef = async { runCatching { api.getMerchantCerts(status = "PENDING_REVIEW").data }.getOrNull() }
                val reportsDef = async { runCatching { api.getReports(status = "PENDING").data }.getOrNull() }

                val qr = qrDef.await()
                val orders = ordersDef.await()
                val posts = postsDef.await()
                val kyc = kycDef.await()
                val merchants = merchantsDef.await()
                val reports = reportsDef.await()

                updateSnapshot { cur ->
                    cur.copy(
                        wechatQr = qr ?: cur.wechatQr,
                        pendingOrders = orders ?: cur.pendingOrders,
                        pendingPosts = posts ?: cur.pendingPosts,
                        pendingKyc = kyc ?: cur.pendingKyc,
                        pendingMerchants = merchants ?: cur.pendingMerchants,
                        pendingReports = reports ?: cur.pendingReports,
                    )
                }
            }
        }
    }

    fun updateSecurityOverviewCache(overview: SecurityCenterOverviewDto) {
        updateSnapshot { it.copy(securityOverview = overview, lastSyncedAtMs = System.currentTimeMillis()) }
    }

    fun updateLatestScanCache(report: SecurityScanReportDto) {
        updateSnapshot { cur ->
            val prev = cur.securityOverview ?: SecurityCenterOverviewDto()
            val history = (listOf(report) + prev.scanHistory.filterNot { it.id == report.id }).take(10)
            cur.copy(securityOverview = prev.copy(latestScan = report, scanHistory = history))
        }
    }

    fun updateOptimizePreviewCache(preview: SystemOptimizationPreviewDto) {
        updateSnapshot { cur ->
            val prev = cur.securityOverview ?: SecurityCenterOverviewDto()
            cur.copy(securityOverview = prev.copy(optimizePreview = preview))
        }
    }

    fun updatePublishPolicyCache(policy: PublishPolicyDto) {
        updateSnapshot { it.copy(publishPolicy = policy) }
    }

    fun updatePublishedPostsCache(
        meta: PublishedPostsMetaDto? = null,
        firstPage: PublishedPostsPageDto? = null,
    ) {
        updateSnapshot { cur ->
            cur.copy(
                publishedPostsMeta = meta ?: cur.publishedPostsMeta,
                publishedPostsFirstPage = firstPage ?: cur.publishedPostsFirstPage,
                publishedPostsTotal = firstPage?.stats?.totalPublished ?: cur.publishedPostsTotal,
            )
        }
    }

    fun updateApprovalsCache(
        wechatQr: WechatQrConfig? = null,
        pendingOrders: List<PaymentOrderItem>? = null,
        pendingPosts: List<AdminPostItem>? = null,
        pendingKyc: List<AdminKycItem>? = null,
        pendingMerchants: List<MerchantCertItem>? = null,
        pendingReports: List<ReportItem>? = null,
    ) {
        updateSnapshot { cur ->
            cur.copy(
                wechatQr = wechatQr ?: cur.wechatQr,
                pendingOrders = pendingOrders ?: cur.pendingOrders,
                pendingPosts = pendingPosts ?: cur.pendingPosts,
                pendingKyc = pendingKyc ?: cur.pendingKyc,
                pendingMerchants = pendingMerchants ?: cur.pendingMerchants,
                pendingReports = pendingReports ?: cur.pendingReports,
            )
        }
    }

    private fun recordIncomingEvent(ev: AdminRealtimeEvent) {
        updateSnapshot { cur ->
            cur.copy(
                recentEvents = mergeEvents(cur.recentEvents, listOf(ev)),
                lastSyncedAtMs = System.currentTimeMillis(),
            )
        }
    }

    private fun mergeEvents(
        existing: List<AdminRealtimeEvent>,
        incoming: List<AdminRealtimeEvent>,
    ): List<AdminRealtimeEvent> {
        if (incoming.isEmpty()) return existing
        val map = LinkedHashMap<String, AdminRealtimeEvent>()
        (incoming + existing).forEach { ev ->
            val key = ev.id.ifBlank { "${ev.type}_${ev.seq}" }
            if (!map.containsKey(key)) map[key] = ev
        }
        return map.values
            .sortedWith(compareByDescending<AdminRealtimeEvent> { it.seq }.thenByDescending { it.createdAt })
            .take(MAX_RECENT_EVENTS)
    }

    private fun updateSnapshot(transform: (AdminLiveSnapshot) -> AdminLiveSnapshot) {
        val next = transform(_snapshot.value)
        _snapshot.value = next
        persistDiskSnapshotAsync(next)
    }

    private fun loadDiskSnapshot(): AdminLiveSnapshot {
        val raw = prefs.getString(KEY_SNAPSHOT_JSON, null) ?: return AdminLiveSnapshot()
        return runCatching { json.decodeFromString<AdminLiveSnapshot>(raw) }
            .getOrDefault(AdminLiveSnapshot())
    }

    private fun persistDiskSnapshotAsync(snap: AdminLiveSnapshot) {
        scope.launch {
            runCatching {
                prefs.edit().putString(KEY_SNAPSHOT_JSON, json.encodeToString(snap)).apply()
            }
        }
    }

    fun clearOnLogout() {
        foregroundPulseJob?.cancel()
        foregroundPulseJob = null
        lastCoreSyncMs = 0L
        _snapshot.value = AdminLiveSnapshot()
        _lastError.value = null
        prefs.edit().remove(KEY_SNAPSHOT_JSON).apply()
    }

    companion object {
        private const val PREFS_NAME = "qy_admin_live_snapshot_v1"
        private const val KEY_SNAPSHOT_JSON = "snapshot_json"
        private const val FOREGROUND_PULSE_MS = 15_000L
        private const val MIN_CORE_SYNC_INTERVAL_MS = 4_000L
        private const val MAX_RECENT_EVENTS = 25
    }
}

package com.qingyuan.lslife.admin.feature.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.model.AdminRealtimeEvent
import com.qingyuan.lslife.admin.core.model.DashboardData
import com.qingyuan.lslife.admin.core.model.ServerSecuritySnapshot
import com.qingyuan.lslife.admin.core.model.ServiceStatusSnapshot
import com.qingyuan.lslife.admin.core.model.TrendPoint
import com.qingyuan.lslife.admin.core.service.BatteryWhitelistHelper
import com.qingyuan.lslife.admin.feature.manage.ManageSubPage
import com.qingyuan.lslife.admin.ui.components.CompactMetricTile
import com.qingyuan.lslife.admin.ui.components.FeedbackBanner
import com.qingyuan.lslife.admin.ui.components.MetricProgressBar
import com.qingyuan.lslife.admin.ui.components.SectionCard
import com.qingyuan.lslife.admin.ui.components.SectionHeader
import com.qingyuan.lslife.admin.ui.components.StatusPill
import com.qingyuan.lslife.admin.ui.components.formatIsoCompact
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Locale
import javax.inject.Inject

data class DashboardUiState(
    val loading: Boolean = false,
    val dashboard: DashboardData? = null,
    val serverSnap: ServerSecuritySnapshot? = null,
    val serviceSnap: ServiceStatusSnapshot? = null,
    val serverAlerts: Int = 0,
    val serviceAlerts: Int = 0,
    val recentEvents: List<AdminRealtimeEvent> = emptyList(),
    val lastSyncedAtMs: Long = 0L,
    val error: String? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val liveRepo: AdminLiveRepository,
) : ViewModel() {

    val state: StateFlow<DashboardUiState> = combine(
        liveRepo.snapshot,
        liveRepo.manualRefreshing,
        liveRepo.lastError,
    ) { snap, manualRefreshing, err ->
        DashboardUiState(
            loading = manualRefreshing || snap.dashboard == null,
            dashboard = snap.dashboard,
            serverSnap = snap.serverResp?.snapshot,
            serviceSnap = snap.serviceResp?.snapshot,
            serverAlerts = snap.serverResp?.alerts?.size ?: 0,
            serviceAlerts = snap.serviceResp?.alerts?.size ?: 0,
            recentEvents = snap.recentEvents,
            lastSyncedAtMs = snap.lastSyncedAtMs,
            error = err,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = liveRepo.snapshot.value.let { snap ->
            DashboardUiState(
                loading = snap.dashboard == null,
                dashboard = snap.dashboard,
                serverSnap = snap.serverResp?.snapshot,
                serviceSnap = snap.serviceResp?.snapshot,
                serverAlerts = snap.serverResp?.alerts?.size ?: 0,
                serviceAlerts = snap.serviceResp?.alerts?.size ?: 0,
                recentEvents = snap.recentEvents,
                lastSyncedAtMs = snap.lastSyncedAtMs,
            )
        }
    )

    init {
        // 静默增量同步，已有本地快照时 0ms 直接渲染，绝不闪烁白屏或进度条
        liveRepo.syncCoreSilently(force = false, showManualSpinner = false)
    }

    fun clearError() {
        liveRepo.clearError()
    }

    fun refresh(manual: Boolean = true) {
        liveRepo.syncCoreSilently(force = true, showManualSpinner = manual)
    }
}

@Composable
fun DashboardScreen(
    onJumpApproval: (subTab: Int) -> Unit,
    onJumpOps: (subTab: Int) -> Unit,
    onJumpManage: (subPage: ManageSubPage) -> Unit,
    onJumpRoute: (route: String) -> Unit = {},
    onRefreshBadges: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var batteryIgnored by remember { mutableStateOf(BatteryWhitelistHelper.isIgnoringBatteryOptimizations(context)) }
    var nowTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000L)
            nowTickMs = System.currentTimeMillis()
        }
    }

    val freshnessText = remember(state.lastSyncedAtMs, nowTickMs) {
        if (state.lastSyncedAtMs <= 0L) "实时连接中"
        else {
            val sec = ((nowTickMs - state.lastSyncedAtMs) / 1000L).coerceAtLeast(0L)
            when {
                sec < 10L -> "实时 · 刚刚"
                sec < 60L -> "实时 · ${sec}秒前"
                sec < 3600L -> "更新于 ${sec / 60}分钟前"
                else -> "更新于 ${sec / 3600}小时前"
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FeedbackBanner(message = state.error, isError = true, onDismiss = { viewModel.clearError() })
        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // 1. 紧凑实时在线条 + 刷新操作
            item {
                val online = state.dashboard?.online
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surface,
                    border = BorderStroke(0.8.dp, scheme.outlineVariant.copy(alpha = 0.85f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(scheme.secondary)
                            )
                            Text(
                                text = if (online != null) {
                                    "在线 ${online.onlineUsers} 用户 · ${online.onlineAdmins} 管理 · $freshnessText"
                                } else {
                                    "正在同步实时运营态势..."
                                },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = scheme.primaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    batteryIgnored = BatteryWhitelistHelper.isIgnoringBatteryOptimizations(context)
                                    viewModel.refresh()
                                    onRefreshBadges()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = scheme.primary, modifier = Modifier.size(13.dp))
                                Text("刷新", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = scheme.primary)
                            }
                        }
                    }
                }
            }

            // 国产手机保活白名单提示卡（紧凑一行式）
            if (!batteryIgnored) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.tertiaryContainer,
                        border = BorderStroke(0.8.dp, scheme.tertiary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.BatteryChargingFull,
                                contentDescription = null,
                                tint = scheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "开启后台电池白名单，防锁屏漏收弹窗",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = scheme.onTertiaryContainer
                                )
                                Text(
                                    BatteryWhitelistHelper.vendorKeepAliveHint(),
                                    fontSize = 10.5.sp,
                                    color = scheme.onTertiaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = scheme.tertiary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        BatteryWhitelistHelper.requestIgnoreBatteryOptimizations(context)
                                        batteryIgnored = BatteryWhitelistHelper.isIgnoringBatteryOptimizations(context)
                                    }
                            ) {
                                Text(
                                    "去开启",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onTertiary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. 2×2 可点击下钻 KPI 便当网格
            state.dashboard?.let { d ->
                item {
                    val firstPendingQueue = when {
                        d.details.payments > 0 -> 0
                        d.details.posts > 0 -> 1
                        d.details.kyc > 0 -> 2
                        d.details.merchants > 0 -> 3
                        d.details.reports > 0 -> 4
                        else -> 1
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KpiBentoCard(
                                title = "累计用户",
                                value = "${d.totalUsers}",
                                sub = "今日 +${d.newUsers} · 实名 ${d.kycPercentage}%",
                                icon = Icons.Filled.Group,
                                iconTint = scheme.primary,
                                iconBg = scheme.primaryContainer,
                                modifier = Modifier.weight(1f),
                                onClick = { onJumpManage(ManageSubPage.USERS) }
                            )
                            KpiBentoCard(
                                title = "今日信息发布",
                                value = "${d.todayPosts}",
                                sub = "会员 ${d.totalMembers} · 蓝V ${d.verifiedMerchants}",
                                icon = Icons.Filled.Storefront,
                                iconTint = scheme.secondary,
                                iconBg = scheme.secondaryContainer,
                                modifier = Modifier.weight(1f),
                                onClick = { onJumpManage(ManageSubPage.PUBLISHED_POSTS) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KpiBentoCard(
                                title = "累计核销营收",
                                value = "¥${String.format(Locale.US, "%.2f", d.revenue)}",
                                sub = "待核销收款 ${d.details.payments} 笔",
                                icon = Icons.Filled.AccountBalanceWallet,
                                iconTint = scheme.tertiary,
                                iconBg = scheme.tertiaryContainer,
                                modifier = Modifier.weight(1f),
                                onClick = { onJumpApproval(0) }
                            )
                            KpiBentoCard(
                                title = "待审批积压",
                                value = "${d.pendingReviews}",
                                sub = if (d.pendingReviews > 0) "点击立即前往处理" else "当前全队列零积压",
                                icon = Icons.AutoMirrored.Filled.FactCheck,
                                iconTint = if (d.pendingReviews > 0) scheme.error else scheme.secondary,
                                iconBg = if (d.pendingReviews > 0) scheme.errorContainer else scheme.secondaryContainer,
                                highlightError = d.pendingReviews > 0,
                                modifier = Modifier.weight(1f),
                                onClick = { onJumpApproval(firstPendingQueue) }
                            )
                        }
                    }
                }

                // 3. 均分 5 列对称快办队列坞（彻底消除 3+2 错位）
                item {
                    SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                        SectionHeader(
                            title = "待审批与核销队列",
                            icon = Icons.AutoMirrored.Filled.FactCheck,
                            trailing = {
                                StatusPill(
                                    text = if (d.pendingReviews > 0) "待办 ${d.pendingReviews}" else "全部清空",
                                    containerColor = if (d.pendingReviews > 0) scheme.errorContainer else scheme.secondaryContainer,
                                    contentColor = if (d.pendingReviews > 0) scheme.onErrorContainer else scheme.onSecondaryContainer
                                )
                            }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QueueDockTile("收款", d.details.payments, Icons.Filled.QrCode2, true, Modifier.weight(1f)) { onJumpApproval(0) }
                            QueueDockTile("信息", d.details.posts, Icons.AutoMirrored.Filled.Article, false, Modifier.weight(1f)) { onJumpApproval(1) }
                            QueueDockTile("实名", d.details.kyc, Icons.Filled.Badge, false, Modifier.weight(1f)) { onJumpApproval(2) }
                            QueueDockTile("蓝V", d.details.merchants, Icons.Filled.Store, false, Modifier.weight(1f)) { onJumpApproval(3) }
                            QueueDockTile("举报", d.details.reports, Icons.Filled.Flag, true, Modifier.weight(1f)) { onJumpApproval(4) }
                        }
                    }
                }

                // 4. 升级版 7 日业务趋势面积折线图（带刻度、汇总与渐变填充）
                if (d.trendData.isNotEmpty()) {
                    item {
                        val sumPosts = d.trendData.sumOf { it.posts }
                        val sumUsers = d.trendData.sumOf { it.newUsers }
                        SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                            SectionHeader(
                                title = "近 7 日业务趋势",
                                icon = Icons.AutoMirrored.Filled.ShowChart,
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        LegendDot("发布 $sumPosts", scheme.primary)
                                        LegendDot("新增 $sumUsers", scheme.secondary)
                                    }
                                }
                            )
                            TrendAreaChart(points = d.trendData)
                        }
                    }
                }
            }

            // 4.5 实时动态与预警流（打开即可看到最新实时推送动态，点击直达处理）
            item {
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 7.dp) {
                    SectionHeader(
                        title = "实时动态与预警流",
                        icon = Icons.Filled.NotificationsActive,
                        iconTint = scheme.primary,
                        iconContainer = scheme.primaryContainer.copy(alpha = 0.7f),
                        trailing = {
                            StatusPill(
                                text = if (state.recentEvents.isEmpty()) "平稳值守" else "最近 ${state.recentEvents.size} 条",
                                containerColor = scheme.surfaceVariant,
                                contentColor = scheme.onSurfaceVariant
                            )
                        }
                    )
                    if (state.recentEvents.isEmpty()) {
                        Text(
                            text = "全站运行平稳 · WSS 实时监听新工单、收款核销与服务器故障",
                            fontSize = 11.5.sp,
                            color = scheme.onSurfaceVariant
                        )
                    } else {
                        Column {
                            state.recentEvents.take(5).forEachIndexed { idx, ev ->
                                if (idx > 0) {
                                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
                                }
                                val isDanger = ev.severity == "CRITICAL" || ev.channel == "OPS_CRITICAL"
                                val isWarn = ev.severity == "WARNING" || ev.channel == "PAYMENT_URGENT"
                                val dotColor = when {
                                    isDanger -> scheme.error
                                    isWarn -> scheme.tertiary
                                    else -> scheme.primary
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpRoute(ev.route) }
                                        .padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = ev.title,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                            )
                                            Text(
                                                text = formatIsoCompact(ev.createdAt),
                                                fontSize = 10.sp,
                                                color = scheme.onSurfaceVariant
                                            )
                                        }
                                        if (ev.body.isNotBlank()) {
                                            Text(
                                                text = ev.body,
                                                fontSize = 11.sp,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. 服务器与程序服务实时态势（3列资源进度 + 4列均分链路指标 + 紧凑双快捷入口）
            item {
                val srv = state.serverSnap
                val svc = state.serviceSnap
                val totalOpsAlerts = state.serverAlerts + state.serviceAlerts
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 9.dp) {
                    SectionHeader(
                        title = "服务器与服务实时态势",
                        icon = if (totalOpsAlerts > 0) Icons.Filled.Warning else Icons.Filled.Security,
                        iconTint = if (totalOpsAlerts > 0) scheme.error else scheme.secondary,
                        iconContainer = if (totalOpsAlerts > 0) scheme.errorContainer else scheme.secondaryContainer,
                        trailing = {
                            StatusPill(
                                text = if (totalOpsAlerts > 0) "预警 $totalOpsAlerts 项" else "全链路健康",
                                containerColor = if (totalOpsAlerts > 0) scheme.errorContainer else scheme.secondaryContainer,
                                contentColor = if (totalOpsAlerts > 0) scheme.onErrorContainer else scheme.onSecondaryContainer,
                                dotColor = if (totalOpsAlerts > 0) scheme.error else scheme.secondary
                            )
                        }
                    )

                    if (srv != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            MiniGaugeTile(
                                title = "CPU",
                                pctText = "${srv.cpu.usagePct}%",
                                sub = "负载 ${srv.cpu.load1m}",
                                ratio = (srv.cpu.usagePct / 100.0).toFloat(),
                                isDanger = srv.cpu.loadPerCore >= 2.5,
                                isWarn = srv.cpu.loadPerCore >= 1.5,
                                modifier = Modifier.weight(1f)
                            )
                            MiniGaugeTile(
                                title = "内存",
                                pctText = "${srv.memory.usagePct}%",
                                sub = "${srv.memory.usedMb}/${srv.memory.totalMb}M",
                                ratio = (srv.memory.usagePct / 100.0).toFloat(),
                                isDanger = srv.memory.usagePct >= 92,
                                isWarn = srv.memory.usagePct >= 80,
                                modifier = Modifier.weight(1f)
                            )
                            MiniGaugeTile(
                                title = "磁盘",
                                pctText = "${srv.disk.usagePct}%",
                                sub = "剩 ${srv.disk.freeGb}G",
                                ratio = (srv.disk.usagePct / 100.0).toFloat(),
                                isDanger = srv.disk.usagePct >= 90,
                                isWarn = srv.disk.usagePct >= 80,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (svc != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompactMetricTile(
                                label = "PostgreSQL",
                                value = if (svc.postgres.available) "${svc.postgres.latencyMs ?: "-"}ms" else "离线",
                                containerColor = if (svc.postgres.available) scheme.secondaryContainer.copy(alpha = 0.6f) else scheme.errorContainer,
                                valueColor = if (svc.postgres.available) scheme.onSecondaryContainer else scheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            CompactMetricTile(
                                label = "Redis",
                                value = if (svc.redis.available) "${svc.redis.latencyMs ?: "-"}ms" else "降级",
                                containerColor = if (svc.redis.available) scheme.secondaryContainer.copy(alpha = 0.6f) else scheme.tertiaryContainer,
                                valueColor = if (svc.redis.available) scheme.onSecondaryContainer else scheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            CompactMetricTile(
                                label = "V8 堆内存",
                                value = "${svc.api.heapUsagePct}%",
                                containerColor = scheme.primaryContainer.copy(alpha = 0.55f),
                                valueColor = scheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            CompactMetricTile(
                                label = "TLS 证书",
                                value = "${svc.nginx.tls.daysRemaining ?: "-"}天",
                                containerColor = scheme.surfaceVariant.copy(alpha = 0.7f),
                                valueColor = scheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { onJumpOps(0) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "服务器安全" + (srv?.let { " · 封禁${it.intrusion.fail2banBans24h}" } ?: ""),
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilledTonalButton(
                            onClick = { onJumpOps(1) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                        ) {
                            Icon(Icons.Filled.MonitorHeart, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("程序服务状态", fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiBentoCard(
    title: String,
    value: String,
    sub: String,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    modifier: Modifier = Modifier,
    highlightError: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (highlightError) scheme.errorContainer.copy(alpha = 0.75f) else scheme.surface,
        border = BorderStroke(
            0.8.dp,
            if (highlightError) scheme.error.copy(alpha = 0.35f) else scheme.outlineVariant.copy(alpha = 0.85f)
        ),
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(iconBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = title,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (highlightError) scheme.onErrorContainer else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(15.dp)
                )
            }

            Text(
                text = value,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (highlightError) scheme.error else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = sub,
                fontSize = 10.5.sp,
                color = if (highlightError) scheme.onErrorContainer.copy(alpha = 0.85f) else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QueueDockTile(
    label: String,
    count: Int,
    icon: ImageVector,
    urgentHighlight: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = when {
        count > 0 && urgentHighlight -> scheme.errorContainer
        count > 0 -> scheme.primaryContainer
        else -> scheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val numColor = when {
        count > 0 && urgentHighlight -> scheme.error
        count > 0 -> scheme.primary
        else -> scheme.secondary
    }
    val iconColor = when {
        count > 0 && urgentHighlight -> scheme.error
        count > 0 -> scheme.primary
        else -> scheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = bg,
        border = if (count > 0) BorderStroke(0.8.dp, numColor.copy(alpha = 0.25f)) else null,
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(16.dp))
            Text(
                text = "$count",
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = numColor
            )
            Text(
                text = label,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MiniGaugeTile(
    title: String,
    pctText: String,
    sub: String,
    ratio: Float,
    isDanger: Boolean,
    isWarn: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val valColor = when {
        isDanger -> scheme.error
        isWarn -> scheme.tertiary
        else -> scheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = scheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 10.5.sp, color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
                Text(pctText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = valColor)
            }
            MetricProgressBar(ratio = ratio, isDanger = isDanger, isWarn = isWarn, height = 4.dp)
            Text(sub, fontSize = 9.5.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LegendDot(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun TrendAreaChart(points: List<TrendPoint>) {
    val scheme = MaterialTheme.colorScheme
    val maxVal = maxOf(1, points.maxOfOrNull { maxOf(it.posts, it.newUsers) } ?: 1)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧 Y 轴刻度
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(22.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("$maxVal", fontSize = 9.5.sp, color = scheme.onSurfaceVariant)
                Text(if (maxVal >= 2) "${maxVal / 2}" else "", fontSize = 9.5.sp, color = scheme.onSurfaceVariant)
                Text("0", fontSize = 9.5.sp, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(6.dp))
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(end = 6.dp, top = 6.dp, bottom = 6.dp)
            ) {
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                for (i in 0..2) {
                    val y = size.height * i / 2f
                    drawLine(
                        color = scheme.outlineVariant.copy(alpha = 0.8f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 0.8.dp.toPx(),
                        pathEffect = if (i < 2) dashEffect else null
                    )
                }

                val stepX = if (points.size > 1) size.width / (points.size - 1) else size.width
                val postsPath = Path()
                val usersPath = Path()
                val postsArea = Path()
                val usersArea = Path()

                points.forEachIndexed { idx, pt ->
                    val x = idx * stepX
                    val yPost = size.height - (pt.posts.toFloat() / maxVal) * size.height
                    val yUser = size.height - (pt.newUsers.toFloat() / maxVal) * size.height
                    if (idx == 0) {
                        postsPath.moveTo(x, yPost)
                        usersPath.moveTo(x, yUser)
                        postsArea.moveTo(x, size.height)
                        postsArea.lineTo(x, yPost)
                        usersArea.moveTo(x, size.height)
                        usersArea.lineTo(x, yUser)
                    } else {
                        postsPath.lineTo(x, yPost)
                        usersPath.lineTo(x, yUser)
                        postsArea.lineTo(x, yPost)
                        usersArea.lineTo(x, yUser)
                    }
                    if (idx == points.lastIndex) {
                        postsArea.lineTo(x, size.height)
                        postsArea.close()
                        usersArea.lineTo(x, size.height)
                        usersArea.close()
                    }
                }

                drawPath(
                    path = usersArea,
                    brush = Brush.verticalGradient(
                        colors = listOf(scheme.secondary.copy(alpha = 0.22f), Color.Transparent)
                    )
                )
                drawPath(
                    path = postsArea,
                    brush = Brush.verticalGradient(
                        colors = listOf(scheme.primary.copy(alpha = 0.20f), Color.Transparent)
                    )
                )
                drawPath(usersPath, color = scheme.secondary, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                drawPath(postsPath, color = scheme.primary, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

                points.forEachIndexed { idx, pt ->
                    val x = idx * stepX
                    val yPost = size.height - (pt.posts.toFloat() / maxVal) * size.height
                    val yUser = size.height - (pt.newUsers.toFloat() / maxVal) * size.height
                    drawCircle(color = scheme.surface, radius = 3.6.dp.toPx(), center = Offset(x, yUser))
                    drawCircle(color = scheme.secondary, radius = 2.6.dp.toPx(), center = Offset(x, yUser))
                    drawCircle(color = scheme.surface, radius = 3.6.dp.toPx(), center = Offset(x, yPost))
                    drawCircle(color = scheme.primary, radius = 2.6.dp.toPx(), center = Offset(x, yPost))
                }
            }
        }

        // X 轴日期标签（与左侧 Y 轴对齐偏移）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 28.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            points.forEach { pt ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(pt.date, fontSize = 9.5.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

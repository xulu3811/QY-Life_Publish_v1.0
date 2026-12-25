package com.qingyuan.lslife.admin.core.realtime

import com.qingyuan.lslife.admin.BuildConfig
import com.qingyuan.lslife.admin.core.model.AdminRealtimeEvent
import com.qingyuan.lslife.admin.core.model.PendingCounts
import com.qingyuan.lslife.admin.core.model.PublishPolicyDto
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.network.SessionEventBus
import com.qingyuan.lslife.admin.core.security.AdminClientCertManager
import com.qingyuan.lslife.admin.core.security.SecureVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 原生管理端实时安全通道（防僵死看门狗增强版）：
 * 1. 通过 POST /api/admin/ws-ticket 获取 30 秒一次性票据握手 WSS（URL 零明文 JWT）；
 * 2. 20 秒应用层 Ping + 45 秒 Pong 超时看门狗，秒级自愈 5G/Wi-Fi 切换导致的假在线僵死套接字；
 * 3. 断网 / 切网快速指数退避重连 + 每次重连自动调用 /api/admin/events/unread 差量补拉离线事件；
 * 4. 收到 FORCE_LOGOUT 立即擦除硬件保险箱凭据并下线。
 */
@Singleton
class AdminRealtimeManager @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val api: AdminApiService,
    private val vault: SecureVault,
    private val certManager: AdminClientCertManager,
    private val sessionBus: SessionEventBus,
    private val notificationHelper: AdminNotificationHelper,
    private val json: Json,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val connecting = AtomicBoolean(false)

    @Volatile
    private var activeWs: WebSocket? = null
    @Volatile
    private var lastPongAtMs: Long = 0L

    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private var retryAttempt = 0

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _pendingCounts = MutableStateFlow(PendingCounts())
    val pendingCounts: StateFlow<PendingCounts> = _pendingCounts.asStateFlow()

    private val _opsAlertCount = MutableStateFlow(0)
    val opsAlertCount: StateFlow<Int> = _opsAlertCount.asStateFlow()

    private val _latestBannerEvent = MutableStateFlow<AdminRealtimeEvent?>(null)
    val latestBannerEvent: StateFlow<AdminRealtimeEvent?> = _latestBannerEvent.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<AdminRealtimeEvent>(extraBufferCapacity = 32)
    val incomingEvents: SharedFlow<AdminRealtimeEvent> = _incomingEvents.asSharedFlow()

    private val _publishPolicyUpdates = MutableSharedFlow<PublishPolicyDto>(extraBufferCapacity = 8)
    val publishPolicyUpdates: SharedFlow<PublishPolicyDto> = _publishPolicyUpdates.asSharedFlow()

    fun dismissBanner() {
        _latestBannerEvent.value = null
    }

    fun updateCountsFromWarmup(counts: PendingCounts, opsAlerts: Int?) {
        _pendingCounts.value = counts
        if (opsAlerts != null) _opsAlertCount.value = opsAlerts
    }

    fun connectIfLoggedIn() {
        if (vault.cachedToken.isNullOrBlank() || !certManager.status.value.bound) return
        if (_connected.value || !connecting.compareAndSet(false, true)) return

        scope.launch {
            try {
                val ticketResp = api.createWsTicket()
                val ticket = ticketResp.data?.ticket
                if (ticket.isNullOrBlank()) {
                    connecting.set(false)
                    scheduleReconnect()
                    return@launch
                }

                val encoded = URLEncoder.encode(ticket, "UTF-8")
                val wsUrl = "${BuildConfig.WS_BASE_URL}?adminTicket=$encoded"
                val req = Request.Builder().url(wsUrl).build()

                activeWs?.cancel()
                activeWs = okHttpClient.newWebSocket(req, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        connecting.set(false)
                        lastPongAtMs = System.currentTimeMillis()
                        _connected.value = true
                        retryAttempt = 0
                        startHeartbeat(webSocket)
                        scope.launch { syncUnreadAndBadges(notifyNewEvents = true) }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        lastPongAtMs = System.currentTimeMillis()
                        handleRawMessage(text)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        handleDisconnect(code == 4001 || code == 4003)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        handleDisconnect(response?.code == 401)
                    }
                })
            } catch (_: Exception) {
                connecting.set(false)
                scheduleReconnect()
            }
        }
    }

    fun disconnect() {
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        activeWs?.close(1000, "Admin logout")
        activeWs = null
        connecting.set(false)
        _connected.value = false
    }

    fun onNetworkAvailable() {
        if (vault.cachedToken.isNullOrBlank() || !certManager.status.value.bound) return
        val now = System.currentTimeMillis()
        // 若超过 45 秒未收到任何消息/心跳回复，认定底层连接僵死并立刻重建
        if (_connected.value && lastPongAtMs > 0L && (now - lastPongAtMs) > PONG_STALE_TIMEOUT_MS) {
            activeWs?.cancel()
            activeWs = null
            _connected.value = false
        }
        if (!_connected.value) {
            retryAttempt = 0
            connectIfLoggedIn()
        } else {
            runCatching { activeWs?.send("""{"action":"ping"}""") }
            scope.launch { syncUnreadAndBadges(notifyNewEvents = true) }
        }
    }

    suspend fun syncUnreadAndBadges(notifyNewEvents: Boolean = false) {
        if (vault.cachedToken.isNullOrBlank() || !certManager.status.value.bound) return
        runCatching {
            val sinceSeq = vault.getLastEventSeq()
            val unread = api.getUnreadEvents(sinceSeq = sinceSeq, limit = 50).data
            if (unread != null) {
                _pendingCounts.value = unread.pendingCounts
                if (unread.latestSeq > sinceSeq) {
                    if (sinceSeq > 0L && notifyNewEvents) {
                        unread.events.forEach { ev ->
                            _incomingEvents.tryEmit(ev)
                            _latestBannerEvent.value = ev
                            notificationHelper.notifyEvent(ev)
                        }
                    }
                    vault.setLastEventSeq(unread.latestSeq)
                }
            }
        }
        runCatching {
            val ops = api.getOpsAlerts().data
            if (ops != null) {
                _opsAlertCount.value = ops.activeCount
            }
        }
    }

    private fun handleRawMessage(text: String) {
        runCatching {
            val obj = JSONObject(text)
            val eventName = obj.optString("event")
            when (eventName) {
                "pong", "connected" -> {
                    lastPongAtMs = System.currentTimeMillis()
                }
                "FORCE_LOGOUT" -> {
                    val reason = obj.optJSONObject("data")?.optString("reason")
                        ?.ifBlank { null }
                        ?: "管理员会话已在其他终端失效，请重新登录"
                    disconnect()
                    vault.clearSession()
                    sessionBus.emitExpired(reason)
                }
                "PUBLISH_POLICY_UPDATED" -> {
                    val dataObj = obj.optJSONObject("data") ?: return
                    val dto = json.decodeFromString<PublishPolicyDto>(dataObj.toString())
                    _publishPolicyUpdates.tryEmit(dto)
                }
                "ADMIN_EVENT" -> {
                    val dataObj = obj.optJSONObject("data") ?: return
                    val ev = json.decodeFromString<AdminRealtimeEvent>(dataObj.toString())
                    if (ev.seq > vault.getLastEventSeq()) {
                        vault.setLastEventSeq(ev.seq)
                    }
                    _incomingEvents.tryEmit(ev)
                    _latestBannerEvent.value = ev
                    notificationHelper.notifyEvent(ev)
                    scope.launch { syncUnreadAndBadges(notifyNewEvents = false) }
                }
            }
        }
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && _connected.value) {
                delay(HEARTBEAT_INTERVAL_MS)
                val staleMs = System.currentTimeMillis() - lastPongAtMs
                if (staleMs > PONG_STALE_TIMEOUT_MS) {
                    // 检测到半开假在线连接，立刻强制断开触发重连
                    ws.cancel()
                    handleDisconnect(authFailure = false)
                    break
                }
                val sent = runCatching { ws.send("""{"action":"ping"}""") }.getOrDefault(false)
                if (!sent) {
                    ws.cancel()
                    handleDisconnect(authFailure = false)
                    break
                }
            }
        }
    }

    private fun handleDisconnect(authFailure: Boolean) {
        connecting.set(false)
        _connected.value = false
        heartbeatJob?.cancel()
        if (authFailure) {
            vault.clearSession()
            sessionBus.emitExpired("管理员实时通道认证失效，请重新登录")
            return
        }
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        if (vault.cachedToken.isNullOrBlank()) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val backoffSec = minOf(30L, (1L shl minOf(retryAttempt, 4)) * 2L)
            retryAttempt += 1
            delay(backoffSec * 1000L)
            connectIfLoggedIn()
        }
    }

    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 20_000L
        private const val PONG_STALE_TIMEOUT_MS = 45_000L
    }
}

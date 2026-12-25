package com.qingyuan.lslife.core.network

import android.util.Log
import com.qingyuan.lslife.BuildConfig
import com.qingyuan.lslife.core.data.TokenStore
import dagger.Lazy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RealtimeClient @Inject constructor(
    private val client: OkHttpClient,
    private val tokenStore: TokenStore,
    private val apiLazy: Lazy<ApiService>,
) {
    @Volatile
    private var _activeWebSocket: WebSocket? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<String>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: Flow<String> = _events.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectJob: Job? = null
    private var heartbeatJob: Job? = null
    private val running = AtomicBoolean(false)
    private var isIntentionalClose = false
    private var reconnectDelay = 800L
    private var retryWakeup: CompletableDeferred<Unit>? = null

    fun connect() {
        isIntentionalClose = false
        if (!running.compareAndSet(false, true)) {
            ensureConnected()
            return
        }

        connectJob?.cancel()
        connectJob = scope.launch {
            try {
                while (isActive && !isIntentionalClose) {
                    val token = tokenStore.cachedToken ?: tokenStore.current()
                    if (token.isNullOrBlank()) {
                        _connected.value = false
                        delay(1500L)
                        continue
                    }

                    val wsUrl = resolveWsUrl(token)
                    val request = Request.Builder().url(wsUrl).build()
                    val closedSignal = CompletableDeferred<Boolean>()

                    val listener = object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            _activeWebSocket = webSocket
                            _connected.value = true
                            reconnectDelay = 800L
                            startHeartbeat(webSocket)
                            webSocket.send("""{"action":"sync_offline","conversationId":"all"}""")
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            _events.tryEmit(text)
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            Log.w("RealtimeClient", "WebSocket failure: ${t.message}")
                            cleanupSocket(webSocket)
                            if (!closedSignal.isCompleted) {
                                closedSignal.complete(false)
                            }
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            cleanupSocket(webSocket)
                            if (!closedSignal.isCompleted) {
                                closedSignal.complete(code == 1000)
                            }
                        }
                    }

                    val ws = client.newWebSocket(request, listener)
                    _activeWebSocket = ws

                    closedSignal.await()
                    if (isIntentionalClose) break

                    val wakeup = CompletableDeferred<Unit>()
                    retryWakeup = wakeup
                    val delayJob = launch {
                        delay(reconnectDelay)
                        if (!wakeup.isCompleted) wakeup.complete(Unit)
                    }
                    wakeup.await()
                    delayJob.cancel()
                    retryWakeup = null
                    reconnectDelay = (reconnectDelay * 2).coerceAtMost(12_000L)
                }
            } finally {
                running.set(false)
            }
        }
    }

    /** 切回前台或网络恢复时立即唤醒重连（无需等待退避计时） */
    fun ensureConnected() {
        if (isIntentionalClose) {
            connect()
            return
        }
        if (!_connected.value) {
            reconnectDelay = 800L
            retryWakeup?.complete(Unit)
            if (!running.get()) {
                connect()
            }
        } else {
            _activeWebSocket?.send("""{"action":"ping"}""")
        }
    }

    private suspend fun resolveWsUrl(fallbackToken: String): String {
        // 优先申请 30 秒一次性票据：经由 AuthInterceptor 自动刷新过期 JWT 且 URL 零明文长效 Token
        try {
            val resp = apiLazy.get().createWsTicket()
            val ticket = resp.data?.jsonObject?.get("ticket")?.jsonPrimitive?.content
            if (!ticket.isNullOrBlank()) {
                val encoded = URLEncoder.encode(ticket, "UTF-8")
                return "${BuildConfig.WS_BASE_URL}?ticket=$encoded"
            }
        } catch (e: Exception) {
            Log.w("RealtimeClient", "ws-ticket fallback to token: ${e.message}")
        }
        val latestToken = tokenStore.cachedToken ?: fallbackToken
        val encodedToken = URLEncoder.encode(latestToken, "UTF-8")
        return "${BuildConfig.WS_BASE_URL}?token=$encodedToken"
    }

    private fun startHeartbeat(webSocket: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && _activeWebSocket === webSocket && !isIntentionalClose) {
                delay(20_000L)
                if (_activeWebSocket === webSocket) {
                    val ok = webSocket.send("""{"action":"ping"}""")
                    if (!ok) {
                        cleanupSocket(webSocket)
                        break
                    }
                }
            }
        }
    }

    private fun cleanupSocket(webSocket: WebSocket) {
        if (_activeWebSocket === webSocket) {
            _activeWebSocket = null
        }
        _connected.value = false
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    fun disconnect() {
        isIntentionalClose = true
        retryWakeup?.complete(Unit)
        heartbeatJob?.cancel()
        connectJob?.cancel()
        _activeWebSocket?.close(1000, "intentional close")
        _activeWebSocket = null
        _connected.value = false
        running.set(false)
    }

    fun events(): Flow<String> = events

    fun sendChatMessage(
        clientMsgId: String,
        toUserId: String,
        targetId: String?,
        content: String,
        type: String = "text",
        mediaHash: String? = null,
    ): Boolean {
        val ws = _activeWebSocket ?: return false
        if (!_connected.value) return false
        val payloadObj = org.json.JSONObject().apply {
            put("action", "chat")
            put("clientMsgId", clientMsgId)
            put("toUserId", toUserId)
            put("content", content)
            put("type", type.lowercase())
            if (targetId != null) put("targetId", targetId)
            if (mediaHash != null) put("mediaHash", mediaHash)
        }
        return ws.send(payloadObj.toString())
    }

    fun sendTyping(toUserId: String, sessionId: String) {
        val ws = _activeWebSocket ?: return
        if (!_connected.value) return
        val payloadObj = org.json.JSONObject().apply {
            put("action", "typing")
            put("toUserId", toUserId)
            put("sessionId", sessionId)
        }
        ws.send(payloadObj.toString())
    }

    fun sendRecallMessage(messageId: String): Boolean {
        val ws = _activeWebSocket ?: return false
        if (!_connected.value) return false
        val payload = org.json.JSONObject().apply {
            put("action", "recall")
            put("messageId", messageId)
        }
        return ws.send(payload.toString())
    }

    fun sendOfflineSync(conversationId: String) {
        val ws = _activeWebSocket ?: return
        if (!_connected.value) return
        val payload = org.json.JSONObject().apply {
            put("action", "sync_offline")
            put("conversationId", conversationId)
        }
        ws.send(payload.toString())
    }

    fun sendReadAck(sessionId: String) {
        val ws = _activeWebSocket ?: return
        if (!_connected.value) return
        val payload = org.json.JSONObject().apply {
            put("action", "read_ack")
            put("sessionId", sessionId)
        }
        ws.send(payload.toString())
    }
}

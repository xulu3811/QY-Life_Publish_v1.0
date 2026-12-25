package com.qingyuan.lslife.core.data

import android.content.Context
import com.qingyuan.lslife.core.database.ImDao
import com.qingyuan.lslife.core.database.LocalConversationEntity
import com.qingyuan.lslife.core.database.LocalMessageEntity
import com.qingyuan.lslife.core.model.SendChatMessageRequest
import com.qingyuan.lslife.core.network.ApiService
import com.qingyuan.lslife.core.network.RealtimeClient
import com.qingyuan.lslife.core.service.ImNotificationDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.util.Collections
import java.util.LinkedHashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class PaymentRealtimeEvent(
    val confirmed: Boolean,
    val orderId: String,
    val skuCode: String,
    val title: String,
    val summary: String,
)

data class IncomingChatAlert(
    val msgId: String,
    val sessionId: String,
    val senderId: String,
    val senderName: String,
    val senderAvatar: String?,
    val msgType: String,
    val content: String,
    val previewText: String,
    val createdAt: Long,
)

data class ChatAckInfo(
    val msgId: String,
    val clientMsgId: String,
    val sessionId: String,
    val seq: Int,
)

@Singleton
class ImRepository @Inject constructor(
    private val api: ApiService,
    private val realtimeClient: RealtimeClient,
    private val imDao: ImDao,
    private val authRepository: AuthRepository,
    private val notificationDispatcher: ImNotificationDispatcher,
    @ApplicationContext private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true }

    val totalUnreadCount: Flow<Int> = imDao.observeTotalUnread().map { it ?: 0 }
    val wsConnected = realtimeClient.connected

    private val _incomingMessages = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val incomingMessages: SharedFlow<String> = _incomingMessages.asSharedFlow()

    private val _incomingAlerts = MutableSharedFlow<IncomingChatAlert>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val incomingAlerts: SharedFlow<IncomingChatAlert> = _incomingAlerts.asSharedFlow()

    private val _foregroundBannerEvents = MutableSharedFlow<IncomingChatAlert>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val foregroundBannerEvents: SharedFlow<IncomingChatAlert> = _foregroundBannerEvents.asSharedFlow()

    private val _ackEvents = MutableSharedFlow<ChatAckInfo>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val ackEvents: SharedFlow<ChatAckInfo> = _ackEvents.asSharedFlow()

    private val _sendErrors = MutableSharedFlow<String>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val sendErrors: SharedFlow<String> = _sendErrors.asSharedFlow()

    private val _typingEvents = MutableSharedFlow<Pair<String, String>>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val typingEvents: SharedFlow<Pair<String, String>> = _typingEvents.asSharedFlow()

    private val _paymentEvents = MutableSharedFlow<PaymentRealtimeEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val paymentEvents: SharedFlow<PaymentRealtimeEvent> = _paymentEvents.asSharedFlow()

    @Volatile
    var activeChatSessionId: String? = null
        set(value) {
            field = value
            if (!value.isNullOrBlank() && value != "new") {
                notificationDispatcher.cancelSessionNotification(value)
            }
        }

    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 正在等待 WS ACK 的 clientMsgId -> Deferred(true=ACK, false=explicit server error) */
    private val pendingWsAcks = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    /** 去重已提醒过的 msgId（LRU 上限 250），防止断线重连重复响铃 */
    private val alertedMsgIds: MutableSet<String> = Collections.synchronizedSet(
        Collections.newSetFromMap(object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 250
        })
    )

    fun initRepository() {
        realtimeClient.connect()
        repositoryScope.launch {
            syncConversationsQuietly()
        }
    }

    fun ensureRealtimeConnected() {
        realtimeClient.ensureConnected()
    }

    fun disconnectRealtime() {
        realtimeClient.disconnect()
    }

    init {
        // 订阅全局 WebSocket 帧，严格对齐服务端 hub.ts 协议（{ event, data }）
        repositoryScope.launch {
            realtimeClient.events.collect { text ->
                try {
                    val obj = json.parseToJsonElement(text).jsonObject
                    val eventType = obj["event"]?.jsonPrimitive?.content ?: obj["type"]?.jsonPrimitive?.content
                    when (eventType) {
                        "FORCE_LOGOUT" -> {
                            authRepository.logout()
                        }
                        "DATA_REFRESH_REQUIRED" -> {
                            _incomingMessages.emit(obj.toString())
                        }
                        "USER_STATE_CHANGED" -> {
                            authRepository.me()
                        }
                        "PAYMENT_CONFIRMED" -> {
                            val dataObj = obj["data"]?.jsonObject
                            val orderId = dataObj?.get("orderId")?.jsonPrimitive?.content.orEmpty()
                            val skuCode = dataObj?.get("skuCode")?.jsonPrimitive?.content.orEmpty()
                            val summary = dataObj?.get("summaryText")?.jsonPrimitive?.content
                                ?: "收款已核实，您的会员/充值权益已即时开通"
                            runCatching { authRepository.me() }
                            _paymentEvents.emit(
                                PaymentRealtimeEvent(
                                    confirmed = true,
                                    orderId = orderId,
                                    skuCode = skuCode,
                                    title = "收款已确认，权益已开通",
                                    summary = summary,
                                )
                            )
                        }
                        "PAYMENT_REJECTED" -> {
                            val dataObj = obj["data"]?.jsonObject
                            val orderId = dataObj?.get("orderId")?.jsonPrimitive?.content.orEmpty()
                            val reason = dataObj?.get("reason")?.jsonPrimitive?.content
                                ?: "未核实到对应微信收款，请核对后重新提交"
                            _paymentEvents.emit(
                                PaymentRealtimeEvent(
                                    confirmed = false,
                                    orderId = orderId,
                                    skuCode = "",
                                    title = "收款核对未通过",
                                    summary = reason,
                                )
                            )
                        }
                        "chat_message" -> {
                            val msgObj = (obj["data"] ?: obj["message"])?.jsonObject ?: return@collect
                            handleIncomingChatMessage(msgObj)
                        }
                        "chat_ack", "MSG_ACK" -> {
                            val dataObj = obj["data"]?.jsonObject ?: obj
                            handleChatAck(dataObj)
                        }
                        "offline_messages", "offline_sync" -> {
                            val dataObj = obj["data"]?.jsonObject ?: obj
                            handleOfflineMessages(dataObj)
                        }
                        "chat_recalled", "message_recalled" -> {
                            val dataObj = obj["data"]?.jsonObject ?: obj
                            val msgId = dataObj["messageId"]?.jsonPrimitive?.content ?: return@collect
                            val existing = imDao.findByMsgOrClientId(msgId)
                            val myId = authRepository.cachedMe()?.id
                            val recallText = if (existing?.senderId == myId) "你撤回了一条消息" else "对方撤回了一条消息"
                            imDao.recallMessage(msgId, recallText)
                            syncConversationsQuietly()
                        }
                        "chat_read" -> {
                            val dataObj = obj["data"]?.jsonObject ?: return@collect
                            val sessionId = dataObj["sessionId"]?.jsonPrimitive?.content ?: return@collect
                            val readerId = dataObj["readerId"]?.jsonPrimitive?.content ?: return@collect
                            val myId = authRepository.cachedMe()?.id
                            if (!myId.isNullOrBlank() && readerId != myId) {
                                imDao.markOutgoingRead(sessionId, myId)
                            }
                        }
                        "chat_typing" -> {
                            val dataObj = obj["data"]?.jsonObject ?: return@collect
                            val sessionId = dataObj["sessionId"]?.jsonPrimitive?.content.orEmpty()
                            val senderId = dataObj["senderId"]?.jsonPrimitive?.content.orEmpty()
                            if (senderId.isNotBlank()) {
                                _typingEvents.emit(sessionId to senderId)
                            }
                        }
                        "error" -> {
                            val clientMsgId = obj["clientMsgId"]?.jsonPrimitive?.content
                            val errMsg = obj["message"]?.jsonPrimitive?.content ?: "消息发送失败"
                            if (!clientMsgId.isNullOrBlank()) {
                                imDao.markMessageFailed(clientMsgId, errMsg)
                                // 明确服务端拒绝（如敏感词/黑名单）直接完结等待，不再盲目 HTTP 重发
                                pendingWsAcks.remove(clientMsgId)?.complete(false)
                            }
                            _sendErrors.emit(errMsg)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    private suspend fun handleIncomingChatMessage(msgObj: JsonObject) {
        val msgId = msgObj["id"]?.jsonPrimitive?.content ?: return
        val convId = (msgObj["sessionId"] ?: msgObj["conversationId"])?.jsonPrimitive?.content ?: return
        val senderId = msgObj["senderId"]?.jsonPrimitive?.content ?: return
        val clientMsgId = msgObj["clientMsgId"]?.jsonPrimitive?.content
        val seq = msgObj["seq"]?.jsonPrimitive?.intOrNull ?: 0
        val isRecalled = msgObj["isRecalled"]?.jsonPrimitive?.booleanOrNull ?: false
        val rawType = (msgObj["type"] ?: msgObj["msgType"])?.jsonPrimitive?.content ?: "text"
        val msgType = if (isRecalled) "recalled" else normalizeMsgType(rawType)
        val content = msgObj["content"]?.jsonPrimitive?.content ?: ""
        val createdAt = parseDateToLong(msgObj["createdAt"]?.jsonPrimitive?.content)

        val entity = LocalMessageEntity(
            msgId = msgId,
            clientMsgId = clientMsgId,
            conversationId = convId,
            senderId = senderId,
            msgType = msgType,
            content = content,
            seq = seq,
            createdAt = createdAt,
            sendStatus = "SENT",
        )
        imDao.reconcileServerMessage(entity)

        val myId = authRepository.cachedMe()?.id
        val isFromPeer = senderId.isNotBlank() && senderId != myId
        val existingConv = imDao.getConversation(convId)
        val senderName = msgObj["senderName"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: existingConv?.peerName
            ?: "同城消息"
        val senderAvatar = msgObj["senderAvatar"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: existingConv?.peerAvatar
        val preview = buildPreviewText(msgType, content)

        // 0ms 本地刷新会话摘要与未读角标，杜绝等待 REST 导致的红点/列表延迟
        val isCurrentOpen = activeChatSessionId == convId
        val nextUnread = when {
            !isFromPeer -> existingConv?.unreadCount ?: 0
            isCurrentOpen -> 0
            else -> (existingConv?.unreadCount ?: 0) + 1
        }
        val peerId = if (isFromPeer) senderId else (existingConv?.peerId ?: msgObj["toUserId"]?.jsonPrimitive?.content.orEmpty())
        imDao.upsertConversation(
            LocalConversationEntity(
                conversationId = convId,
                peerId = peerId,
                peerName = if (isFromPeer) senderName else (existingConv?.peerName ?: "清远用户"),
                peerAvatar = if (isFromPeer) senderAvatar else existingConv?.peerAvatar,
                peerAuthLabel = existingConv?.peerAuthLabel,
                targetId = existingConv?.targetId,
                lastMessage = preview,
                lastMessageAt = createdAt,
                unreadCount = nextUnread,
            )
        )

        _incomingMessages.emit(msgObj.toString())

        if (isFromPeer && !isCurrentOpen && alertedMsgIds.add(msgId)) {
            val alert = IncomingChatAlert(
                msgId = msgId,
                sessionId = convId,
                senderId = senderId,
                senderName = senderName,
                senderAvatar = senderAvatar,
                msgType = msgType,
                content = content,
                previewText = preview,
                createdAt = createdAt,
            )
            _incomingAlerts.emit(alert)
            val showInAppBanner = notificationDispatcher.dispatchIncomingChat(alert)
            if (showInAppBanner) {
                _foregroundBannerEvents.emit(alert)
            }
        }

        // 后台异步与服务端对齐完整头像/昵称/未读数
        syncConversationsQuietly()
    }

    private suspend fun handleChatAck(dataObj: JsonObject) {
        val serverId = dataObj["id"]?.jsonPrimitive?.content
        val clientMsgId = dataObj["clientMsgId"]?.jsonPrimitive?.content
        val convId = (dataObj["sessionId"] ?: dataObj["conversationId"])?.jsonPrimitive?.content
        val seq = dataObj["seq"]?.jsonPrimitive?.intOrNull ?: 0
        val senderId = dataObj["senderId"]?.jsonPrimitive?.content ?: authRepository.cachedMe()?.id.orEmpty()
        val msgType = normalizeMsgType((dataObj["type"] ?: dataObj["msgType"])?.jsonPrimitive?.content)
        val content = dataObj["content"]?.jsonPrimitive?.content
        val createdAt = parseDateToLong(dataObj["createdAt"]?.jsonPrimitive?.content)

        if (!serverId.isNullOrBlank() && !convId.isNullOrBlank() && content != null) {
            imDao.reconcileServerMessage(
                LocalMessageEntity(
                    msgId = serverId,
                    clientMsgId = clientMsgId ?: serverId,
                    conversationId = convId,
                    senderId = senderId,
                    msgType = msgType,
                    content = content,
                    seq = seq,
                    createdAt = createdAt,
                    sendStatus = "SENT",
                )
            )
            val effectiveClientId = clientMsgId ?: serverId
            pendingWsAcks.remove(effectiveClientId)?.complete(true)
            _ackEvents.emit(ChatAckInfo(serverId, effectiveClientId, convId, seq))
            syncConversationsQuietly()
        } else if (!clientMsgId.isNullOrBlank()) {
            val status = dataObj["status"]?.jsonPrimitive?.content ?: "SENT"
            if (!convId.isNullOrBlank()) {
                imDao.updateMessageStatusAndConvId(clientMsgId, status, convId)
            } else {
                imDao.updateMessageStatus(clientMsgId, status)
            }
            pendingWsAcks.remove(clientMsgId)?.complete(true)
            _ackEvents.emit(ChatAckInfo(serverId ?: clientMsgId, clientMsgId, convId.orEmpty(), seq))
        }
    }

    private suspend fun handleOfflineMessages(dataObj: JsonObject) {
        val convId = (dataObj["sessionId"] ?: dataObj["conversationId"])?.jsonPrimitive?.content ?: return
        val msgsArray = dataObj["messages"]?.jsonArray ?: return
        val entities = msgsArray.mapNotNull { el ->
            try {
                val mo = el.jsonObject
                val isRecalled = mo["isRecalled"]?.jsonPrimitive?.booleanOrNull ?: false
                val rawType = (mo["type"] ?: mo["msgType"])?.jsonPrimitive?.content ?: "text"
                LocalMessageEntity(
                    msgId = mo["id"]?.jsonPrimitive?.content ?: UUID.randomUUID().toString(),
                    clientMsgId = mo["clientMsgId"]?.jsonPrimitive?.content,
                    conversationId = convId,
                    senderId = mo["senderId"]?.jsonPrimitive?.content ?: "",
                    msgType = if (isRecalled) "recalled" else normalizeMsgType(rawType),
                    content = mo["content"]?.jsonPrimitive?.content ?: "",
                    seq = mo["seq"]?.jsonPrimitive?.intOrNull ?: 0,
                    createdAt = parseDateToLong(mo["createdAt"]?.jsonPrimitive?.content),
                    sendStatus = "SENT",
                )
            } catch (_: Exception) {
                null
            }
        }
        if (entities.isNotEmpty()) {
            imDao.reconcileServerMessages(entities)
            syncConversationsQuietly()
        }
    }

    private var syncJob: Job? = null

    fun syncConversationsQuietly() {
        syncJob?.cancel()
        syncJob = repositoryScope.launch {
            try {
                val response = api.chatSessions()
                if (response.code == 0 && response.data != null) {
                    val sessions = response.data
                    val entities = sessions.map { session ->
                        val lastMsgAt = parseDateToLong(session.updatedAt)
                        val authLabel = when {
                            session.targetUser?.role == "MERCHANT_VERIFIED" -> "认证商家"
                            session.targetUser?.realNameStatus == "verified" -> "已实名认证"
                            else -> null
                        }
                        val effectiveUnread = if (activeChatSessionId == session.id) 0 else session.unread
                        LocalConversationEntity(
                            conversationId = session.id,
                            peerId = session.targetUser?.id ?: "",
                            peerName = session.targetUser?.nickname ?: "清远用户",
                            peerAvatar = session.targetUser?.avatar,
                            peerAuthLabel = authLabel,
                            targetId = null,
                            lastMessage = session.lastMessage ?: "",
                            lastMessageAt = lastMsgAt,
                            unreadCount = effectiveUnread,
                        )
                    }
                    imDao.replaceAllConversations(entities)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** 0ms 乐观写库 + WS 实时直发 + 3.5 秒 ACK 看门狗自动降级 HTTP 幂等通道（绝不丢消息/无延时卡死） */
    suspend fun sendMessage(
        convId: String,
        toUserId: String,
        targetId: String?,
        content: String,
        type: String = "text",
        mediaHash: String? = null,
        localPath: String? = null,
    ): String {
        val clientMsgId = UUID.randomUUID().toString()
        val normalizedType = normalizeMsgType(type)
        val senderId = authRepository.cachedMe()?.id.orEmpty()
        val now = System.currentTimeMillis()
        val effectiveConvId = convId.ifBlank { "new" }

        imDao.upsertMessage(
            LocalMessageEntity(
                msgId = clientMsgId,
                clientMsgId = clientMsgId,
                conversationId = effectiveConvId,
                senderId = senderId,
                msgType = normalizedType,
                content = content,
                localPath = localPath,
                createdAt = now,
                sendStatus = "SENDING",
            )
        )

        if (effectiveConvId != "new") {
            val existing = imDao.getConversation(effectiveConvId)
            if (existing != null) {
                imDao.upsertConversation(
                    existing.copy(
                        lastMessage = buildPreviewText(normalizedType, content),
                        lastMessageAt = now,
                    )
                )
            }
        }

        dispatchPreparedMessage(
            clientMsgId = clientMsgId,
            toUserId = toUserId,
            targetId = targetId,
            content = content,
            type = normalizedType,
            mediaHash = mediaHash,
        )
        return clientMsgId
    }

    /** 对已插入乐观气泡的消息（含压缩上传完的图片/语音）执行 WS 优先 + HTTP 自动降级投递 */
    fun dispatchPreparedMessage(
        clientMsgId: String,
        toUserId: String,
        targetId: String?,
        content: String,
        type: String,
        mediaHash: String? = null,
    ) {
        val normalizedType = normalizeMsgType(type)
        repositoryScope.launch {
            val ackDeferred = CompletableDeferred<Boolean>()
            pendingWsAcks[clientMsgId] = ackDeferred

            val sentOverWs = realtimeClient.sendChatMessage(
                clientMsgId = clientMsgId,
                toUserId = toUserId,
                targetId = targetId,
                content = content,
                type = normalizedType,
                mediaHash = mediaHash,
            )

            if (sentOverWs) {
                val wsResult = withTimeoutOrNull(3500L) { ackDeferred.await() }
                if (wsResult != null) {
                    // true = WS ACK 成功；false = 服务端已明确拒绝（敏感词/黑名单），无需再降级 HTTP
                    return@launch
                }
            }

            pendingWsAcks.remove(clientMsgId)
            // WS 未连接或 3.5s 未收到 ACK：立即走 HTTP 幂等接口兜底，并唤醒 WS 重连
            realtimeClient.ensureConnected()
            try {
                val resp = api.sendChatMessageHttp(
                    SendChatMessageRequest(
                        toUserId = toUserId,
                        content = content,
                        type = normalizedType,
                        clientMsgId = clientMsgId,
                        mediaHash = mediaHash,
                    )
                )
                val data = resp.data
                if (resp.code == 0 && data != null) {
                    imDao.reconcileServerMessage(
                        LocalMessageEntity(
                            msgId = data.id,
                            clientMsgId = data.clientMsgId ?: clientMsgId,
                            conversationId = data.sessionId,
                            senderId = data.senderId,
                            msgType = normalizeMsgType(data.type),
                            content = data.content,
                            seq = data.seq,
                            createdAt = parseDateToLong(data.createdAt),
                            sendStatus = "SENT",
                        )
                    )
                    _ackEvents.emit(ChatAckInfo(data.id, data.clientMsgId ?: clientMsgId, data.sessionId, data.seq))
                    syncConversationsQuietly()
                } else {
                    val reason = resp.message.ifBlank { "发送失败，请点击重发" }
                    imDao.markMessageFailed(clientMsgId, reason)
                    _sendErrors.emit(reason)
                }
            } catch (e: Exception) {
                val reason = extractFriendlyHttpError(e)
                imDao.markMessageFailed(clientMsgId, reason)
                _sendErrors.emit(reason)
            }
        }
    }

    fun sendTyping(toUserId: String, sessionId: String) {
        realtimeClient.sendTyping(toUserId, sessionId)
    }

    fun recallMessage(sessionId: String, messageId: String) {
        repositoryScope.launch {
            val sent = realtimeClient.sendRecallMessage(messageId)
            if (!sent && sessionId.isNotBlank() && sessionId != "new") {
                try {
                    val res = api.recallMessage(sessionId, messageId)
                    if (res.code == 0) {
                        imDao.recallMessage(messageId, "你撤回了一条消息")
                        syncConversationsQuietly()
                    } else {
                        _sendErrors.emit(res.message.ifBlank { "撤回失败" })
                    }
                } catch (e: Exception) {
                    _sendErrors.emit(extractFriendlyHttpError(e))
                }
            }
        }
    }

    fun syncOffline(conversationId: String) {
        realtimeClient.sendOfflineSync(conversationId)
    }

    /** 通过 REST API 直接拉取服务端消息并用 clientMsgId 原子去重对账 */
    suspend fun syncMessagesFromRest(conversationId: String) {
        try {
            val response = api.chatMessages(conversationId)
            if (response.code == 0 && response.data != null) {
                val entities = response.data.map { msg ->
                    LocalMessageEntity(
                        msgId = msg.id,
                        clientMsgId = msg.clientMsgId,
                        conversationId = conversationId,
                        senderId = msg.senderId,
                        msgType = if (msg.isRecalled) "recalled" else normalizeMsgType(msg.type),
                        content = msg.content,
                        seq = msg.seq,
                        createdAt = parseDateToLong(msg.createdAt),
                        sendStatus = "SENT",
                    )
                }
                if (entities.isNotEmpty()) {
                    imDao.reconcileServerMessages(entities)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun deleteConversation(conversationId: String) {
        repositoryScope.launch {
            imDao.deleteConversation(conversationId)
            imDao.deleteMessagesByConvId(conversationId)
            notificationDispatcher.cancelSessionNotification(conversationId)
            try {
                api.deleteChatSession(conversationId)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            syncConversationsQuietly()
        }
    }

    fun clearSessionMessagesLocallyAndSoftCursor(conversationId: String) {
        if (conversationId.isBlank() || conversationId == "new") return
        repositoryScope.launch {
            imDao.deleteMessagesByConvId(conversationId)
            try {
                api.deleteChatSession(conversationId)
            } catch (_: Exception) {
            }
            syncConversationsQuietly()
        }
    }

    fun hideConversation(conversationId: String) {
        deleteConversation(conversationId)
    }

    fun markSessionRead(convId: String) {
        if (convId.isBlank() || convId == "new") return
        notificationDispatcher.cancelSessionNotification(convId)
        repositoryScope.launch {
            try {
                imDao.clearUnreadCount(convId)
            } catch (_: Exception) {
            }
            realtimeClient.sendReadAck(convId)
        }
    }

    private fun extractFriendlyHttpError(e: Exception): String {
        if (e is HttpException) {
            val body = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
            if (!body.isNullOrBlank()) {
                val msg = runCatching {
                    json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.content
                }.getOrNull()
                if (!msg.isNullOrBlank()) return msg
            }
        }
        return "网络不稳定，请点击重发"
    }

    private fun parseDateToLong(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return System.currentTimeMillis()
        return try {
            val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            format.timeZone = java.util.TimeZone.getTimeZone("UTC")
            val cleanStr = dateStr.substringBefore(".").substringBefore("Z")
            format.parse(cleanStr)?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    companion object {
        fun normalizeMsgType(raw: String?): String {
            return when (raw?.trim()?.lowercase()) {
                "image", "img", "photo" -> "image"
                "audio", "voice" -> "audio"
                "post_card", "product", "product_card", "card" -> "post_card"
                "location" -> "location"
                "recalled" -> "recalled"
                else -> "text"
            }
        }

        fun buildPreviewText(msgType: String, rawContent: String): String {
            return when (normalizeMsgType(msgType)) {
                "image" -> "[图片]"
                "audio" -> "[语音消息]"
                "location" -> "[位置]"
                "recalled" -> "撤回了一条消息"
                "post_card" -> {
                    val title = runCatching {
                        org.json.JSONObject(rawContent).optString("title").trim()
                    }.getOrNull()
                    if (!title.isNullOrBlank()) "[信息卡片] ${title.take(20)}" else "[信息卡片]"
                }
                else -> {
                    val trimmed = rawContent.trim()
                    when {
                        trimmed.matches(Regex("^https?://\\S+/uploads/\\S+\\.(webp|jpg|jpeg|png|gif)(\\?.*)?$", RegexOption.IGNORE_CASE)) -> "[图片]"
                        trimmed.startsWith("{") && trimmed.contains("\"title\"") && trimmed.contains("\"id\"") -> "[信息卡片]"
                        else -> trimmed.ifBlank { "[新消息]" }
                    }
                }
            }
        }
    }
}

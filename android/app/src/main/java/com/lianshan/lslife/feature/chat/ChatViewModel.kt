package com.qingyuan.lslife.feature.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.AuthRepository
import com.qingyuan.lslife.core.data.ImRepository
import com.qingyuan.lslife.core.data.LsRepository
import com.qingyuan.lslife.core.database.ImDao
import com.qingyuan.lslife.core.database.LocalMessageEntity
import com.qingyuan.lslife.core.model.Post
import com.qingyuan.lslife.core.network.ApiService
import com.qingyuan.lslife.feature.publish.ImageCompressor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import retrofit2.HttpException
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class ChatUiState(
    val loading: Boolean = false,
    val messages: List<LocalMessageEntity> = emptyList(),
    val error: String? = null,
    val currentUserId: String = "",
    val currentUserName: String = "",
    val currentUserAvatar: String? = null,
    val targetAvatar: String? = null,
    val peerAuthLabel: String? = null,
    val peerIsMerchant: Boolean = false,
    val peerTyping: Boolean = false,
    val wsConnected: Boolean = true,
    val isFriend: Boolean = true,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val imRepository: ImRepository,
    private val imDao: ImDao,
    private val authRepository: AuthRepository,
    private val lsRepository: LsRepository,
    private val api: ApiService,
) : ViewModel() {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var currentConvId: String = ""
    private var targetUserId: String = ""
    private var targetPostId: String? = null
    private var postCardSent: Boolean = false
    private var lastTypingSentAt: Long = 0L

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _myPosts = MutableStateFlow<List<Post>>(emptyList())
    val myPosts: StateFlow<List<Post>> = _myPosts.asStateFlow()

    private val _selectedMessageIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedMessageIds: StateFlow<Set<String>> = _selectedMessageIds.asStateFlow()

    private var messageJob: Job? = null
    private var typingClearJob: Job? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun updateInputText(text: String) {
        _inputText.value = text
        if (text.isNotEmpty() && targetUserId.isNotBlank()) {
            val now = System.currentTimeMillis()
            if (now - lastTypingSentAt > 2000L) {
                lastTypingSentAt = now
                imRepository.sendTyping(targetUserId, currentConvId)
            }
        }
    }

    init {
        val cached = authRepository.cachedMe()
        if (cached != null) {
            _state.update {
                it.copy(
                    currentUserId = cached.id,
                    currentUserName = cached.nickname.takeIf { n -> !n.isNullOrBlank() } ?: "我",
                    currentUserAvatar = cached.avatar,
                )
            }
        }
        viewModelScope.launch {
            authRepository.me().onSuccess { user ->
                _state.update {
                    it.copy(
                        currentUserId = user.id,
                        currentUserName = user.nickname.takeIf { n -> !n.isNullOrBlank() } ?: "我",
                        currentUserAvatar = user.avatar,
                    )
                }
            }
        }

        viewModelScope.launch {
            imRepository.wsConnected.collect { online ->
                _state.update { it.copy(wsConnected = online) }
            }
        }

        viewModelScope.launch {
            imRepository.incomingMessages.collect { msgJson ->
                try {
                    val obj = json.parseToJsonElement(msgJson).jsonObject
                    val serverConvId = (obj["sessionId"] ?: obj["conversationId"])?.jsonPrimitive?.content ?: return@collect
                    val senderId = obj["senderId"]?.jsonPrimitive?.content ?: return@collect

                    if (currentConvId.isEmpty() || currentConvId == "new") {
                        if (senderId == _state.value.currentUserId || senderId == targetUserId) {
                            currentConvId = serverConvId
                            imRepository.activeChatSessionId = serverConvId
                            subscribeToMessages(serverConvId)
                            imRepository.markSessionRead(serverConvId)
                        }
                    } else if (currentConvId == serverConvId && senderId == targetUserId) {
                        _state.update { it.copy(peerTyping = false) }
                        imRepository.markSessionRead(serverConvId)
                    }
                } catch (_: Exception) {
                }
            }
        }

        viewModelScope.launch {
            imRepository.ackEvents.collect { ack ->
                if (ack.sessionId.isNotBlank() && (currentConvId.isEmpty() || currentConvId == "new")) {
                    currentConvId = ack.sessionId
                    imRepository.activeChatSessionId = ack.sessionId
                    subscribeToMessages(ack.sessionId)
                    imRepository.markSessionRead(ack.sessionId)
                }
            }
        }

        viewModelScope.launch {
            imRepository.sendErrors.collect { err ->
                _state.update { it.copy(error = err) }
            }
        }

        viewModelScope.launch {
            imRepository.typingEvents.collect { (sessionId, senderId) ->
                if (senderId == targetUserId && (sessionId.isBlank() || sessionId == currentConvId)) {
                    _state.update { it.copy(peerTyping = true) }
                    typingClearJob?.cancel()
                    typingClearJob = viewModelScope.launch {
                        delay(3500L)
                        _state.update { it.copy(peerTyping = false) }
                    }
                }
            }
        }
    }

    private fun subscribeToMessages(convId: String) {
        messageJob?.cancel()
        messageJob = viewModelScope.launch {
            val convIds = if (convId.isEmpty() || convId == "new") listOf("new") else listOf(convId, "new")
            imDao.getMessagesFlowByConvIds(convIds).collect { localMessages ->
                _state.update { it.copy(messages = localMessages, loading = false) }
            }
        }
    }

    fun initSession(convId: String, toUserId: String, initPostId: String? = null) {
        currentConvId = convId
        targetUserId = toUserId
        targetPostId = initPostId

        imRepository.ensureRealtimeConnected()
        subscribeToMessages(convId)

        viewModelScope.launch {
            if (convId.isEmpty() || convId == "new") {
                val existingConv = imDao.getConversationByPeerId(toUserId)
                if (existingConv != null) {
                    currentConvId = existingConv.conversationId
                    imRepository.activeChatSessionId = currentConvId
                    subscribeToMessages(currentConvId)
                    imRepository.markSessionRead(currentConvId)
                    _state.update {
                        it.copy(
                            targetAvatar = existingConv.peerAvatar,
                            peerAuthLabel = existingConv.peerAuthLabel,
                        )
                    }
                }
            } else {
                imRepository.activeChatSessionId = convId
                imRepository.markSessionRead(convId)
                val conv = imDao.getConversation(convId)
                if (conv != null) {
                    _state.update {
                        it.copy(
                            targetAvatar = conv.peerAvatar,
                            peerAuthLabel = conv.peerAuthLabel,
                        )
                    }
                }
            }

            // 并行拉取对方真实实名/认证商家信息、好友关系与最新历史消息（绝不串行阻塞）
            launch {
                lsRepository.getUserPublicProfile(toUserId).onSuccess { profile ->
                    _state.update {
                        it.copy(
                            targetAvatar = profile.avatar ?: it.targetAvatar,
                            peerAuthLabel = profile.authLabel?.takeIf { l -> l.isNotBlank() } ?: it.peerAuthLabel,
                            peerIsMerchant = profile.isMerchant,
                        )
                    }
                }
            }

            launch {
                try {
                    val res = api.getFriendList()
                    if (res.code == 0 && res.data != null) {
                        val isF = res.data.friends.any { it.id == toUserId }
                        _state.update { it.copy(isFriend = isF) }
                    }
                } catch (_: Exception) {
                }
            }

            val resolvedConvId = currentConvId
            if (resolvedConvId.isNotEmpty() && resolvedConvId != "new") {
                launch {
                    imRepository.syncMessagesFromRest(resolvedConvId)
                }
            }

            // 从帖子详情点「私聊」进入时自动发送咨询信息卡片
            if (!initPostId.isNullOrEmpty() && !postCardSent) {
                postCardSent = true
                try {
                    val postRes = api.post(initPostId)
                    if (postRes.code == 0 && postRes.data != null) {
                        sendPostCard(postRes.data)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun fetchMyPosts() {
        viewModelScope.launch {
            lsRepository.posts(mine = true, page = 1, pageSize = 50).onSuccess { page ->
                _myPosts.value = page.list
            }
        }
    }

    fun sendPostCard(post: Post) {
        val cardJson = org.json.JSONObject().apply {
            put("id", post.id)
            put("title", post.title)
            put("price", post.price ?: 0.0)
            put("priceType", post.priceType)
            put("priceUnit", post.priceUnit ?: "")
            put("image", post.images.firstOrNull() ?: "")
        }.toString()
        sendMessage(cardJson, "post_card")
    }

    /** 0ms 同步清空输入框，后台立即写乐观气泡并触发 WS 优先 + HTTP 兜底投递 */
    fun sendMessage(content: String, type: String = "text") {
        val trimmed = content.trim()
        if (trimmed.isBlank() || targetUserId.isEmpty()) return
        val normalizedType = ImRepository.normalizeMsgType(type)
        if (normalizedType == "text") {
            _inputText.value = ""
        }
        viewModelScope.launch {
            imRepository.sendMessage(
                convId = currentConvId,
                toUserId = targetUserId,
                targetId = targetPostId,
                content = trimmed,
                type = normalizedType,
            )
        }
    }

    fun sendLocation(lat: Double, lng: Double, name: String, address: String) {
        val locJson = org.json.JSONObject().apply {
            put("lat", lat)
            put("lng", lng)
            put("name", name)
            put("address", address)
        }.toString()
        sendMessage(locJson, "location")
    }

    /**
     * 商业级图片发送流水线：
     * 1. 原生解码并压缩任意来源图片（完美兼容 50MP 原图与 HEIC/HEIF，自动 EXIF 矫正方向，≤600KB JPEG）；
     * 2. 0ms 本地乐观上屏（显示真实缩略图 + 上传中微动效，零等待感）；
     * 3. 上传至 /api/upload/upload-image 获取 HTTPS URL + SHA-256 存证摘要后，WS 优先 + HTTP 兜底平滑转正；
     * 4. 失败时保留本地文件并标红支持一键重发。
     */
    fun sendImageUris(context: Context, uris: List<Uri>) {
        if (uris.isEmpty() || targetUserId.isEmpty()) return
        val appContext = context.applicationContext
        uris.forEach { uri ->
            viewModelScope.launch {
                val clientMsgId = UUID.randomUUID().toString()
                val senderId = _state.value.currentUserId.ifBlank { authRepository.cachedMe()?.id.orEmpty() }
                val effectiveConvId = currentConvId.ifBlank { "new" }

                val preparedFile = withContext(Dispatchers.IO) {
                    try {
                        val dir = File(appContext.cacheDir, "chat_outbound").apply { mkdirs() }
                        val outFile = File(dir, "img_$clientMsgId.jpg")
                        val compressed = ImageCompressor.compressUri(
                            context = appContext,
                            uri = uri,
                            maxBytes = 600 * 1024,
                            maxSide = 1600,
                        )
                        outFile.writeBytes(compressed)
                        outFile
                    } catch (e: Exception) {
                        e.printStackTrace()
                        null
                    }
                }

                if (preparedFile == null || !preparedFile.exists()) {
                    _state.update { it.copy(error = "无法读取或压缩所选图片，请重试") }
                    return@launch
                }

                // 0ms 乐观写入本地图片消息
                imDao.upsertMessage(
                    LocalMessageEntity(
                        msgId = clientMsgId,
                        clientMsgId = clientMsgId,
                        conversationId = effectiveConvId,
                        senderId = senderId,
                        msgType = "image",
                        content = preparedFile.toURI().toString(),
                        localPath = preparedFile.absolutePath,
                        createdAt = System.currentTimeMillis(),
                        sendStatus = "SENDING",
                    )
                )

                uploadPreparedImageAndDispatch(clientMsgId, preparedFile)
            }
        }
    }

    private suspend fun uploadPreparedImageAndDispatch(clientMsgId: String, file: File) {
        try {
            val requestFile = file.asRequestBody("image/jpeg".toMediaTypeOrNull())
            val body = MultipartBody.Part.createFormData("image", file.name, requestFile)
            val res = withContext(Dispatchers.IO) { api.uploadChatImage(body) }
            val uploaded = res.data
            if (res.code == 0 && uploaded != null && uploaded.url.isNotBlank()) {
                imDao.updateMessageContentAndStatus(clientMsgId, uploaded.url, "SENDING")
                imRepository.dispatchPreparedMessage(
                    clientMsgId = clientMsgId,
                    toUserId = targetUserId,
                    targetId = targetPostId,
                    content = uploaded.url,
                    type = "image",
                    mediaHash = uploaded.mediaHash,
                )
            } else {
                val msg = res.message.ifBlank { "图片上传失败，请点击重发" }
                imDao.markMessageFailed(clientMsgId, msg)
                _state.update { it.copy(error = msg) }
            }
        } catch (e: Exception) {
            val msg = extractUploadError(e, "图片上传失败，请检查网络后重发")
            imDao.markMessageFailed(clientMsgId, msg)
            _state.update { it.copy(error = msg) }
        }
    }

    fun sendVoice(filePath: String, duration: Int) {
        if (targetUserId.isEmpty()) return
        viewModelScope.launch {
            val file = File(filePath)
            if (!file.exists()) return@launch
            val clientMsgId = UUID.randomUUID().toString()
            val senderId = _state.value.currentUserId.ifBlank { authRepository.cachedMe()?.id.orEmpty() }
            val effectiveConvId = currentConvId.ifBlank { "new" }

            imDao.upsertMessage(
                LocalMessageEntity(
                    msgId = clientMsgId,
                    clientMsgId = clientMsgId,
                    conversationId = effectiveConvId,
                    senderId = senderId,
                    msgType = "audio",
                    content = "${file.toURI()}|$duration",
                    localPath = file.absolutePath,
                    createdAt = System.currentTimeMillis(),
                    sendStatus = "SENDING",
                )
            )
            uploadPreparedVoiceAndDispatch(clientMsgId, file, duration)
        }
    }

    private suspend fun uploadPreparedVoiceAndDispatch(clientMsgId: String, file: File, duration: Int) {
        try {
            val requestFile = file.asRequestBody("audio/mp4".toMediaTypeOrNull())
            val body = MultipartBody.Part.createFormData("audio", file.name, requestFile)
            val res = withContext(Dispatchers.IO) { api.uploadAudio(body) }
            val uploaded = res.data
            if (res.code == 0 && uploaded != null && uploaded.url.isNotBlank()) {
                val payload = "${uploaded.url}|$duration"
                imDao.updateMessageContentAndStatus(clientMsgId, payload, "SENDING")
                imRepository.dispatchPreparedMessage(
                    clientMsgId = clientMsgId,
                    toUserId = targetUserId,
                    targetId = targetPostId,
                    content = payload,
                    type = "audio",
                    mediaHash = uploaded.mediaHash,
                )
            } else {
                val msg = res.message.ifBlank { "语音上传失败，请点击重发" }
                imDao.markMessageFailed(clientMsgId, msg)
                _state.update { it.copy(error = msg) }
            }
        } catch (e: Exception) {
            val msg = extractUploadError(e, "语音上传失败，请检查网络后重发")
            imDao.markMessageFailed(clientMsgId, msg)
            _state.update { it.copy(error = msg) }
        }
    }

    /** 一键重发失败的文本 / 图片 / 语音 / 卡片消息 */
    fun retryMessage(message: LocalMessageEntity) {
        if (targetUserId.isEmpty()) return
        viewModelScope.launch {
            val effectiveClientId = message.clientMsgId ?: message.msgId
            imDao.updateMessageContentAndStatus(effectiveClientId, message.content, "SENDING")
            val normType = ImRepository.normalizeMsgType(message.msgType)
            when {
                normType == "image" && !message.content.startsWith("http") -> {
                    val localFile = message.localPath?.let { File(it) }
                    if (localFile != null && localFile.exists()) {
                        uploadPreparedImageAndDispatch(effectiveClientId, localFile)
                    } else {
                        imDao.markMessageFailed(effectiveClientId, "本地原图已清理，请重新选择图片")
                        _state.update { it.copy(error = "本地原图已清理，请重新选择图片") }
                    }
                }
                normType == "audio" && !message.content.startsWith("http") -> {
                    val localFile = message.localPath?.let { File(it) }
                    val dur = message.content.substringAfter("|", "1").toIntOrNull() ?: 1
                    if (localFile != null && localFile.exists()) {
                        uploadPreparedVoiceAndDispatch(effectiveClientId, localFile, dur)
                    } else {
                        imDao.markMessageFailed(effectiveClientId, "本地语音缓存已失效，请重新录制")
                    }
                }
                else -> {
                    imRepository.dispatchPreparedMessage(
                        clientMsgId = effectiveClientId,
                        toUserId = targetUserId,
                        targetId = targetPostId,
                        content = message.content,
                        type = normType,
                    )
                }
            }
        }
    }

    fun recallMessage(messageId: String) {
        imRepository.recallMessage(currentConvId, messageId)
    }

    fun clearChatHistory() {
        imRepository.clearSessionMessagesLocallyAndSoftCursor(currentConvId)
    }

    fun toggleSelection(msgId: String) {
        val current = _selectedMessageIds.value
        _selectedMessageIds.value = if (current.contains(msgId)) current - msgId else current + msgId
    }

    fun clearSelection() {
        _selectedMessageIds.value = emptySet()
    }

    fun deleteSelectedMessages() {
        val toDelete = _selectedMessageIds.value
        if (toDelete.isEmpty()) return
        viewModelScope.launch {
            imDao.deleteMessages(toDelete)
            val count = imDao.getMessageCount(currentConvId)
            if (count == 0 && currentConvId.isNotBlank() && currentConvId != "new") {
                imRepository.hideConversation(currentConvId)
            }
            _selectedMessageIds.value = emptySet()
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun extractUploadError(e: Exception, fallback: String): String {
        if (e is HttpException) {
            val raw = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val serverMsg = runCatching {
                    json.parseToJsonElement(raw).jsonObject["message"]?.jsonPrimitive?.content
                }.getOrNull()
                if (!serverMsg.isNullOrBlank()) return serverMsg
            }
        }
        return fallback
    }

    override fun onCleared() {
        super.onCleared()
        typingClearJob?.cancel()
        imRepository.activeChatSessionId = null
    }
}

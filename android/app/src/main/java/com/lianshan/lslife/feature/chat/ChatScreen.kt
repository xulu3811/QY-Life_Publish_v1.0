package com.qingyuan.lslife.feature.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.qingyuan.lslife.core.database.LocalMessageEntity
import com.qingyuan.lslife.ui.components.GoogleAvatar
import com.qingyuan.lslife.ui.components.LoadingBox
import com.qingyuan.lslife.ui.components.resolveMediaUrl
import com.qingyuan.lslife.ui.theme.Dimens
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val LEGACY_IMAGE_URL_REGEX =
    Regex("^https?://\\S+/uploads/\\S+\\.(webp|jpg|jpeg|png|gif)(\\?.*)?$|^/uploads/\\S+\\.(webp|jpg|jpeg|png|gif)$", RegexOption.IGNORE_CASE)

/** 兼容大小写类型与历史误存为 text 的图片 URL / 信息卡片 JSON */
private fun resolveEffectiveMessageType(message: LocalMessageEntity): String {
    val raw = message.msgType.trim().lowercase()
    return when {
        raw == "recalled" -> "recalled"
        raw == "image" || raw == "img" || raw == "photo" -> "image"
        raw == "post_card" || raw == "product" || raw == "product_card" || raw == "card" -> "post_card"
        raw == "audio" || raw == "voice" -> "audio"
        raw == "location" -> "location"
        else -> {
            val content = message.content.trim()
            when {
                LEGACY_IMAGE_URL_REGEX.matches(content) || content.startsWith("base64:") -> "image"
                content.startsWith("{") && content.contains("\"id\"") && content.contains("\"title\"") -> "post_card"
                content.startsWith("{") && content.contains("\"lat\"") && content.contains("\"lng\"") -> "location"
                else -> "text"
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    sessionId: String,
    targetUserId: String,
    targetName: String,
    initPostId: String? = null,
    onNavigateToProfile: (String) -> Unit,
    onNavigateToPostDetail: (String) -> Unit,
    onBack: () -> Unit,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val text by viewModel.inputText.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedMessageIds.collectAsStateWithLifecycle()
    val myPosts by viewModel.myPosts.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scheme = MaterialTheme.colorScheme

    val recorderHelper = remember { AudioRecorderHelper(context) }
    val audioManager = remember { AudioManager(context) }
    var isRecording by remember { mutableStateOf(false) }
    var isCancelled by remember { mutableStateOf(false) }
    var amplitude by remember { mutableIntStateOf(0) }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var showEmojiPanel by remember { mutableStateOf(false) }
    var showPostPickerSheet by remember { mutableStateOf(false) }
    var fullscreenImageModel by remember { mutableStateOf<Any?>(null) }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(100)
            amplitude = recorderHelper.getMaxAmplitude()
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) {
            Toast.makeText(context, "需要麦克风权限才能发送语音", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose { audioManager.release() }
    }

    var previewUris by remember { mutableStateOf<List<Uri>?>(null) }
    var cropIndex by remember { mutableIntStateOf(-1) }

    val cropImageLauncher = rememberLauncherForActivityResult(com.canhub.cropper.CropImageContract()) { result ->
        if (result.isSuccessful) {
            val uriContent = result.uriContent
            if (uriContent != null && cropIndex >= 0 && previewUris != null) {
                val mutList = previewUris!!.toMutableList()
                mutList[cropIndex] = uriContent
                previewUris = mutList
            }
        }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9)) { uris ->
        if (uris.isNotEmpty()) {
            previewUris = uris
        }
    }

    LaunchedEffect(sessionId, targetUserId, initPostId) {
        viewModel.initSession(sessionId, targetUserId, initPostId)
    }

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    var selectedMsgForAction by remember { mutableStateOf<LocalMessageEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.error) {
        val err = state.error
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            viewModel.clearError()
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = scheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(
                color = scheme.surface,
                shadowElevation = 1.dp,
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(56.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selectedIds.isNotEmpty()) {
                            IconButton(onClick = { viewModel.clearSelection() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "取消选择", tint = scheme.onSurface)
                            }
                            Text(
                                text = "已选择 ${selectedIds.size} 条",
                                fontSize = Dimens.topBarTitleText,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { viewModel.deleteSelectedMessages() }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = scheme.error)
                            }
                        } else {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = targetName,
                                        fontSize = Dimens.topBarTitleText,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val badge = state.peerAuthLabel
                                    if (!badge.isNullOrBlank()) {
                                        Surface(
                                            color = scheme.primaryContainer,
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = badge,
                                                color = scheme.onPrimaryContainer,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (state.peerTyping) {
                                        Text(
                                            text = "对方正在输入...",
                                            color = scheme.primary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.VerifiedUser,
                                            contentDescription = null,
                                            tint = if (state.wsConnected) scheme.primary else scheme.onSurfaceVariant,
                                            modifier = Modifier.size(11.dp),
                                        )
                                        Text(
                                            text = if (state.wsConnected) "端到端加密存证 · 在线直连" else "网络重连中（支持自动补发）",
                                            color = scheme.onSurfaceVariant,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { onNavigateToProfile(targetUserId) }) {
                                Icon(Icons.Filled.Person, contentDescription = "对方主页", tint = scheme.onSurface)
                            }
                            IconButton(onClick = { showClearConfirm = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "会话设置", tint = scheme.onSurface)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        },
        bottomBar = {
            Surface(
                color = scheme.surface,
                shadowElevation = 6.dp,
            ) {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.7f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .navigationBarsPadding(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 按住说话语音按钮
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surfaceVariant)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown()
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                            recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            return@awaitEachGesture
                                        }

                                        isRecording = true
                                        isCancelled = false
                                        recorderHelper.startRecording()

                                        var upEvent: PointerInputChange? = null
                                        do {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull()
                                            if (change != null) {
                                                isCancelled = change.position.y < -150f
                                                if (!change.pressed) {
                                                    upEvent = change
                                                }
                                            }
                                        } while (upEvent == null)

                                        isRecording = false
                                        val result = recorderHelper.stopRecording()
                                        if (isCancelled) {
                                            result?.first?.delete()
                                        } else if (result != null) {
                                            viewModel.sendVoice(result.first.absolutePath, result.second)
                                        } else {
                                            Toast.makeText(context, "说话时间太短（需大于 1 秒）", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Mic, contentDescription = "按住说话", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }

                        Crossfade(targetState = isRecording, modifier = Modifier.weight(1f), label = "recording_ui") { recording ->
                            if (recording) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(if (isCancelled) scheme.errorContainer else scheme.surfaceVariant)
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(scheme.error))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "录音中...",
                                        color = scheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val barHeight = (amplitude / 32767f * 18).toInt().coerceIn(3, 18).dp
                                    Box(modifier = Modifier.width(4.dp).height(barHeight).clip(CircleShape).background(scheme.error))
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = if (isCancelled) "松开取消" else "上滑取消",
                                        color = if (isCancelled) scheme.error else scheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    BasicTextField(
                                        value = text,
                                        onValueChange = { viewModel.updateInputText(it) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(focusRequester)
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    showEmojiPanel = false
                                                }
                                            },
                                        cursorBrush = SolidColor(scheme.primary),
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface, fontSize = 15.sp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                        decorationBox = { innerTextField ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 40.dp, max = 96.dp)
                                                    .clip(RoundedCornerShape(20.dp))
                                                    .background(scheme.surfaceVariant)
                                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Box(modifier = Modifier.weight(1f)) {
                                                    if (text.isEmpty()) {
                                                        Text("输入消息...", color = scheme.onSurfaceVariant, fontSize = 14.sp)
                                                    }
                                                    innerTextField()
                                                }
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Icon(
                                                    imageVector = Icons.Filled.Face,
                                                    contentDescription = "表情",
                                                    tint = if (showEmojiPanel) scheme.primary else scheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clickable(
                                                            interactionSource = remember { MutableInteractionSource() },
                                                            indication = null,
                                                        ) {
                                                            if (showEmojiPanel) {
                                                                showEmojiPanel = false
                                                                focusRequester.requestFocus()
                                                                keyboardController?.show()
                                                            } else {
                                                                keyboardController?.hide()
                                                                showEmojiPanel = true
                                                            }
                                                        },
                                                )
                                            }
                                        },
                                    )

                                    // 发送我的同城信息卡片（严格合规，无电商购物车）
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                viewModel.fetchMyPosts()
                                                showPostPickerSheet = true
                                            }
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Description,
                                            contentDescription = "发信息",
                                            tint = scheme.onSurfaceVariant,
                                            modifier = Modifier.size(21.dp),
                                        )
                                        Text("发信息", fontSize = 10.sp, color = scheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        // 发图 / 发送按钮
                        Crossfade(targetState = text.isNotBlank(), label = "send_anim", animationSpec = tween(160)) { hasText ->
                            if (hasText) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(scheme.primary)
                                        .clickable { viewModel.sendMessage(text) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "发送",
                                        tint = scheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(scheme.surfaceVariant)
                                        .clickable {
                                            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "发送图片", tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = showEmojiPanel) {
                        EmojiPicker(
                            onEmojiSelected = { emoji -> viewModel.updateInputText(text + emoji) },
                            onBackspace = {
                                if (text.isNotEmpty()) {
                                    val codePoint = Character.codePointBefore(text, text.length)
                                    val charCount = Character.charCount(codePoint)
                                    viewModel.updateInputText(text.substring(0, text.length - charCount))
                                }
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        if (state.loading && state.messages.isEmpty()) {
            LoadingBox(Modifier.padding(padding).fillMaxSize())
            return@Scaffold
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(scheme.background),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
            reverseLayout = true,
        ) {
            val reversedMessages = state.messages.reversed()
            itemsIndexed(
                items = reversedMessages,
                key = { _, item -> item.msgId },
            ) { index, message ->
                val isMe = message.senderId == state.currentUserId
                val showTime = if (index == reversedMessages.size - 1) {
                    true
                } else {
                    val prevMsg = reversedMessages[index + 1]
                    (message.createdAt - prevMsg.createdAt) > 5 * 60 * 1000L
                }
                val effectiveType = resolveEffectiveMessageType(message)

                Column(modifier = Modifier.fillMaxWidth()) {
                    if (showTime) {
                        Text(
                            text = formatTime(message.createdAt),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 10.dp),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (selectedIds.isNotEmpty()) {
                            Checkbox(
                                checked = selectedIds.contains(message.msgId),
                                onCheckedChange = { viewModel.toggleSelection(message.msgId) },
                                modifier = Modifier.padding(end = 6.dp),
                                colors = CheckboxDefaults.colors(checkedColor = scheme.primary),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            if (effectiveType == "recalled") {
                                RecalledMessagePill(text = message.content)
                            } else {
                                ChatBubble(
                                    message = message,
                                    effectiveType = effectiveType,
                                    isMe = isMe,
                                    avatarUrl = if (isMe) state.currentUserAvatar else state.targetAvatar,
                                    nickname = if (isMe) state.currentUserName else targetName,
                                    audioManager = audioManager,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            viewModel.toggleSelection(message.msgId)
                                        }
                                    },
                                    onLongPress = {
                                        if (selectedIds.isEmpty()) {
                                            selectedMsgForAction = message
                                        }
                                    },
                                    onRetry = { viewModel.retryMessage(message) },
                                    onOpenImage = { model -> fullscreenImageModel = model },
                                    onNavigateToPostDetail = onNavigateToPostDetail,
                                )
                            }
                        }
                    }
                }
            }

            if (!state.isFriend) {
                item(key = "non_friend_safety_tip") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            color = scheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = "对方还不是你的好友，线下见面核验信息更安心",
                                color = scheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    // 长按消息操作菜单（复制 / 5分钟内撤回 / 重发 / 多选）
    selectedMsgForAction?.let { targetMsg ->
        val effType = resolveEffectiveMessageType(targetMsg)
        val canRecall = targetMsg.senderId == state.currentUserId &&
            targetMsg.sendStatus == "SENT" &&
            isWithinFiveMinutes(targetMsg.createdAt)
        AlertDialog(
            onDismissRequest = { selectedMsgForAction = null },
            title = { Text("消息操作", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (effType == "text") {
                        Text(
                            text = "复制文本",
                            color = scheme.onSurface,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    clipboard.setText(AnnotatedString(targetMsg.content))
                                    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                                    selectedMsgForAction = null
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                    }
                    if (targetMsg.sendStatus == "FAILED" && targetMsg.senderId == state.currentUserId) {
                        Text(
                            text = "重新发送",
                            color = scheme.primary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    viewModel.retryMessage(targetMsg)
                                    selectedMsgForAction = null
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                    }
                    if (canRecall) {
                        Text(
                            text = "撤回消息（5 分钟内有效）",
                            color = scheme.error,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    viewModel.recallMessage(targetMsg.msgId)
                                    selectedMsgForAction = null
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                    }
                    Text(
                        text = "多选删除",
                        color = scheme.onSurface,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                viewModel.toggleSelection(targetMsg.msgId)
                                selectedMsgForAction = null
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selectedMsgForAction = null }) {
                    Text("取消", color = scheme.onSurfaceVariant)
                }
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空聊天记录") },
            text = { Text("确定要清空当前页面的本地聊天记录吗？（仅清除您的展示记录，不影响司法合规存证）") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearChatHistory()
                    showClearConfirm = false
                }) { Text("清空", color = scheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }

    if (previewUris != null) {
        SendImagePreviewScreen(
            uris = previewUris!!,
            onClose = { previewUris = null },
            onCropRequest = { index, uri ->
                cropIndex = index
                val cropOptions = com.canhub.cropper.CropImageContractOptions(
                    uri,
                    com.canhub.cropper.CropImageOptions(
                        imageSourceIncludeGallery = false,
                        imageSourceIncludeCamera = false,
                        activityTitle = "裁剪图片",
                        cropMenuCropButtonTitle = "完成",
                    ),
                )
                cropImageLauncher.launch(cropOptions)
            },
            onSend = { finalUris ->
                previewUris = null
                viewModel.sendImageUris(context, finalUris)
            },
        )
    }

    // 全屏图片高清缩放查看弹窗
    fullscreenImageModel?.let { imgModel ->
        FullscreenImageDialog(
            model = imgModel,
            onDismiss = { fullscreenImageModel = null },
        )
    }

    if (showPostPickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPostPickerSheet = false },
            containerColor = scheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text(
                    text = "发送我的同城信息",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                if (myPosts.isEmpty()) {
                    Text(
                        text = "您暂未发布同城信息",
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(vertical = 32.dp)
                            .align(Alignment.CenterHorizontally),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        items(myPosts) { post ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.sendPostCard(post)
                                        showPostPickerSheet = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = resolveMediaUrl(post.images.firstOrNull()),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(scheme.surfaceVariant),
                                    contentScale = ContentScale.Crop,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = post.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val priceLabel = if (post.price == null || post.price <= 0.0) {
                                        "面议"
                                    } else {
                                        "¥${formatPriceNumber(post.price)}"
                                    }
                                    Text(
                                        text = priceLabel,
                                        color = scheme.primary,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun FullscreenImageDialog(
    model: Any,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.scrim)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale > 1f) offset + pan else Offset.Zero
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = model,
                contentDescription = "查看高清大图",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(14.dp)
                    .clip(CircleShape)
                    .background(scheme.surface.copy(alpha = 0.72f)),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "关闭大图", tint = scheme.onSurface)
            }
        }
    }
}

@Composable
fun RecalledMessagePill(text: String) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = scheme.surfaceVariant.copy(alpha = 0.75f),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = text,
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatBubble(
    message: LocalMessageEntity,
    effectiveType: String,
    isMe: Boolean,
    avatarUrl: String?,
    nickname: String,
    audioManager: AudioManager,
    onClick: () -> Unit = {},
    onLongPress: () -> Unit,
    onRetry: () -> Unit = {},
    onOpenImage: (Any) -> Unit = {},
    onNavigateToPostDetail: (String) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val bubbleShape = RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomStart = if (isMe) 16.dp else 4.dp,
        bottomEnd = if (isMe) 4.dp else 16.dp,
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!isMe) {
            GoogleAvatar(url = avatarUrl, size = 38.dp)
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (!isMe) {
                Text(
                    text = nickname,
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp, start = 4.dp),
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 发送端状态指示（发送中 / 失败一键重发 / 已读）
                if (isMe) {
                    when (message.sendStatus) {
                        "SENDING" -> {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(14.dp)
                                    .padding(bottom = 2.dp),
                                strokeWidth = 1.8.dp,
                                color = scheme.primary,
                            )
                        }
                        "FAILED" -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(scheme.errorContainer)
                                    .clickable { onRetry() }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = "发送失败，点击重发",
                                    tint = scheme.error,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("重发", fontSize = 10.sp, color = scheme.error, fontWeight = FontWeight.Bold)
                            }
                        }
                        else -> {
                            Text(
                                text = if (message.isPeerRead) "已读" else "已送达",
                                fontSize = 10.sp,
                                color = if (message.isPeerRead) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    }
                }

                // 按消息类型渲染商业级富媒体气泡
                when (effectiveType) {
                    "image" -> {
                        val imageModel: Any = remember(message.localPath, message.content) {
                            val localFile = message.localPath?.let { File(it) }
                            when {
                                localFile != null && localFile.exists() -> localFile
                                message.content.startsWith("base64:") -> {
                                    try {
                                        Base64.decode(message.content.removePrefix("base64:"), Base64.DEFAULT)
                                    } catch (e: Exception) {
                                        Log.e("ChatScreen", "Base64 decode failed", e)
                                        message.content
                                    }
                                }
                                else -> resolveMediaUrl(message.content) ?: message.content
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                            color = scheme.surfaceVariant,
                            modifier = Modifier
                                .widthIn(min = 110.dp, max = 210.dp)
                                .heightIn(min = 90.dp, max = 240.dp)
                                .combinedClickable(
                                    onClick = {
                                        onClick()
                                        onOpenImage(imageModel)
                                    },
                                    onLongClick = onLongPress,
                                ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                AsyncImage(
                                    model = imageModel,
                                    contentDescription = "聊天图片",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .widthIn(min = 110.dp, max = 210.dp)
                                        .heightIn(min = 90.dp, max = 240.dp),
                                    placeholder = painterResource(id = android.R.drawable.ic_menu_gallery),
                                    error = painterResource(id = android.R.drawable.stat_notify_error),
                                )
                                if (message.sendStatus == "SENDING") {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .background(scheme.scrim.copy(alpha = 0.36f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(26.dp),
                                            strokeWidth = 2.5.dp,
                                            color = scheme.onPrimary,
                                        )
                                    }
                                } else if (message.sendStatus == "FAILED") {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .background(scheme.scrim.copy(alpha = 0.45f))
                                            .clickable { onRetry() },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Filled.Refresh, contentDescription = "重发图片", tint = scheme.onPrimary, modifier = Modifier.size(24.dp))
                                            Text("点击重发", color = scheme.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "post_card" -> {
                        val cardData = remember(message.content) {
                            runCatching { org.json.JSONObject(message.content) }.getOrNull()
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.surface,
                            border = BorderStroke(0.5.dp, scheme.outlineVariant),
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .width(228.dp)
                                .combinedClickable(
                                    onClick = {
                                        val id = cardData?.optString("id").orEmpty()
                                        if (id.isNotEmpty()) onNavigateToPostDetail(id) else onClick()
                                    },
                                    onLongClick = onLongPress,
                                ),
                        ) {
                            if (cardData != null) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    val imgRaw = cardData.optString("image")
                                    val imageUrl = resolveMediaUrl(imgRaw)
                                    if (!imageUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = imageUrl,
                                            contentDescription = "信息配图",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(126.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(scheme.surfaceVariant),
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    Text(
                                        text = cardData.optString("title", "清远同城信息"),
                                        color = scheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val p = cardData.optDouble("price", 0.0)
                                        val priceText = if (p <= 0.0 || p.isNaN()) "面议" else "¥${formatPriceNumber(p)}"
                                        Text(
                                            text = priceText,
                                            color = scheme.primary,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = "查看详情 >",
                                            color = scheme.onSurfaceVariant,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "信息卡片",
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }

                    "location" -> {
                        val locData = remember(message.content) {
                            runCatching { org.json.JSONObject(message.content) }.getOrNull()
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.surface,
                            border = BorderStroke(0.5.dp, scheme.outlineVariant),
                            modifier = Modifier
                                .width(220.dp)
                                .combinedClickable(onClick = onClick, onLongClick = onLongPress),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.LocationOn, contentDescription = "位置", tint = scheme.primary, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = locData?.optString("name", "位置信息") ?: "位置信息",
                                        color = scheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = locData?.optString("address", "") ?: "",
                                    color = scheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    "audio" -> {
                        var duration = 1
                        var audioUrl = ""
                        val voiceJson = remember(message.content) {
                            runCatching { org.json.JSONObject(message.content) }.getOrNull()
                        }
                        if (voiceJson != null) {
                            duration = voiceJson.optInt("duration", 1)
                            audioUrl = voiceJson.optString("url")
                        } else if (message.content.contains("|")) {
                            val parts = message.content.split("|")
                            audioUrl = parts[0]
                            duration = parts.getOrNull(1)?.toIntOrNull() ?: 1
                        }
                        val resolvedAudioUrl = resolveMediaUrl(audioUrl) ?: audioUrl.replace("http://", "https://")
                        val currentPlayingUrl by audioManager.currentPlayingUrl.collectAsStateWithLifecycle()
                        val isPlaying by audioManager.isPlaying.collectAsStateWithLifecycle()
                        val isThisPlaying = currentPlayingUrl == resolvedAudioUrl && isPlaying

                        Box(
                            modifier = Modifier
                                .clip(bubbleShape)
                                .background(if (isMe) scheme.primary else scheme.surface)
                                .combinedClickable(
                                    onClick = {
                                        if (resolvedAudioUrl.isNotBlank()) {
                                            audioManager.playAudio(resolvedAudioUrl)
                                        }
                                        onClick()
                                    },
                                    onLongClick = onLongPress,
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            val fg = if (isMe) scheme.onPrimary else scheme.onSurface
                            Row(
                                modifier = Modifier.widthIn(min = 68.dp, max = (68 + duration * 5).coerceAtMost(180).dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
                            ) {
                                if (isMe) {
                                    Text("${duration}\"", color = fg, fontSize = 14.sp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        if (isThisPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                        contentDescription = "播放语音",
                                        tint = fg,
                                        modifier = Modifier.size(20.dp),
                                    )
                                } else {
                                    Icon(
                                        if (isThisPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                        contentDescription = "播放语音",
                                        tint = fg,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("${duration}\"", color = fg, fontSize = 14.sp)
                                }
                            }
                        }
                    }

                    else -> {
                        Surface(
                            shape = bubbleShape,
                            color = if (isMe) scheme.primary else scheme.surface,
                            border = if (isMe) null else BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .widthIn(max = 252.dp)
                                .combinedClickable(onClick = onClick, onLongClick = onLongPress),
                        ) {
                            Text(
                                text = message.content,
                                color = if (isMe) scheme.onPrimary else scheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 15.sp,
                                lineHeight = 21.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }

        if (isMe) {
            Spacer(modifier = Modifier.width(8.dp))
            GoogleAvatar(url = avatarUrl, size = 38.dp)
        }
    }
}

private fun isWithinFiveMinutes(createdAt: Long): Boolean {
    val elapsed = System.currentTimeMillis() - createdAt
    return elapsed in 0..(5 * 60_000L)
}

private fun formatPriceNumber(price: Double): String {
    return if (price % 1.0 == 0.0) price.toLong().toString() else String.format(Locale.US, "%.2f", price)
}

private fun formatTime(createdAt: Long): String {
    return try {
        val date = Date(createdAt)
        val outFormat = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = TimeZone.getDefault() }
        outFormat.format(date)
    } catch (_: Exception) {
        ""
    }
}

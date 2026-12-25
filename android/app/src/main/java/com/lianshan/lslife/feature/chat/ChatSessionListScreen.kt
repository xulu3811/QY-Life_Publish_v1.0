package com.qingyuan.lslife.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.core.database.LocalConversationEntity
import com.qingyuan.lslife.ui.components.GoogleAvatar
import com.qingyuan.lslife.ui.components.LoadingBox
import com.qingyuan.lslife.ui.theme.Dimens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatSessionListScreen(
    onNavigateToChat: (sessionId: String, targetUserId: String, targetName: String) -> Unit,
    viewModel: ChatSessionListViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    var selectedSessionForAction by remember { mutableStateOf<LocalConversationEntity?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = "消息",
                            fontSize = Dimens.topBarTitleText,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = scheme.surface,
                        scrolledContainerColor = scheme.surface
                    )
                )
                HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (state.loading && state.sessions.isEmpty()) {
                LoadingBox(Modifier.weight(1f).fillMaxWidth())
                return@Column
            }

            if (state.sessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(scheme.primaryContainer.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Text(
                            text = "暂无私聊会话",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "在首页或分类浏览信息时点击「联系」，即可与清远本地发布者端到端加密沟通",
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
                return@Column
            }

            Surface(
                shape = RoundedCornerShape(Dimens.cardRadius),
                color = scheme.surface,
                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.screenPadding, vertical = 10.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    itemsIndexed(state.sessions, key = { _, it -> it.conversationId }) { index, session ->
                        ChatSessionItem(
                            session = session,
                            isPinned = state.pinnedIds.contains(session.conversationId),
                            onClick = {
                                onNavigateToChat(session.conversationId, session.peerId, session.peerName)
                            },
                            onLongClick = {
                                selectedSessionForAction = session
                            }
                        )
                        if (index < state.sessions.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 74.dp, end = 14.dp),
                                thickness = 0.5.dp,
                                color = scheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (selectedSessionForAction != null) {
        val session = selectedSessionForAction!!
        ModalBottomSheet(
            onDismissRequest = { selectedSessionForAction = null },
            sheetState = sheetState,
            containerColor = scheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "会话操作 · ${session.peerName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    color = scheme.onSurface
                )
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.6f))
                val isPinned = state.pinnedIds.contains(session.conversationId)
                ListItem(
                    headlineContent = { Text(if (isPinned) "取消置顶" else "置顶会话") },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = null,
                            tint = scheme.primary
                        )
                    },
                    modifier = Modifier.clickable {
                        viewModel.togglePinSession(session.conversationId)
                        selectedSessionForAction = null
                    }
                )
                ListItem(
                    headlineContent = { Text("删除会话", color = scheme.error) },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            tint = scheme.error
                        )
                    },
                    modifier = Modifier.clickable {
                        viewModel.deleteSession(session.conversationId)
                        selectedSessionForAction = null
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatSessionItem(
    session: LocalConversationEntity,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isPinned) scheme.primaryContainer.copy(alpha = 0.22f) else scheme.surface)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GoogleAvatar(url = session.peerAvatar, size = 48.dp)

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = session.peerName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isPinned) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = "已置顶",
                        modifier = Modifier.size(13.dp),
                        tint = scheme.primary
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            val displayMessage = when {
                session.lastMessage.startsWith("http") && (session.lastMessage.contains("chat_imgs") || session.lastMessage.matches(Regex(".*\\.(jpg|jpeg|png|gif|webp)(\\?.*)?", RegexOption.IGNORE_CASE))) -> "[图片]"
                session.lastMessage.startsWith("http") && (session.lastMessage.contains("chat_audio") || session.lastMessage.matches(Regex(".*\\.(mp3|m4a|wav|aac|ogg)(\\?.*)?", RegexOption.IGNORE_CASE))) -> "[语音]"
                session.lastMessage.trim().startsWith("{") && session.lastMessage.contains("\"id\"") && session.lastMessage.contains("\"title\"") -> "[商品/服务]"
                session.lastMessage.trim().startsWith("{") && session.lastMessage.contains("\"lat\"") && session.lastMessage.contains("\"lng\"") -> "[位置]"
                else -> session.lastMessage
            }
            Text(
                text = displayMessage,
                fontSize = 13.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            val timeStr = remember(session.lastMessageAt) {
                SimpleDateFormat("HH:mm", Locale.US).format(Date(session.lastMessageAt))
            }
            Text(
                text = timeStr,
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant
            )

            if (session.unreadCount > 0) {
                Spacer(modifier = Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(CircleShape)
                        .background(scheme.error)
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (session.unreadCount > 99) "99+" else session.unreadCount.toString(),
                        color = scheme.onError,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

package com.qingyuan.lslife.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Publish
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.core.model.Post
import com.qingyuan.lslife.ui.components.EmptyState
import com.qingyuan.lslife.ui.components.LoadingBox
import com.qingyuan.lslife.ui.components.NetworkImage
import com.qingyuan.lslife.ui.components.StatusChip
import com.qingyuan.lslife.ui.components.StatusTone
import com.qingyuan.lslife.ui.components.isPresetCoverUrl
import com.qingyuan.lslife.ui.theme.Dimens

private val MY_POST_FILTER_TABS = listOf(
    "ALL" to "全部",
    "DRAFT" to "草稿箱",
    "PENDING" to "审核中",
    "PUBLISHED" to "展示中",
    "ARCHIVED" to "已下架",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyPostsScreen(
    onBack: () -> Unit,
    onEditPost: (String) -> Unit,
    viewModel: MyPostsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(Unit) { viewModel.load() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("我的发布", fontSize = Dimens.topBarTitleText, fontWeight = FontWeight.Bold, color = scheme.onSurface) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = scheme.onSurface)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface)
                )
                HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = scheme.background
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // M3 状态筛选胶囊条（含草稿箱）
            Surface(color = scheme.surface, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(MY_POST_FILTER_TABS) { (key, label) ->
                        val count = viewModel.countForFilter(key)
                        FilterChip(
                            selected = state.activeFilter == key,
                            onClick = { viewModel.selectFilter(key) },
                            label = {
                                Text(
                                    text = if (count > 0) "$label ($count)" else label,
                                    fontSize = 12.sp,
                                    fontWeight = if (state.activeFilter == key) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }
            }

            if (state.loading && state.allPosts.isEmpty()) {
                LoadingBox(Modifier.fillMaxSize())
                return@Column
            }

            if (state.posts.isEmpty()) {
                EmptyState(
                    title = if (state.activeFilter == "DRAFT") "草稿箱空空如也" else "暂无相关发布内容",
                    modifier = Modifier.fillMaxSize()
                )
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = Dimens.screenPadding, vertical = Dimens.sectionGap),
                verticalArrangement = Arrangement.spacedBy(Dimens.sectionGap)
            ) {
                items(state.posts, key = { it.id }) { post ->
                    MyPostCard(
                        post = post,
                        onEdit = { onEditPost(post.id) },
                        onDelist = { viewModel.updateStatus(post.id, "PAUSED") },
                        onRelist = { viewModel.updateStatus(post.id, "PUBLISHED") },
                        onRefresh = { viewModel.refreshPost(post.id) },
                        onDelete = { viewModel.deletePost(post.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MyPostCard(
    post: Post,
    onEdit: () -> Unit,
    onDelist: () -> Unit,
    onRelist: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val statusUpper = post.status.uppercase()
    val statusText = when (statusUpper) {
        "DRAFT" -> "草稿"
        "PUBLISHED" -> "展示中"
        "PENDING_AUTO", "PENDING_MANUAL", "PENDING_REVIEW", "AI_REVIEWING", "MANUAL_REVIEWING" -> "审核中"
        "REJECTED" -> "已驳回"
        "PAUSED" -> "已暂停"
        "EXPIRED" -> "已过期"
        "TAKEN_DOWN" -> "违规下架"
        "REMOVED", "ARCHIVED" -> "已下架"
        else -> post.status
    }
    val statusTone = when (statusUpper) {
        "DRAFT" -> StatusTone.Neutral
        "PUBLISHED" -> StatusTone.Success
        "PENDING_AUTO", "PENDING_MANUAL", "PENDING_REVIEW", "AI_REVIEWING", "MANUAL_REVIEWING" -> StatusTone.Warning
        "REJECTED", "TAKEN_DOWN" -> StatusTone.Error
        else -> StatusTone.Neutral
    }

    val priceLabel = when (post.priceType.uppercase()) {
        "FREE" -> "免费"
        "NEGOTIABLE" -> "面议"
        "RANGE" -> {
            val minY = post.priceMinCents?.div(100)
            val maxY = post.priceMaxCents?.div(100)
            if (minY != null && maxY != null) "¥$minY~$maxY ${post.priceUnit.orEmpty()}" else "区间面议"
        }
        else -> if (post.price != null && post.price > 0) "¥${post.price} ${post.priceUnit.orEmpty()}" else null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cardRadius),
        color = scheme.surface,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(Dimens.md).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                val cover = post.images.firstOrNull()
                Box(modifier = Modifier.size(80.dp)) {
                    NetworkImage(
                        url = cover,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium)
                    )
                    if (isPresetCoverUrl(cover)) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp)
                                .background(scheme.scrim.copy(alpha = 0.62f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Text("示意图", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = scheme.inverseOnSurface)
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = post.title.ifBlank { "未命名草稿" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusChip(statusText, statusTone)
                    }
                    Text(
                        text = post.description.ifBlank { "尚未填写详情描述" },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!priceLabel.isNullOrBlank()) {
                        Text(
                            text = priceLabel.trim(),
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if ((statusUpper == "REJECTED" || statusUpper == "TAKEN_DOWN") && !post.reviewNote.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(scheme.errorContainer.copy(alpha = 0.6f), MaterialTheme.shapes.small)
                        .padding(Dimens.sm)
                ) {
                    Text(
                        text = "审核说明: ${post.reviewNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onErrorContainer
                    )
                }
            }

            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (statusUpper != "TAKEN_DOWN") {
                    TextButton(
                        onClick = onEdit,
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.primary)
                    ) {
                        Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (statusUpper == "DRAFT") "继续编辑" else "修改", fontWeight = FontWeight.SemiBold)
                    }
                }

                if (statusUpper == "PUBLISHED" || statusUpper == "EXPIRED") {
                    TextButton(
                        onClick = onRefresh,
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.primary)
                    ) {
                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("擦亮")
                    }
                }

                if (statusUpper == "PUBLISHED") {
                    TextButton(
                        onClick = onDelist,
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant)
                    ) {
                        Icon(Icons.Outlined.VisibilityOff, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("下架")
                    }
                } else if (statusUpper == "PAUSED") {
                    TextButton(
                        onClick = onRelist,
                        colors = ButtonDefaults.textButtonColors(contentColor = scheme.primary)
                    ) {
                        Icon(Icons.Outlined.Publish, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重新上架")
                    }
                }

                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)
                ) {
                    Icon(Icons.Outlined.Delete, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("删除")
                }
            }
        }
    }
}

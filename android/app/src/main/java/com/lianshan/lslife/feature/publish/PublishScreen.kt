package com.qingyuan.lslife.feature.publish

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.qingyuan.lslife.core.model.CategoryNode
import com.qingyuan.lslife.core.model.Post
import com.qingyuan.lslife.core.network.PresetCoverItem
import com.qingyuan.lslife.core.network.SmartCopyVariant
import com.qingyuan.lslife.core.utils.LocationHelper
import com.qingyuan.lslife.core.utils.LocationRegionResult
import com.qingyuan.lslife.ui.components.AddressPickerBottomSheet
import com.qingyuan.lslife.ui.components.CategoryIconView
import com.qingyuan.lslife.ui.components.GoogleAvatar
import com.qingyuan.lslife.ui.components.isPresetCoverUrl
import com.qingyuan.lslife.ui.components.resolveMediaUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PublishScreen(
    postId: String? = null,
    viewModel: PublishViewModel = hiltViewModel(),
    onClose: () -> Unit = {},
    onOpenPost: (String) -> Unit = {},
    onBackHome: () -> Unit = {},
    onOpenRealName: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showCategoryBottomSheet by remember { mutableStateOf(false) }
    var showAddressPicker by remember { mutableStateOf(false) }
    var showPresetGallerySheet by remember { mutableStateOf(false) }
    var showDraftBoxSheet by remember { mutableStateOf(false) }
    var showPreviewSheet by remember { mutableStateOf(false) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }

    val categoryMeta = remember(state.categoryId) { getCategoryMeta(state.categoryId) }
    val isDemand = state.intent == "DEMAND"

    BackHandler(enabled = viewModel.hasUnsavedChanges()) {
        showExitConfirmDialog = true
    }

    LaunchedEffect(state.requireCategorySelection) {
        if (state.requireCategorySelection) {
            showCategoryBottomSheet = true
            viewModel.onCategorySelectionShown()
        }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9)) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                val absolutePaths = uris.mapNotNull { uri ->
                    try {
                        val inputStream = context.contentResolver.openInputStream(uri) ?: return@mapNotNull null
                        val fileName = "publish_temp_${java.util.UUID.randomUUID()}.jpg"
                        val cacheFile = java.io.File(context.cacheDir, fileName)
                        cacheFile.outputStream().use { output -> inputStream.copyTo(output) }
                        cacheFile.absolutePath
                    } catch (_: Exception) {
                        null
                    }
                }
                withContext(Dispatchers.Main) {
                    if (absolutePaths.isNotEmpty()) {
                        viewModel.onImagesSelected(absolutePaths)
                    } else {
                        viewModel.setMessage("部分图片读取失败，请重试")
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadQuota()
        viewModel.loadDrafts()
        if (!postId.isNullOrBlank() && postId != "{postId}") {
            viewModel.loadPost(postId)
        }
    }

    // 新建发布且尚未填写所在区域时，若已获定位权限则静默自动获取手机位置填充
    LaunchedEffect(state.addressNodes.isNotEmpty(), postId) {
        val isNewPost = postId.isNullOrBlank() || postId == "{postId}"
        if (isNewPost && state.addressNodes.isNotEmpty() && state.locationRegion.isBlank() && LocationHelper.hasLocationPermission(context)) {
            val res = LocationHelper.getCurrentRegion(context, state.addressNodes)
            if (res is LocationRegionResult.Success) {
                viewModel.onLocationRegionAutoFilled(res.region.fullRegion)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadPublishPolicy()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val publishedPostId = state.publishedPostId
    if (state.success && publishedPostId != null) {
        PublishSuccessView(
            message = state.message ?: "操作成功",
            onViewPost = { onOpenPost(publishedPostId) },
            onBackHome = onBackHome
        )
        return
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = scheme.surfaceContainerLowest,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            // ================= 顶部操作栏：关闭、标题/配额、草稿箱、存草稿、预览、发布 =================
            Surface(
                color = scheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    if (viewModel.hasUnsavedChanges()) showExitConfirmDialog = true
                                    else onClose()
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "关闭", tint = scheme.onSurface)
                            }
                            Spacer(Modifier.width(2.dp))
                            val headerTitle = when {
                                state.isEditingDraft -> "编辑草稿"
                                state.editingPostId != null -> "编辑信息"
                                else -> "发布信息"
                            }
                            Text(headerTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)

                            state.quota?.let { q ->
                                if (q.limit < 999999) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        color = scheme.surfaceVariant,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = buildAnnotatedString {
                                                withStyle(SpanStyle(color = if (q.used >= q.limit) scheme.error else scheme.primary)) {
                                                    append("${q.used}")
                                                }
                                                append("/${q.limit}")
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = scheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { showPreviewSheet = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = "预览", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            }

                            TextButton(
                                onClick = { viewModel.saveDraft() },
                                enabled = !state.savingDraft && !state.submitting,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                if (state.savingDraft) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("存草稿", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            Button(
                                onClick = { viewModel.submit() },
                                enabled = !state.submitting && !state.savingDraft,
                                colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                                modifier = Modifier.height(32.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                            ) {
                                if (state.submitting) {
                                    CircularProgressIndicator(color = scheme.onPrimary, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                } else {
                                    val submitText = if (state.editingPostId != null && !state.isEditingDraft) "确认修改" else "确认发布"
                                    Text(submitText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // 快捷工具子条：草稿箱入口 + 智能提示
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            onClick = {
                                viewModel.loadDrafts()
                                showDraftBoxSheet = true
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = scheme.secondaryContainer.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Drafts, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "草稿箱 (${state.drafts.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSecondaryContainer
                                )
                            }
                        }

                        Text(
                            text = "已开启本地自动暂存 · 支持3D预设封面",
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ================= 主滚动表单区域 =================
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 未实名认证发布策略提示条（与清远运营台管控开关实时同步）
                if (!state.isKycVerified && state.publisherType == "INDIVIDUAL" && state.publishPolicyLoaded) {
                    if (state.requireRealNameForServicePublish) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "当前需实名认证后方可发布「商品/服务」",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onErrorContainer
                                    )
                                    Text(
                                        text = "平台已开启实名发布管控，您可先保存草稿或前往实名认证",
                                        fontSize = 11.sp,
                                        color = scheme.onErrorContainer.copy(alpha = 0.85f)
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onOpenRealName,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("去实名", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "当前允许未实名发布 · 提交后进入审批中心",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = "您可直接发布「商品/服务」，经管理员审核通过后即可公开展示",
                                        fontSize = 11.sp,
                                        color = scheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                                TextButton(
                                    onClick = onOpenRealName,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("去实名", fontSize = 12.sp, color = scheme.primary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // 本地未完成草稿恢复提示条
                if (state.hasRecoverableLocalDraft) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("发现上次未发布的草稿", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                                Text("点击即可一键还原上次填写的图文与属性", fontSize = 11.sp, color = scheme.onTertiaryContainer.copy(alpha = 0.8f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { viewModel.dismissLocalDraft() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("忽略", fontSize = 12.sp, color = scheme.onTertiaryContainer)
                                }
                                FilledTonalButton(
                                    onClick = { viewModel.restoreLocalDraft() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("恢复草稿", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // ================= Card 1: 所属分类 + 发布目标（供/需切换） =================
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCategoryBottomSheet = true },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Folder, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("所属分类", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = state.selectedCategoryPath,
                                    fontSize = 14.sp,
                                    color = if (state.selectedCategory != null) scheme.primary else scheme.onSurfaceVariant,
                                    fontWeight = if (state.selectedCategory != null) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant)
                            }
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                        // 发布目标分段胶囊
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("发布目标", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(scheme.surfaceVariant.copy(alpha = 0.55f))
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IntentSegmentButton(
                                    label = categoryMeta.supplyLabel,
                                    selected = !isDemand,
                                    onClick = { viewModel.onIntent("SUPPLY") },
                                    modifier = Modifier.weight(1f)
                                )
                                IntentSegmentButton(
                                    label = categoryMeta.demandLabel,
                                    selected = isDemand,
                                    onClick = { viewModel.onIntent("DEMAND") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // ================= Card 2: 实拍图 + 3D 预设封面图库 =================
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("展示图片 (${state.images.size}/9)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Text(
                                text = "无实拍图可直接用 3D 示意图",
                                fontSize = 11.sp,
                                color = scheme.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(state.images) { index, uri ->
                                val isPreset = isPresetCoverUrl(uri)
                                Box(
                                    modifier = Modifier
                                        .size(92.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(scheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = resolveMediaUrl(uri) ?: uri,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (index == 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(4.dp)
                                                .background(scheme.primary, RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("封面", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimary)
                                        }
                                    }
                                    if (isPreset) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(4.dp)
                                                .background(scheme.secondaryContainer.copy(alpha = 0.92f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("示意图", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = scheme.onSecondaryContainer)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(22.dp)
                                            .background(scheme.scrim.copy(alpha = 0.55f), CircleShape)
                                            .clickable { viewModel.removeImage(uri) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "删除", tint = scheme.inverseOnSurface, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }

                            if (state.images.size < 9) {
                                item {
                                    Column(
                                        modifier = Modifier
                                            .size(92.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                                            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(12.dp))
                                            .clickable {
                                                pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                            },
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "实拍相册", tint = scheme.primary, modifier = Modifier.size(26.dp))
                                        Spacer(Modifier.height(4.dp))
                                        Text("实拍/相册", fontSize = 11.sp, color = scheme.primary, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                item {
                                    Column(
                                        modifier = Modifier
                                            .size(92.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(scheme.primaryContainer.copy(alpha = 0.55f))
                                            .border(1.dp, scheme.primary.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                            .clickable { showPresetGallerySheet = true },
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(Icons.Filled.Collections, contentDescription = "3D预设图库", tint = scheme.onPrimaryContainer, modifier = Modifier.size(26.dp))
                                        Spacer(Modifier.height(4.dp))
                                        Text("3D预设图库", fontSize = 11.sp, color = scheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // 当前分类推荐 3D 预设封面快选条
                        if (state.categoryPresets.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("推荐 3D 预设封面（点击即用）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                                    Text(
                                        text = "全部26张 >",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.primary,
                                        modifier = Modifier.clickable { showPresetGallerySheet = true }
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(state.categoryPresets.take(4), key = { it.id }) { preset ->
                                        val isAdded = state.images.contains(preset.url)
                                        Surface(
                                            onClick = { viewModel.addPresetCover(preset) },
                                            shape = RoundedCornerShape(10.dp),
                                            color = scheme.surfaceVariant.copy(alpha = 0.4f),
                                            border = BorderStroke(
                                                width = if (isAdded) 1.5.dp else 1.dp,
                                                color = if (isAdded) scheme.primary else scheme.outlineVariant.copy(alpha = 0.5f)
                                            ),
                                            modifier = Modifier.width(126.dp)
                                        ) {
                                            Column {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(74.dp)
                                                        .background(scheme.surfaceVariant)
                                                ) {
                                                    AsyncImage(
                                                        model = resolveMediaUrl(preset.url),
                                                        contentDescription = preset.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                    if (isAdded) {
                                                        Icon(
                                                            Icons.Filled.CheckCircle,
                                                            contentDescription = "已选",
                                                            tint = scheme.primary,
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .padding(4.dp)
                                                                .size(18.dp)
                                                                .background(scheme.surface, CircleShape)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = preset.title,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = scheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ================= Card 3: 场景模版快填 + 标题/描述 + 智能文案（3风格） =================
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // 一键场景模版胶囊条
                        if (state.templates.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("一键套用高转化场景模版", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(state.templates, key = { it.id }) { tpl ->
                                        AssistChip(
                                            onClick = { viewModel.applyTemplate(tpl) },
                                            label = { Text(tpl.label, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Filled.AutoAwesome,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                    tint = scheme.primary
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = scheme.primaryContainer.copy(alpha = 0.45f),
                                                labelColor = scheme.onPrimaryContainer
                                            ),
                                            border = BorderStroke(0.5.dp, scheme.primary.copy(alpha = 0.25f))
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
                        }

                        // 标题 + 一键拼标题
                        val titleBringIntoView = remember { BringIntoViewRequester() }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("信息标题", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                            Surface(
                                onClick = { viewModel.assembleSmartTitle() },
                                shape = RoundedCornerShape(12.dp),
                                color = scheme.secondaryContainer
                            ) {
                                Text(
                                    text = "✨ 一键拼标题",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        BasicTextField(
                            value = state.title,
                            onValueChange = viewModel::onTitle,
                            textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface),
                            cursorBrush = SolidColor(scheme.primary),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(titleBringIntoView)
                                .onFocusChanged { f ->
                                    if (f.isFocused) {
                                        scope.launch {
                                            delay(260)
                                            titleBringIntoView.bringIntoView()
                                        }
                                    }
                                },
                            decorationBox = { innerTextField ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (state.title.isEmpty()) {
                                            Text(
                                                text = if (isDemand) categoryMeta.titleHintDemand else categoryMeta.titleHintSupply,
                                                color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        innerTextField()
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${state.title.length}/30",
                                        color = if (state.title.length >= 30) scheme.error else scheme.onSurfaceVariant,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        )

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                        // 详细描述
                        val descBringIntoView = remember { BringIntoViewRequester() }
                        BasicTextField(
                            value = state.description,
                            onValueChange = viewModel::onDescription,
                            textStyle = TextStyle(fontSize = 15.sp, color = scheme.onSurface, lineHeight = 22.sp),
                            cursorBrush = SolidColor(scheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 110.dp)
                                .bringIntoViewRequester(descBringIntoView)
                                .onFocusChanged { f ->
                                    if (f.isFocused) {
                                        scope.launch {
                                            delay(260)
                                            descBringIntoView.bringIntoView()
                                        }
                                    }
                                },
                            decorationBox = { innerTextField ->
                                if (state.description.isEmpty()) {
                                    Text(
                                        text = if (isDemand) categoryMeta.descHintDemand else categoryMeta.descHintSupply,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp
                                    )
                                }
                                innerTextField()
                            }
                        )

                        // 底部操作条：智能生成文案（3种风格）
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                onClick = { viewModel.generateAiDescription() },
                                enabled = !state.aiOptimizing,
                                shape = RoundedCornerShape(14.dp),
                                color = scheme.tertiaryContainer
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    if (state.aiOptimizing) {
                                        CircularProgressIndicator(
                                            color = scheme.onTertiaryContainer,
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("智能生成3种风格中...", fontSize = 12.sp, color = scheme.onTertiaryContainer, fontWeight = FontWeight.Bold)
                                    } else {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = scheme.onTertiaryContainer, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("智能生成文案 (3风格)", fontSize = 12.sp, color = scheme.onTertiaryContainer, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Text(
                                text = "${state.description.length} 字",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // ================= Card 4: 分类动态属性表单 =================
                DynamicAttributesSection(
                    schemas = state.categorySchemas,
                    attributesMap = state.attributesMap,
                    onAttributeChange = viewModel::onAttributeChange
                )

                // ================= Card 5: 4态价格 + 联系方式（自动预填） + 四级清远乡镇地址 =================
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // 价格模式 4 态选择
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(categoryMeta.priceFieldLabel, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                                Text("单位：${state.priceUnit}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    "EXACT" to "一口价",
                                    "RANGE" to "区间价",
                                    "NEGOTIABLE" to "面议",
                                    "FREE" to "免费",
                                ).forEach { (code, label) ->
                                    val selected = state.priceType == code
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.onPriceType(code) },
                                        label = { Text(label, fontSize = 12.sp, maxLines = 1) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            when (state.priceType) {
                                "EXACT" -> {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("¥", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        BasicTextField(
                                            value = state.price,
                                            onValueChange = viewModel::onPrice,
                                            textStyle = TextStyle(fontSize = 16.sp, color = scheme.primary, fontWeight = FontWeight.Bold),
                                            cursorBrush = SolidColor(scheme.primary),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            decorationBox = { inner ->
                                                if (state.price.isEmpty()) Text("请输入金额", color = scheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 15.sp)
                                                inner()
                                            }
                                        )
                                        Text(state.priceUnit, fontSize = 13.sp, color = scheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
                                    }
                                }
                                "RANGE" -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                        ) {
                                            BasicTextField(
                                                value = state.priceMin,
                                                onValueChange = viewModel::onPriceMin,
                                                textStyle = TextStyle(fontSize = 15.sp, color = scheme.primary, fontWeight = FontWeight.Bold),
                                                cursorBrush = SolidColor(scheme.primary),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                                decorationBox = { inner ->
                                                    if (state.priceMin.isEmpty()) Text("最低价", color = scheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 14.sp)
                                                    inner()
                                                }
                                            )
                                        }
                                        Text("~", fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                        ) {
                                            BasicTextField(
                                                value = state.priceMax,
                                                onValueChange = viewModel::onPriceMax,
                                                textStyle = TextStyle(fontSize = 15.sp, color = scheme.primary, fontWeight = FontWeight.Bold),
                                                cursorBrush = SolidColor(scheme.primary),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                                decorationBox = { inner ->
                                                    if (state.priceMax.isEmpty()) Text("最高价", color = scheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 14.sp)
                                                    inner()
                                                }
                                            )
                                        }
                                        Text(state.priceUnit, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                        // 联系电话（自动回填当前登录手机号）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("联系电话 *", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Spacer(Modifier.width(12.dp))
                            BasicTextField(
                                value = state.contactPhone,
                                onValueChange = viewModel::onContactPhone,
                                textStyle = TextStyle(fontSize = 15.sp, color = scheme.onSurface, textAlign = TextAlign.End),
                                cursorBrush = SolidColor(scheme.primary),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                        if (state.contactPhone.isEmpty()) {
                                            Text("必填（已受防爬虫脱敏保护）", color = scheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 14.sp)
                                        }
                                        inner()
                                    }
                                }
                            )
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                        // 微信号（选填，记忆上次输入）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("联系微信", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Spacer(Modifier.width(12.dp))
                            BasicTextField(
                                value = state.contactWechat,
                                onValueChange = viewModel::onContactWechat,
                                textStyle = TextStyle(fontSize = 15.sp, color = scheme.onSurface, textAlign = TextAlign.End),
                                cursorBrush = SolidColor(scheme.primary),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                        if (state.contactWechat.isEmpty()) {
                                            Text("选填，方便对方直接添加", color = scheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 14.sp)
                                        }
                                        inner()
                                    }
                                }
                            )
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                        // 清远四级纯文本乡镇位置选择
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAddressPicker = true },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("所在区域", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = state.locationRegion.ifEmpty { "自动定位或手动选择地区" },
                                    fontSize = 14.sp,
                                    color = if (state.locationRegion.isEmpty()) scheme.onSurfaceVariant.copy(alpha = 0.7f) else scheme.primary,
                                    fontWeight = if (state.locationRegion.isEmpty()) FontWeight.Normal else FontWeight.Medium
                                )
                                Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }

                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                        // 详细地址
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("详细地址", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Spacer(Modifier.width(16.dp))
                            BasicTextField(
                                value = state.locationDetail,
                                onValueChange = viewModel::onLocationDetail,
                                textStyle = TextStyle(fontSize = 14.sp, color = scheme.onSurface, textAlign = TextAlign.End),
                                cursorBrush = SolidColor(scheme.primary),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                        if (state.locationDetail.isEmpty()) {
                                            Text("小区/街道/地标（选填）", color = scheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 14.sp)
                                        }
                                        inner()
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(120.dp))
            }
        }
    }

    // ================= 各类 ModalBottomSheet 与退出保存确认框 =================
    if (showCategoryBottomSheet) {
        CategoryTreeBottomSheet(
            categoryTree = state.categoryTree,
            isLoading = state.loadingCategories,
            error = state.categoryError,
            onRetry = { viewModel.retryLoadCategories() },
            onDismiss = { showCategoryBottomSheet = false },
            onSelectLeaf = { node, path ->
                viewModel.onSelectLeafCategory(node, path)
                showCategoryBottomSheet = false
            },
            preSelectedLevel1Id = state.preSelectedLevel1Id
        )
    }

    if (showAddressPicker) {
        AddressPickerBottomSheet(
            addressNodes = state.addressNodes,
            initialRegion = state.locationRegion,
            onDismissRequest = { showAddressPicker = false },
            onAddressSelected = { viewModel.onLocationRegion(it) }
        )
    }

    if (showPresetGallerySheet) {
        PresetCoverGalleryBottomSheet(
            presets = state.presets,
            initialPrefix = resolveCategoryPrefix(state.categoryId),
            selectedUrls = state.images.toSet(),
            onSelectPreset = { preset ->
                viewModel.addPresetCover(preset)
                showPresetGallerySheet = false
            },
            onDismiss = { showPresetGallerySheet = false }
        )
    }

    if (state.showSmartVariantsSheet && state.smartVariants.isNotEmpty()) {
        SmartCopyVariantsBottomSheet(
            variants = state.smartVariants,
            onSelectVariant = { viewModel.applySmartVariant(it) },
            onDismiss = { viewModel.dismissSmartVariants() }
        )
    }

    if (showDraftBoxSheet) {
        DraftBoxBottomSheet(
            drafts = state.drafts,
            loading = state.loadingDrafts,
            onSelectDraft = { draft ->
                viewModel.loadDraftIntoEditor(draft)
                showDraftBoxSheet = false
            },
            onDeleteDraft = { draft -> viewModel.deleteDraft(draft.id) },
            onDismiss = { showDraftBoxSheet = false }
        )
    }

    if (showPreviewSheet) {
        PostCardPreviewBottomSheet(
            state = state,
            onDismiss = { showPreviewSheet = false }
        )
    }

    if (showExitConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showExitConfirmDialog = false },
            title = { Text("尚未发布，是否保存草稿？", fontWeight = FontWeight.Bold) },
            text = { Text("保存到云端草稿箱后，您随时可在草稿箱或“我的发布”中继续编辑，不消耗发帖额度。") },
            confirmButton = {
                Button(onClick = {
                    showExitConfirmDialog = false
                    viewModel.saveDraft(onSaved = onClose)
                }) {
                    Text("保存至草稿箱")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        showExitConfirmDialog = false
                        viewModel.discardAndClearLocalDraft()
                        onClose()
                    }) {
                        Text("放弃编辑", color = scheme.error)
                    }
                    TextButton(onClick = { showExitConfirmDialog = false }) {
                        Text("继续填写")
                    }
                }
            }
        )
    }
}

@Composable
private fun IntentSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) scheme.primary else Color.Transparent,
        modifier = modifier.height(38.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 3D 预设封面图库 BottomSheet（支持 10 大类目筛选 + 26 张商业级 4:3 3D 封面） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetCoverGalleryBottomSheet(
    presets: List<PresetCoverItem>,
    initialPrefix: String,
    selectedUrls: Set<String>,
    onSelectPreset: (PresetCoverItem) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var activeFilter by remember(initialPrefix) { mutableStateOf(initialPrefix) }
    val filteredPresets = remember(presets, activeFilter) {
        if (activeFilter.isBlank()) presets else presets.filter { it.categoryPrefix == activeFilter }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("3D 预设封面图库", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Text("无实拍图可直接选用，信息流将自动标注「示意图」角标", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = scheme.onSurfaceVariant)
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                items(CATEGORY_FILTER_TABS) { (prefix, label) ->
                    FilterChip(
                        selected = activeFilter == prefix,
                        onClick = { activeFilter = prefix },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredPresets, key = { it.id }) { preset ->
                    val isAdded = selectedUrls.contains(preset.url)
                    Surface(
                        onClick = { onSelectPreset(preset) },
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(
                            width = if (isAdded) 2.dp else 1.dp,
                            color = if (isAdded) scheme.primary else scheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f)
                                    .background(scheme.surfaceVariant)
                            ) {
                                AsyncImage(
                                    model = resolveMediaUrl(preset.url),
                                    contentDescription = preset.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (isAdded) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .background(scheme.primary, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("已选择", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimary)
                                    }
                                }
                            }
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(preset.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (preset.subtitle.isNotBlank()) {
                                    Text(preset.subtitle, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 3 种转化风格智能文案选择器 BottomSheet */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartCopyVariantsBottomSheet(
    variants: List<SmartCopyVariant>,
    onSelectVariant: (SmartCopyVariant) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("智能文案已生成 · 任选一种风格", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Text("已自动融合您填写的类目属性、价格与清远区域", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭")
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 480.dp)
            ) {
                items(variants) { variant ->
                    Surface(
                        onClick = { onSelectVariant(variant) },
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = scheme.primaryContainer
                                ) {
                                    Text(
                                        text = variant.style,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Text("点击采用 >", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                            }
                            if (variant.title.isNotBlank()) {
                                Text(variant.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            }
                            Text(variant.description, fontSize = 13.sp, color = scheme.onSurfaceVariant, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
    }
}

/** 云端草稿箱列表 BottomSheet */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftBoxBottomSheet(
    drafts: List<Post>,
    loading: Boolean,
    onSelectDraft: (Post) -> Unit,
    onDeleteDraft: (Post) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 260.dp, max = 560.dp)
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("我的云端草稿箱 (${drafts.size})", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Text("草稿仅自己可见，不消耗每月发帖额度", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭")
                }
            }

            when {
                loading && drafts.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                drafts.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        Text("暂无已保存的草稿", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                    }
                }
                else -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(drafts, key = { it.id }) { draft ->
                            Surface(
                                onClick = { onSelectDraft(draft) },
                                shape = RoundedCornerShape(14.dp),
                                color = scheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(scheme.surfaceVariant),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val cover = draft.images.firstOrNull()
                                        if (!cover.isNullOrBlank()) {
                                            AsyncImage(
                                                model = resolveMediaUrl(cover),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(Icons.Filled.Drafts, contentDescription = null, tint = scheme.onSurfaceVariant)
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = draft.title.ifBlank { "未命名草稿" },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = draft.description.ifBlank { "点击继续补充内容..." },
                                            fontSize = 12.sp,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onDeleteDraft(draft) }) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "删除草稿", tint = scheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 1:1 首页信息流卡片实时预览 BottomSheet */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostCardPreviewBottomSheet(
    state: PublishUiState,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val coverUrl = state.images.firstOrNull()
    val priceDisplay = when (state.priceType) {
        "FREE" -> "免费"
        "NEGOTIABLE" -> "面议"
        "RANGE" -> if (state.priceMin.isNotBlank() && state.priceMax.isNotBlank()) "¥${state.priceMin}~${state.priceMax} ${state.priceUnit}" else "区间面议"
        else -> if (state.price.isNotBlank()) "¥${state.price} ${state.priceUnit}" else "面议"
    }
    val shortTown = state.locationRegion.split("-").lastOrNull()?.ifBlank { "清远本地" } ?: "清远本地"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("首页信息流展示预览", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.width(230.dp)
            ) {
                Column(modifier = Modifier.padding(bottom = 12.dp)) {
                    if (!coverUrl.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(4f / 3f)
                                .background(scheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = resolveMediaUrl(coverUrl) ?: coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isPresetCoverUrl(coverUrl)) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .background(scheme.scrim.copy(alpha = 0.52f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("示意图", fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.inverseOnSurface)
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .background(scheme.surfaceVariant.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("暂未添加封面图", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.title.ifBlank { "您的标题将显示在这里..." },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(priceDisplay, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = scheme.primary)
                            Text(shortTown, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GoogleAvatar(url = state.currentUserAvatar ?: "", size = 18.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(state.currentUserNickname, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            Button(onClick = onDismiss, shape = RoundedCornerShape(20.dp)) {
                Text("返回继续编辑")
            }
        }
    }
}

/** 多级分类级联选择 BottomSheet (纯 Material 3 语义色彩) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryTreeBottomSheet(
    categoryTree: List<CategoryNode>,
    isLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSelectLeaf: (CategoryNode, String) -> Unit,
    preSelectedLevel1Id: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val publishableTree = remember(categoryTree) { categoryTree.filter { it.id != "all" } }
    var selectedLevel1 by remember(publishableTree, preSelectedLevel1Id) {
        mutableStateOf<CategoryNode?>(publishableTree.find { it.id == preSelectedLevel1Id } ?: publishableTree.firstOrNull())
    }
    var searchQuery by remember { mutableStateOf("") }

    val allLeavesWithPaths = remember(publishableTree) {
        val list = mutableListOf<Pair<CategoryNode, String>>()
        fun traverse(node: CategoryNode, currentPath: String) {
            if (node.isLeaf) {
                list.add(node to currentPath)
            } else {
                node.children.forEach { child -> traverse(child, if (currentPath.isEmpty()) child.name else "$currentPath > ${child.name}") }
            }
        }
        publishableTree.forEach { root ->
            if (root.isLeaf) list.add(root to root.name)
            else root.children.forEach { l2 -> traverse(l2, "${root.name} > ${l2.name}") }
        }
        list
    }

    val searchResults = remember(allLeavesWithPaths, searchQuery) {
        if (searchQuery.isBlank()) emptyList()
        else {
            val q = searchQuery.trim().lowercase()
            allLeavesWithPaths.filter { (node, path) -> node.name.lowercase().contains(q) || path.lowercase().contains(q) }
        }
    }

    LaunchedEffect(publishableTree) {
        if (publishableTree.isNotEmpty() && (selectedLevel1 == null || publishableTree.none { it.id == selectedLevel1?.id })) {
            selectedLevel1 = publishableTree.firstOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("选择发布分类", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp).background(scheme.surfaceVariant.copy(alpha = 0.6f), CircleShape)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
                    .height(44.dp)
                    .background(scheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                    Icon(Icons.Filled.Search, contentDescription = "搜索", modifier = Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        textStyle = LocalTextStyle.current.copy(fontSize = 15.sp, color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.primary),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        decorationBox = { innerTextField ->
                            if (searchQuery.isEmpty()) {
                                Text("搜索分类，例: 拼车 / 租车 / 租房", fontSize = 15.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.8f))
                            }
                            innerTextField()
                        }
                    )
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Clear, contentDescription = "清除", modifier = Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                        }
                    }
                }
            }

            when {
                isLoading && publishableTree.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                error != null && publishableTree.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(error, color = scheme.error)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = onRetry) { Text("重新加载") }
                        }
                    }
                }
                publishableTree.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无可用分类", color = scheme.onSurfaceVariant)
                    }
                }
                searchQuery.isNotBlank() -> {
                    if (searchResults.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("未找到相关分类", color = scheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 64.dp)
                        ) {
                            item { CategorySectionHeader(title = "搜索结果 (${searchResults.size})", isHot = false) }
                            items(searchResults, key = { "search_" + it.first.id }) { (leaf, path) ->
                                CategoryListRow(leafNode = leaf, path = path, isHot = false, onSelectLeaf = onSelectLeaf)
                            }
                        }
                    }
                }
                else -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier
                                .width(105.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .background(scheme.surfaceVariant.copy(alpha = 0.35f)),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(publishableTree, key = { it.id }) { node ->
                                val isSelected = selectedLevel1?.id == node.id
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) scheme.primaryContainer else Color.Transparent)
                                        .clickable { selectedLevel1 = node }
                                        .padding(vertical = 14.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = node.name,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        val l2Nodes = selectedLevel1?.children.orEmpty()
                        val directLeaves = remember(l2Nodes) { l2Nodes.filter { it.isLeaf } }
                        val subGroups = remember(l2Nodes) { l2Nodes.filter { !it.isLeaf } }

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 80.dp)
                        ) {
                            if (directLeaves.isNotEmpty()) {
                                item { CategorySectionHeader(title = "直达分类", isHot = false) }
                                val directPairs = directLeaves.map { it to "${selectedLevel1?.name ?: ""} > ${it.name}" }
                                items(directPairs, key = { "direct_" + it.first.id }) { (leaf, path) ->
                                    CategoryListRow(leafNode = leaf, path = path, isHot = false, onSelectLeaf = onSelectLeaf)
                                }
                                item { Spacer(modifier = Modifier.height(14.dp)) }
                            }

                            subGroups.forEach { group ->
                                item(key = "group_header_${group.id}") { CategorySectionHeader(title = group.name, isHot = false) }
                                val leafPairs = group.children.map { leaf -> leaf to "${selectedLevel1?.name ?: ""} > ${group.name} > ${leaf.name}" }
                                items(leafPairs, key = { "group_${group.id}_" + it.first.id }) { (leaf, path) ->
                                    CategoryListRow(leafNode = leaf, path = path, isHot = false, onSelectLeaf = onSelectLeaf)
                                }
                                item(key = "group_spacer_${group.id}") { Spacer(modifier = Modifier.height(14.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategorySectionHeader(title: String, isHot: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = if (isHot) scheme.tertiary else scheme.primary,
        modifier = Modifier.padding(bottom = 4.dp, start = 4.dp)
    )
}

@Composable
private fun CategoryListRow(
    leafNode: CategoryNode,
    path: String,
    isHot: Boolean,
    onSelectLeaf: (CategoryNode, String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = { onSelectLeaf(leafNode, path) },
        shape = RoundedCornerShape(14.dp),
        color = if (isHot) scheme.tertiaryContainer else scheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryIconView(
                iconUrl = leafNode.iconUrl,
                iconName = leafNode.icon,
                categoryName = leafNode.name,
                size = 28.dp,
                tint = if (isHot) scheme.onTertiaryContainer else scheme.primary,
                modifier = Modifier.padding(end = 12.dp)
            )

            val parenIdx = leafNode.name.indexOfAny(charArrayOf('(', '（'))
            val mainText = if (parenIdx > 0) leafNode.name.substring(0, parenIdx).trim() else leafNode.name
            val subText = if (parenIdx > 0) leafNode.name.substring(parenIdx).trim() else null

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mainText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isHot) scheme.onTertiaryContainer else scheme.onSurface
                )
                if (subText != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subText,
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun PublishSuccessView(
    message: String,
    onViewPost: () -> Unit,
    onBackHome: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.surfaceContainerLowest)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = scheme.primaryContainer,
            modifier = Modifier.size(80.dp)
        ) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.padding(16.dp).fillMaxSize()
            )
        }

        Spacer(Modifier.height(24.dp))

        Text(
            text = message,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "您可以随时在“我的发布”中编辑、擦亮或下架该信息",
            fontSize = 14.sp,
            color = scheme.onSurfaceVariant
        )

        Spacer(Modifier.height(48.dp))

        Button(
            onClick = onViewPost,
            colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(24.dp)
        ) {
            Text("查看已发布内容", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(16.dp))

        OutlinedButton(
            onClick = onBackHome,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(24.dp)
        ) {
            Text("返回首页", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        }
    }
}

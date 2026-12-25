package com.qingyuan.lslife.admin.feature.manage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.model.*
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.security.BiometricLockManager
import com.qingyuan.lslife.admin.ui.components.CompactSelectPill
import com.qingyuan.lslife.admin.ui.components.EmptyStateCard
import com.qingyuan.lslife.admin.ui.components.FeedbackBanner
import com.qingyuan.lslife.admin.ui.components.SecureImagePreviewDialog
import com.qingyuan.lslife.admin.ui.components.StatusPill
import com.qingyuan.lslife.admin.ui.components.extractFriendlyError
import com.qingyuan.lslife.admin.ui.components.formatIsoCompact
import com.qingyuan.lslife.admin.ui.components.resolveAdminMediaUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class PublishedPostsUiState(
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val metaLoaded: Boolean = false,
    val categories: List<AdminCategoryItem> = emptyList(),
    val districts: List<AdminDistrictMeta> = emptyList(),
    val items: List<PublishedPostItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val stats: PublishedPostStatsDto = PublishedPostStatsDto(),
    val statusFilter: String = "PUBLISHED",
    val parentCategory: String = "ALL",
    val category: String = "ALL",
    val listingType: String = "ALL",
    val publisherType: String = "ALL",
    val district: String = "ALL",
    val town: String = "ALL",
    val tag: String = "ALL",
    val sortBy: String = "latest",
    val query: String = "",
    val minPriceText: String = "",
    val maxPriceText: String = "",
    val batchMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
) {
    /** 有线上内容的大类优先排在前面，方便运营人员一眼定位 */
    val sortedParentCategories: List<AdminCategoryItem>
        get() = categories
            .filter { it.parentId == null }
            .sortedWith(
                compareByDescending<AdminCategoryItem> { (stats.byParentCategory[it.id] ?: 0) > 0 }
                    .thenByDescending { stats.byParentCategory[it.id] ?: 0 }
                    .thenBy { it.sortOrder }
            )

    fun childCategoriesOf(parentId: String): List<AdminCategoryItem> =
        categories
            .filter { it.parentId == parentId }
            .sortedWith(
                compareByDescending<AdminCategoryItem> { (stats.byCategory[it.id] ?: 0) > 0 }
                    .thenBy { it.sortOrder }
            )

    val activeAdvancedFilterCount: Int
        get() {
            var cnt = 0
            if (listingType != "ALL") cnt++
            if (publisherType != "ALL") cnt++
            if (district != "ALL") cnt++
            if (town != "ALL") cnt++
            if (tag != "ALL") cnt++
            if (sortBy != "latest") cnt++
            if (minPriceText.isNotBlank()) cnt++
            if (maxPriceText.isNotBlank()) cnt++
            return cnt
        }
}

@HiltViewModel
class PublishedPostsViewModel @Inject constructor(
    private val api: AdminApiService,
    private val liveRepo: AdminLiveRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        liveRepo.snapshot.value.let { snap ->
            val meta = snap.publishedPostsMeta
            val first = snap.publishedPostsFirstPage
            PublishedPostsUiState(
                metaLoaded = meta != null,
                categories = meta?.categories.orEmpty(),
                districts = meta?.districts.orEmpty(),
                items = first?.items.orEmpty(),
                total = first?.total ?: 0,
                page = first?.page ?: 1,
                hasMore = first?.hasMore ?: false,
                stats = first?.stats ?: PublishedPostStatsDto(),
            )
        }
    )
    val state: StateFlow<PublishedPostsUiState> = _state.asStateFlow()

    fun initLoad() {
        viewModelScope.launch {
            if (!_state.value.metaLoaded) {
                runCatching { api.getPublishedPostsMeta().data }
                    .onSuccess { meta ->
                        if (meta != null) {
                            liveRepo.updatePublishedPostsCache(meta = meta)
                            _state.value = _state.value.copy(
                                metaLoaded = true,
                                categories = meta.categories,
                                districts = meta.districts,
                            )
                        }
                    }
            }
            // 已有缓存时静默保鲜，0ms 渲染零进度条闪烁
            loadPosts(resetPage = true, silent = _state.value.items.isNotEmpty())
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, isError = false)
    }

    fun updateQuery(q: String) {
        _state.value = _state.value.copy(query = q)
    }

    fun selectStatus(status: String) {
        _state.value = _state.value.copy(statusFilter = status, selectedIds = emptySet())
        loadPosts(resetPage = true)
    }

    fun selectParentCategory(parentId: String) {
        _state.value = _state.value.copy(
            parentCategory = parentId,
            category = "ALL",
            selectedIds = emptySet(),
        )
        loadPosts(resetPage = true)
    }

    fun selectChildCategory(catId: String) {
        _state.value = _state.value.copy(category = catId, selectedIds = emptySet())
        loadPosts(resetPage = true)
    }

    fun applyAdvancedFilters(
        listingType: String,
        publisherType: String,
        district: String,
        town: String,
        tag: String,
        sortBy: String,
        minPriceText: String,
        maxPriceText: String,
    ) {
        _state.value = _state.value.copy(
            listingType = listingType,
            publisherType = publisherType,
            district = district,
            town = town,
            tag = tag,
            sortBy = sortBy,
            minPriceText = minPriceText,
            maxPriceText = maxPriceText,
            selectedIds = emptySet(),
        )
        loadPosts(resetPage = true)
    }

    fun resetFilters() {
        _state.value = _state.value.copy(
            statusFilter = "PUBLISHED",
            parentCategory = "ALL",
            category = "ALL",
            listingType = "ALL",
            publisherType = "ALL",
            district = "ALL",
            town = "ALL",
            tag = "ALL",
            sortBy = "latest",
            query = "",
            minPriceText = "",
            maxPriceText = "",
            selectedIds = emptySet(),
        )
        loadPosts(resetPage = true)
    }

    fun toggleBatchMode() {
        val next = !_state.value.batchMode
        _state.value = _state.value.copy(batchMode = next, selectedIds = if (next) _state.value.selectedIds else emptySet())
    }

    fun toggleSelect(postId: String) {
        val cur = _state.value.selectedIds
        val next = if (cur.contains(postId)) cur - postId else cur + postId
        _state.value = _state.value.copy(selectedIds = next)
    }

    fun toggleSelectAllCurrent() {
        val allIds = _state.value.items.map { it.id }.toSet()
        val next = if (_state.value.selectedIds.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
        _state.value = _state.value.copy(selectedIds = next)
    }

    fun loadPosts(resetPage: Boolean = true, silent: Boolean = false) {
        val s = _state.value
        val nextPage = if (resetPage) 1 else s.page + 1
        val isDefaultQuery = s.statusFilter == "PUBLISHED" &&
            s.parentCategory == "ALL" &&
            s.category == "ALL" &&
            s.listingType == "ALL" &&
            s.publisherType == "ALL" &&
            s.district == "ALL" &&
            s.town == "ALL" &&
            s.tag == "ALL" &&
            s.sortBy == "latest" &&
            s.query.isBlank() &&
            s.minPriceText.isBlank() &&
            s.maxPriceText.isBlank()
        viewModelScope.launch {
            _state.value = _state.value.copy(
                loading = resetPage && !silent,
                loadingMore = !resetPage,
            )
            runCatching {
                api.getPublishedPosts(
                    status = s.statusFilter,
                    parentCategory = s.parentCategory.takeIf { it != "ALL" },
                    category = s.category.takeIf { it != "ALL" },
                    listingType = s.listingType.takeIf { it != "ALL" },
                    publisherType = s.publisherType.takeIf { it != "ALL" },
                    district = s.district.takeIf { it != "ALL" },
                    town = s.town.takeIf { it != "ALL" },
                    tag = s.tag.takeIf { it != "ALL" },
                    q = s.query.trim().takeIf { it.isNotEmpty() },
                    minPrice = s.minPriceText.trim().toDoubleOrNull(),
                    maxPrice = s.maxPriceText.trim().toDoubleOrNull(),
                    sortBy = s.sortBy,
                    page = nextPage,
                    pageSize = 20,
                ).data ?: PublishedPostsPageDto()
            }.onSuccess { pageDto ->
                if (resetPage && isDefaultQuery) {
                    liveRepo.updatePublishedPostsCache(firstPage = pageDto)
                }
                val merged = if (resetPage) pageDto.items else (_state.value.items + pageDto.items).distinctBy { it.id }
                _state.value = _state.value.copy(
                    loading = false,
                    loadingMore = false,
                    items = merged,
                    total = pageDto.total,
                    page = pageDto.page,
                    hasMore = pageDto.hasMore,
                    stats = pageDto.stats,
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    loading = false,
                    loadingMore = false,
                    message = if (silent) _state.value.message else extractFriendlyError(err),
                    isError = !silent,
                )
            }
        }
    }

    fun updatePost(postId: String, req: UpdatePublishedPostRequest, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _state.value = _state.value.copy(saving = true)
            runCatching { api.updatePublishedPost(postId, req) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(
                        saving = false,
                        message = res.message.ifBlank { "商品/服务信息修改已保存" },
                        isError = false,
                    )
                    onSuccess()
                    loadPosts(resetPage = true)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(
                        saving = false,
                        message = extractFriendlyError(err),
                        isError = true,
                    )
                }
        }
    }

    fun deletePost(postId: String, reason: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(saving = true)
            runCatching { api.deletePublishedPost(postId, reason.trim().takeIf { it.isNotEmpty() }) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(
                        saving = false,
                        selectedIds = _state.value.selectedIds - postId,
                        message = res.message.ifBlank { "已永久删除该商品/服务信息" },
                        isError = false,
                    )
                    loadPosts(resetPage = true)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(
                        saving = false,
                        message = extractFriendlyError(err),
                        isError = true,
                    )
                }
        }
    }

    fun runBatch(action: String, reason: String? = null, category: String? = null, listingType: String? = null) {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(saving = true)
            runCatching {
                api.batchPublishedPosts(
                    BatchPublishedPostsRequest(
                        ids = ids,
                        action = action,
                        reason = reason?.trim()?.takeIf { it.isNotEmpty() },
                        category = category,
                        listingType = listingType,
                    )
                )
            }.onSuccess { res ->
                _state.value = _state.value.copy(
                    saving = false,
                    selectedIds = emptySet(),
                    batchMode = false,
                    message = res.message.ifBlank { "批量处理已完成（共 ${res.data?.affectedCount ?: ids.size} 条）" },
                    isError = false,
                )
                loadPosts(resetPage = true)
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    saving = false,
                    message = extractFriendlyError(err),
                    isError = true,
                )
            }
        }
    }
}

private fun formatPostPriceLabel(post: PublishedPostItem): String {
    val unit = post.priceUnit?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
    return when (post.priceType.uppercase()) {
        "FREE" -> "免费"
        "NEGOTIABLE" -> "面议"
        "RANGE" -> {
            val min = post.priceMin?.let { trimZeroPrice(it) } ?: "-"
            val max = post.priceMax?.let { trimZeroPrice(it) } ?: "-"
            "¥$min~$max$unit"
        }
        else -> {
            if (post.price != null) "¥${trimZeroPrice(post.price)}$unit" else "面议"
        }
    }
}

private fun trimZeroPrice(v: Double): String {
    val longVal = v.toLong()
    return if (v == longVal.toDouble()) longVal.toString() else String.format(Locale.US, "%.2f", v)
}

private fun postStatusLabel(status: String): String = when (status.uppercase()) {
    "PUBLISHED" -> "已发布"
    "TAKEN_DOWN" -> "已下架"
    "PAUSED" -> "已暂停"
    "EXPIRED" -> "已过期"
    else -> status
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublishedPostsManageBody(
    viewModel: PublishedPostsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val keyboard = LocalSoftwareKeyboardController.current

    var showFilterSheet by remember { mutableStateOf(false) }
    var editingPost by remember { mutableStateOf<PublishedPostItem?>(null) }
    var previewImage by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmAction by remember { mutableStateOf<PostConfirmAction?>(null) }
    var showBatchCategoryDialog by remember { mutableStateOf(false) }
    var showBatchTypeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.initLoad()
    }

    previewImage?.let { (url, title) ->
        SecureImagePreviewDialog(
            imageUrl = resolveAdminMediaUrl(url),
            title = title,
            isSensitivePii = false,
            onDismiss = { previewImage = null }
        )
    }

    if (showFilterSheet) {
        AdvancedFilterBottomSheet(
            state = state,
            onDismiss = { showFilterSheet = false },
            onReset = {
                showFilterSheet = false
                viewModel.resetFilters()
            },
            onApply = { lt, pt, dist, twn, tg, sort, minP, maxP ->
                showFilterSheet = false
                viewModel.applyAdvancedFilters(lt, pt, dist, twn, tg, sort, minP, maxP)
            }
        )
    }

    editingPost?.let { target ->
        EditPublishedPostDialog(
            post = target,
            categories = state.categories,
            districts = state.districts,
            saving = state.saving,
            onPreviewImage = { url -> previewImage = url to target.title },
            onDismiss = { editingPost = null },
            onSave = { req ->
                viewModel.updatePost(target.id, req) {
                    editingPost = null
                }
            }
        )
    }

    confirmAction?.let { act ->
        PostReasonConfirmDialog(
            action = act,
            onDismiss = { confirmAction = null },
            onConfirm = { reason ->
                confirmAction = null
                val exec = {
                    when (act) {
                        is PostConfirmAction.TakeDownSingle -> viewModel.updatePost(
                            act.post.id,
                            UpdatePublishedPostRequest(status = "TAKEN_DOWN", reviewNote = reason, notifyUser = true, reason = reason)
                        )
                        is PostConfirmAction.DeleteSingle -> viewModel.deletePost(act.post.id, reason)
                        is PostConfirmAction.BatchTakeDown -> viewModel.runBatch("TAKE_DOWN", reason = reason)
                        is PostConfirmAction.BatchDelete -> viewModel.runBatch("DELETE", reason = reason)
                    }
                }
                if (act.requireBiometric && activity != null) {
                    BiometricLockManager.authenticate(
                        activity = activity,
                        title = act.title,
                        subtitle = "永久删减操作不可恢复，请验证管理员指纹或锁屏密码",
                        onSuccess = exec,
                        onError = {}
                    )
                } else {
                    exec()
                }
            }
        )
    }

    if (showBatchCategoryDialog) {
        BatchCategoryPickerDialog(
            categories = state.categories,
            selectedCount = state.selectedIds.size,
            onDismiss = { showBatchCategoryDialog = false },
            onConfirm = { catId, reason ->
                showBatchCategoryDialog = false
                viewModel.runBatch("SET_CATEGORY", reason = reason, category = catId)
            }
        )
    }

    if (showBatchTypeDialog) {
        BatchListingTypeDialog(
            selectedCount = state.selectedIds.size,
            onDismiss = { showBatchTypeDialog = false },
            onConfirm = { type ->
                showBatchTypeDialog = false
                viewModel.runBatch("SET_LISTING_TYPE", reason = "批量调整信息类型为 $type", listingType = type)
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FeedbackBanner(
            message = state.message,
            isError = state.isError,
            onDismiss = { viewModel.clearMessage() }
        )

        // ========== 紧凑吸顶一体化控制区（搜索 + 筛选抽屉 + 状态 + 一/二级分类，仅占约 110dp） ==========
        Surface(color = scheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // Row 1: 34dp 单行胶囊搜索框 + 筛选抽屉 + 批量切换 + 刷新
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = scheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(0.6.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (state.query.isEmpty()) {
                                    Text(
                                        text = "搜标题、发布人、手机号...",
                                        fontSize = 12.sp,
                                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = state.query,
                                    onValueChange = { viewModel.updateQuery(it) },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 12.5.sp,
                                        color = scheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(scheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = {
                                        keyboard?.hide()
                                        viewModel.loadPosts(resetPage = true)
                                    }),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (state.query.isNotEmpty()) {
                                Icon(
                                    Icons.Filled.Clear,
                                    contentDescription = "清空",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable {
                                            viewModel.updateQuery("")
                                            viewModel.loadPosts(resetPage = true)
                                        }
                                )
                            }
                        }
                    }

                    // 筛选按钮（打开底部抽屉）
                    val filterActive = state.activeAdvancedFilterCount > 0
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (filterActive) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showFilterSheet = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                Icons.Filled.FilterList,
                                contentDescription = "筛选",
                                tint = if (filterActive) scheme.onPrimary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (filterActive) "筛选(${state.activeAdvancedFilterCount})" else "筛选",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (filterActive) scheme.onPrimary else scheme.onSurfaceVariant
                            )
                        }
                    }

                    // 批量模式图标钮
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (state.batchMode) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.toggleBatchMode() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Checklist,
                                contentDescription = "批量管理",
                                tint = if (state.batchMode) scheme.onPrimary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // 刷新图标钮
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = scheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.loadPosts(resetPage = true) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "刷新",
                                tint = scheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                // Row 2: 紧凑状态切换条 + 内联概览数字
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val statuses = listOf(
                            "PUBLISHED" to "已发布(${state.stats.totalPublished})",
                            "TAKEN_DOWN" to "已下架",
                            "PAUSED" to "已暂停",
                            "EXPIRED" to "已过期",
                            "ALL_APPROVED" to "全部",
                        )
                        items(statuses) { (code, label) ->
                            CompactSelectPill(
                                label = label,
                                selected = state.statusFilter == code,
                                onClick = { viewModel.selectStatus(code) }
                            )
                        }
                    }
                }

                // Row 3: 紧凑一级业务大类横滑条（有数据的分类优先排前面）
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        CompactSelectPill(
                            label = "全部分类(${state.stats.totalPublished})",
                            selected = state.parentCategory == "ALL",
                            onClick = { viewModel.selectParentCategory("ALL") },
                            selectedContainerColor = scheme.primaryContainer,
                            selectedContentColor = scheme.primary
                        )
                    }
                    items(state.sortedParentCategories, key = { it.id }) { cat ->
                        val cnt = state.stats.byParentCategory[cat.id] ?: 0
                        CompactSelectPill(
                            label = if (cnt > 0) "${cat.name}($cnt)" else cat.name,
                            selected = state.parentCategory == cat.id,
                            onClick = { viewModel.selectParentCategory(cat.id) },
                            selectedContainerColor = scheme.primaryContainer,
                            selectedContentColor = scheme.primary
                        )
                    }
                }

                // Row 3b: 二级子类联动条（选中一级大类时才出现）
                if (state.parentCategory != "ALL") {
                    val children = state.childCategoriesOf(state.parentCategory)
                    if (children.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                CompactSelectPill(
                                    label = "全部子类",
                                    selected = state.category == "ALL",
                                    onClick = { viewModel.selectChildCategory("ALL") },
                                    selectedContainerColor = scheme.secondaryContainer,
                                    selectedContentColor = scheme.onSecondaryContainer
                                )
                            }
                            items(children, key = { it.id }) { child ->
                                val cnt = state.stats.byCategory[child.id] ?: 0
                                CompactSelectPill(
                                    label = if (cnt > 0) "${child.name}($cnt)" else child.name,
                                    selected = state.category == child.id,
                                    onClick = { viewModel.selectChildCategory(child.id) },
                                    selectedContainerColor = scheme.secondaryContainer,
                                    selectedContentColor = scheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.75f))
        }

        if (state.loading || state.saving) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
        }

        // 轻量结果摘要条（极窄 28dp：商品/服务分布 + 匹配数 + 筛选重置）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "共 ${state.total} 条 · 商品 ${state.stats.goodsCount} · 服务 ${state.stats.serviceCount}" +
                    if (state.stats.topCount > 0) " · 置顶 ${state.stats.topCount}" else "",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant
            )
            if (state.activeAdvancedFilterCount > 0 || state.parentCategory != "ALL" || state.query.isNotBlank() || state.statusFilter != "PUBLISHED") {
                Text(
                    text = "重置筛选",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier.clickable { viewModel.resetFilters() }
                )
            }
        }

        // ========== 主列表区域（占据 80% 屏幕视野，一屏可览 4-5 条） ==========
        LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (!state.loading && state.items.isEmpty()) {
                item {
                    EmptyStateCard(
                        title = "当前条件下暂无已发布商品/服务",
                        subtitle = "可切换状态、放宽分类或点击右上角「重置筛选」"
                    )
                }
            } else {
                items(state.items, key = { it.id }) { post ->
                    CompactPublishedPostCard(
                        post = post,
                        batchMode = state.batchMode,
                        selected = state.selectedIds.contains(post.id),
                        onToggleSelect = { viewModel.toggleSelect(post.id) },
                        onPreviewImage = { url -> previewImage = url to post.title },
                        onEdit = { editingPost = post },
                        onToggleTop = {
                            viewModel.updatePost(
                                post.id,
                                UpdatePublishedPostRequest(
                                    isTop = !post.isTop,
                                    topScope = if (!post.isTop) (post.topScope ?: "CITY") else null,
                                    reason = if (!post.isTop) "管理员快捷开启置顶" else "管理员快捷取消置顶"
                                )
                            )
                        },
                        onTakeDown = { confirmAction = PostConfirmAction.TakeDownSingle(post) },
                        onRestore = {
                            viewModel.updatePost(
                                post.id,
                                UpdatePublishedPostRequest(status = "PUBLISHED", reviewNote = "", notifyUser = true, reason = "管理员恢复信息上线展示")
                            )
                        },
                        onDelete = { confirmAction = PostConfirmAction.DeleteSingle(post) },
                    )
                }

                // 轻量分页底栏
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.hasMore) {
                            FilledTonalButton(
                                onClick = { viewModel.loadPosts(resetPage = false) },
                                enabled = !state.loadingMore,
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    if (state.loadingMore) "正在加载..." else "加载更多（已显示 ${state.items.size}/${state.total}）",
                                    fontSize = 11.5.sp
                                )
                            }
                        } else {
                            Text(
                                "— 已显示全部 ${state.total} 条 —",
                                fontSize = 11.sp,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
            }
        }

        // ========== 底部吸底批量操作栏（仅开启批量模式时展示） ==========
        if (state.batchMode) {
            Surface(
                color = scheme.surface,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    HorizontalDivider(thickness = 0.8.dp, color = scheme.outlineVariant)
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.clickable { viewModel.toggleSelectAllCurrent() }
                            ) {
                                Checkbox(
                                    checked = state.selectedIds.size == state.items.size && state.items.isNotEmpty(),
                                    onCheckedChange = { viewModel.toggleSelectAllCurrent() },
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    "全选（已选 ${state.selectedIds.size}/${state.items.size}）",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                "退出批量",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary,
                                modifier = Modifier.clickable { viewModel.toggleBatchMode() }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val hasSel = state.selectedIds.isNotEmpty() && !state.saving
                            CompactActionChip("改分类", scheme.primaryContainer, scheme.primary, hasSel, Modifier.weight(1f)) {
                                showBatchCategoryDialog = true
                            }
                            CompactActionChip("改类型", scheme.surfaceVariant, scheme.onSurface, hasSel, Modifier.weight(1f)) {
                                showBatchTypeDialog = true
                            }
                            if (state.statusFilter == "TAKEN_DOWN" || state.statusFilter == "PAUSED") {
                                CompactActionChip("恢复", scheme.secondaryContainer, scheme.onSecondaryContainer, hasSel, Modifier.weight(1f)) {
                                    viewModel.runBatch("RESTORE", reason = "管理员批量恢复上线")
                                }
                            } else {
                                CompactActionChip("下架", scheme.tertiaryContainer, scheme.onTertiaryContainer, hasSel, Modifier.weight(1f)) {
                                    confirmAction = PostConfirmAction.BatchTakeDown(state.selectedIds.size)
                                }
                            }
                            CompactActionChip("删除", scheme.error, scheme.onError, hasSel, Modifier.weight(1f)) {
                                confirmAction = PostConfirmAction.BatchDelete(state.selectedIds.size)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactActionChip(
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (enabled) containerColor else containerColor.copy(alpha = 0.4f),
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) contentColor else contentColor.copy(alpha = 0.5f),
                maxLines = 1
            )
        }
    }
}

/** 高密度横排图文商品/服务管理卡片（左 66dp 缩略图 + 右结构化元信息 + 30dp 精练操作底栏，支持点按展开全文） */
@Composable
private fun CompactPublishedPostCard(
    post: PublishedPostItem,
    batchMode: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onPreviewImage: (String) -> Unit,
    onEdit: () -> Unit,
    onToggleTop: () -> Unit,
    onTakeDown: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var expanded by remember(post.id) { mutableStateOf(false) }

    val firstImageUrl = remember(post.images) {
        post.images.firstOrNull()?.let { resolveAdminMediaUrl(it) }.orEmpty()
    }
    val catLabel = if (post.parentCategoryName.isNotBlank() && post.parentCategoryName != post.categoryName) {
        "${post.parentCategoryName}·${post.categoryName}"
    } else {
        post.categoryName.ifBlank { post.category }
    }
    val locText = listOfNotNull(
        post.district?.takeIf { it.isNotBlank() },
        post.town?.takeIf { it.isNotBlank() }
    ).joinToString("·").ifBlank { "清远市" }

    // 避免手机号重复展示（如发布人手机号与联系电话相同时只显示一次）
    val publisherLine = buildString {
        append(post.user?.nickname?.ifBlank { "用户" } ?: "-")
        val uPhone = post.user?.phone?.takeIf { it.isNotBlank() }
        val cPhone = post.contactPhone?.takeIf { it.isNotBlank() }
        if (uPhone != null) append(" · $uPhone")
        if (cPhone != null && cPhone != uPhone) append(" / $cPhone")
        append(" · $locText")
    }

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (batchMode && selected) scheme.primaryContainer.copy(alpha = 0.22f) else scheme.surface,
        border = BorderStroke(
            width = if (batchMode && selected) 1.3.dp else 0.8.dp,
            color = if (batchMode && selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.85f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 上半主体区：左缩略图 + 右 4 行紧凑结构化信息（点按可展开/收起正文详情）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (batchMode) onToggleSelect() else expanded = !expanded
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.Top
            ) {
                if (batchMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier
                            .padding(top = 20.dp)
                            .size(20.dp)
                    )
                }

                // 66dp 缩略图（彻底修复相对路径图片空白问题）
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(scheme.surfaceVariant)
                        .clickable {
                            if (firstImageUrl.isNotEmpty()) onPreviewImage(firstImageUrl)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (firstImageUrl.isNotEmpty()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(firstImageUrl)
                                .diskCachePolicy(CachePolicy.DISABLED)
                                .build(),
                            contentDescription = post.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (post.images.size > 1) {
                            Surface(
                                shape = RoundedCornerShape(topStart = 6.dp),
                                color = scheme.scrim.copy(alpha = 0.65f),
                                modifier = Modifier.align(Alignment.BottomEnd)
                            ) {
                                Text(
                                    text = "${post.images.size}图",
                                    fontSize = 9.sp,
                                    color = scheme.inverseOnSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    } else {
                        Icon(
                            Icons.Filled.Storefront,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // 右侧信息块
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    // Line 1: 标题 + 状态微标
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = post.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            text = postStatusLabel(post.status),
                            containerColor = when (post.status) {
                                "PUBLISHED" -> scheme.secondaryContainer
                                "TAKEN_DOWN" -> scheme.errorContainer
                                else -> scheme.surfaceVariant
                            },
                            contentColor = when (post.status) {
                                "PUBLISHED" -> scheme.onSecondaryContainer
                                "TAKEN_DOWN" -> scheme.onErrorContainer
                                else -> scheme.onSurfaceVariant
                            }
                        )
                    }

                    // Line 2: 醒目价格 + 精简类型/分类/运营标牌
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatPostPriceLabel(post),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            color = scheme.primary,
                            maxLines = 1
                        )
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (post.listingType == "SERVICE") scheme.tertiaryContainer else scheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = if (post.listingType == "SERVICE") "服务" else "商品",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (post.listingType == "SERVICE") scheme.onTertiaryContainer else scheme.primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = catLabel,
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (post.isTop) {
                            MicroTag("置顶", scheme.tertiaryContainer, scheme.onTertiaryContainer)
                        }
                        if (post.isFeatured) {
                            MicroTag("精选", scheme.secondaryContainer, scheme.onSecondaryContainer)
                        }
                        if (post.isShadowBanned) {
                            MicroTag("限流", scheme.errorContainer, scheme.onErrorContainer)
                        }
                    }

                    // Line 3: 发布人 · 手机 · 区域（严格单行）
                    Text(
                        text = publisherLine,
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Line 4: 浏览 · 留资 · 紧凑时间 + 展开提示
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "浏览 ${post.viewCount} · 留资 ${post.contactRevealCount} · ${formatIsoCompact(post.createdAt)}",
                            fontSize = 10.5.sp,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!batchMode) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (expanded) "收起" else "详情",
                                    fontSize = 10.5.sp,
                                    color = scheme.primary
                                )
                                Icon(
                                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 点按展开的正文、更多配图与备注区（默认收起，保持主列表超高密度）
            AnimatedVisibility(visible = expanded && !batchMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(scheme.surfaceVariant.copy(alpha = 0.3f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (post.description.isNotBlank()) {
                        Text(
                            text = post.description,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = scheme.onSurface
                        )
                    }
                    if (!post.streetAddress.isNullOrBlank() || !post.contactWechat.isNullOrBlank()) {
                        Text(
                            text = listOfNotNull(
                                post.streetAddress?.takeIf { it.isNotBlank() }?.let { "地址：$it" },
                                post.contactWechat?.takeIf { it.isNotBlank() }?.let { "微信：$it" },
                            ).joinToString(" · "),
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    if (!post.reviewNote.isNullOrBlank()) {
                        Text(
                            text = "运营备注：${post.reviewNote}",
                            fontSize = 11.sp,
                            color = scheme.error
                        )
                    }
                    if (post.images.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(post.images) { raw ->
                                val full = resolveAdminMediaUrl(raw)
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(full)
                                        .diskCachePolicy(CachePolicy.DISABLED)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(scheme.surfaceVariant)
                                        .clickable { onPreviewImage(full) }
                                )
                            }
                        }
                    }
                }
            }

            // 精致轻量底栏操作条（仅 34dp 高，替代臃肿 48dp 大按钮）
            if (!batchMode) {
                HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.65f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左侧快捷置顶切换
                    if (post.status == "PUBLISHED") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onToggleTop)
                                .padding(horizontal = 5.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                Icons.Filled.PushPin,
                                contentDescription = null,
                                tint = if (post.isTop) scheme.tertiary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (post.isTop) "取消置顶" else "置顶",
                                fontSize = 11.sp,
                                fontWeight = if (post.isTop) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (post.isTop) scheme.tertiary else scheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = "ID ${post.id.takeLast(8)}",
                            fontSize = 10.5.sp,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }

                    // 右侧 3 项精练动作胶囊（修改 · 下架/恢复 · 删除）
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CardMiniActionButton(
                            label = "修改",
                            icon = Icons.Filled.Edit,
                            containerColor = scheme.primaryContainer.copy(alpha = 0.75f),
                            contentColor = scheme.primary,
                            onClick = onEdit
                        )
                        if (post.status == "PUBLISHED") {
                            CardMiniActionButton(
                                label = "下架",
                                icon = Icons.Filled.VisibilityOff,
                                containerColor = scheme.surfaceVariant.copy(alpha = 0.75f),
                                contentColor = scheme.onSurfaceVariant,
                                onClick = onTakeDown
                            )
                        } else {
                            CardMiniActionButton(
                                label = "恢复",
                                icon = Icons.Filled.Restore,
                                containerColor = scheme.secondaryContainer.copy(alpha = 0.75f),
                                contentColor = scheme.onSecondaryContainer,
                                onClick = onRestore
                            )
                        }
                        CardMiniActionButton(
                            label = "删除",
                            icon = Icons.Filled.DeleteOutline,
                            containerColor = scheme.errorContainer.copy(alpha = 0.65f),
                            contentColor = scheme.error,
                            onClick = onDelete
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MicroTag(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(shape = RoundedCornerShape(4.dp), color = containerColor) {
        Text(
            text = text,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun CardMiniActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = containerColor,
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(12.5.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = contentColor)
        }
    }
}

/** 底部抽屉式多维筛选与排序面板（解放主屏空间，交互顺滑直观） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdvancedFilterBottomSheet(
    state: PublishedPostsUiState,
    onDismiss: () -> Unit,
    onReset: () -> Unit,
    onApply: (
        listingType: String,
        publisherType: String,
        district: String,
        town: String,
        tag: String,
        sortBy: String,
        minPriceText: String,
        maxPriceText: String,
    ) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var listingType by remember(state) { mutableStateOf(state.listingType) }
    var publisherType by remember(state) { mutableStateOf(state.publisherType) }
    var district by remember(state) { mutableStateOf(state.district) }
    var town by remember(state) { mutableStateOf(state.town) }
    var tag by remember(state) { mutableStateOf(state.tag) }
    var sortBy by remember(state) { mutableStateOf(state.sortBy) }
    var minPrice by remember(state) { mutableStateOf(state.minPriceText) }
    var maxPrice by remember(state) { mutableStateOf(state.maxPriceText) }

    val towns = remember(state.districts, district) {
        state.districts.firstOrNull { it.name == district }?.towns ?: emptyList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("多维筛选与排序", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                TextButton(onClick = onReset) { Text("重置全部", fontSize = 12.sp) }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                FilterGroupTitle("排序方式")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            "latest" to "最新发布",
                            "refreshed" to "最近擦亮",
                            "views" to "浏览最高",
                            "price_asc" to "价格升序",
                            "price_desc" to "价格降序",
                        )
                    ) { (k, lb) ->
                        CompactSelectPill(lb, sortBy == k, { sortBy = k })
                    }
                }

                FilterGroupTitle("信息类型与发布身份")
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL" to "全部类型", "GOODS" to "商品", "SERVICE" to "服务").forEach { (k, lb) ->
                        CompactSelectPill(lb, listingType == k, { listingType = k })
                    }
                    listOf("INDIVIDUAL" to "个人发布", "MERCHANT" to "蓝V商家").forEach { (k, lb) ->
                        CompactSelectPill(
                            label = lb,
                            selected = publisherType == k,
                            onClick = { publisherType = if (publisherType == k) "ALL" else k },
                            selectedContainerColor = scheme.secondaryContainer,
                            selectedContentColor = scheme.onSecondaryContainer
                        )
                    }
                }

                FilterGroupTitle("运营标牌与风控状态")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            "ALL" to "全部",
                            "TOP" to "置顶中",
                            "FEATURED" to "精选推荐",
                            "URGENT" to "加急",
                            "SHADOW_BANNED" to "隐身限流",
                        )
                    ) { (k, lb) ->
                        CompactSelectPill(lb, tag == k, { tag = k })
                    }
                }

                FilterGroupTitle("清远所属区县")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        CompactSelectPill("全市", district == "ALL", { district = "ALL"; town = "ALL" })
                    }
                    items(state.districts, key = { it.name }) { d ->
                        CompactSelectPill(d.name, district == d.name, { district = d.name; town = "ALL" })
                    }
                }

                if (towns.isNotEmpty()) {
                    FilterGroupTitle("下属乡镇 / 街道")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            CompactSelectPill("全部乡镇", town == "ALL", { town = "ALL" })
                        }
                        items(towns) { t ->
                            CompactSelectPill(t, town == t, { town = t })
                        }
                    }
                }

                FilterGroupTitle("价格区间（元）")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = minPrice,
                        onValueChange = { minPrice = it.filter { c -> c.isDigit() || c == '.' } },
                        placeholder = { Text("最低价", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Text("~", color = scheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = maxPrice,
                        onValueChange = { maxPrice = it.filter { c -> c.isDigit() || c == '.' } },
                        placeholder = { Text("最高价", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(40.dp)
                ) { Text("取消", fontSize = 13.sp) }
                Button(
                    onClick = { onApply(listingType, publisherType, district, town, tag, sortBy, minPrice, maxPrice) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1.6f).height(40.dp)
                ) { Text("应用筛选条件", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun FilterGroupTitle(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private sealed class PostConfirmAction(val title: String, val desc: String, val defaultReason: String, val requireBiometric: Boolean) {
    data class TakeDownSingle(val post: PublishedPostItem) : PostConfirmAction(
        title = "下架商品/服务信息",
        desc = "将《${post.title.take(24)}》从前端下架并取消置顶（后续可恢复上线）。",
        defaultReason = "不符合平台展示规范，已暂时下架",
        requireBiometric = false,
    )

    data class DeleteSingle(val post: PublishedPostItem) : PostConfirmAction(
        title = "永久删除商品/服务信息",
        desc = "即将彻底从数据库物理删除《${post.title.take(24)}》，该操作不可撤销，系统将保留完整审计存证。",
        defaultReason = "违规/无效商品服务信息永久清理",
        requireBiometric = true,
    )

    data class BatchTakeDown(val count: Int) : PostConfirmAction(
        title = "批量下架 $count 条信息",
        desc = "所选 $count 条商品/服务信息将立即从前端下架并通知发布者。",
        defaultReason = "平台批量合规治理下架",
        requireBiometric = false,
    )

    data class BatchDelete(val count: Int) : PostConfirmAction(
        title = "批量永久删除 $count 条信息",
        desc = "即将永久删除所选 $count 条商品/服务信息，不可撤销，操作将记入不可篡改审计日志。",
        defaultReason = "平台批量清理违规/过期商品服务信息",
        requireBiometric = true,
    )
}

@Composable
private fun PostReasonConfirmDialog(
    action: PostConfirmAction,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var reason by remember(action) { mutableStateOf(action.defaultReason) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.title, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(action.desc, fontSize = 13.sp, color = scheme.onSurfaceVariant)
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("操作原因（写入审计日志并通知发布者）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reason.trim().ifBlank { action.defaultReason }) },
                colors = if (action.requireBiometric) {
                    ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text(if (action.requireBiometric) "确认永久删除" else "确认执行")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BatchCategoryPickerDialog(
    categories: List<AdminCategoryItem>,
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (categoryId: String, reason: String) -> Unit,
) {
    val parents = remember(categories) { categories.filter { it.parentId == null }.sortedBy { it.sortOrder } }
    var selectedParentId by remember(parents) { mutableStateOf(parents.firstOrNull()?.id ?: "") }
    val children = remember(categories, selectedParentId) {
        categories.filter { it.parentId == selectedParentId }.sortedBy { it.sortOrder }
    }
    var selectedCatId by remember(children) { mutableStateOf(children.firstOrNull()?.id ?: selectedParentId) }
    var reason by remember { mutableStateOf("管理员批量校准商品/服务分类") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量迁移分类（已选 $selectedCount 条）", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("1. 选择目标一级大类", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(parents, key = { it.id }) { p ->
                        CompactSelectPill(
                            label = p.name,
                            selected = selectedParentId == p.id,
                            onClick = {
                                selectedParentId = p.id
                                val firstChild = categories.filter { it.parentId == p.id }.minByOrNull { it.sortOrder }
                                selectedCatId = firstChild?.id ?: p.id
                            }
                        )
                    }
                }
                if (children.isNotEmpty()) {
                    Text("2. 选择目标二级子类", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(children, key = { it.id }) { c ->
                            CompactSelectPill(
                                label = c.name,
                                selected = selectedCatId == c.id,
                                onClick = { selectedCatId = c.id }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("操作说明") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (selectedCatId.isNotBlank()) onConfirm(selectedCatId, reason) },
                enabled = selectedCatId.isNotBlank()
            ) { Text("确认迁移") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun BatchListingTypeDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (listingType: String) -> Unit,
) {
    var chosen by remember { mutableStateOf("GOODS") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("批量修改类型（已选 $selectedCount 条）", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompactSelectPill("商品 (GOODS)", chosen == "GOODS", { chosen = "GOODS" })
                CompactSelectPill("服务 (SERVICE)", chosen == "SERVICE", { chosen = "SERVICE" })
            }
        },
        confirmButton = { Button(onClick = { onConfirm(chosen) }) { Text("确认修改") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun EditPublishedPostDialog(
    post: PublishedPostItem,
    categories: List<AdminCategoryItem>,
    districts: List<AdminDistrictMeta>,
    saving: Boolean,
    onPreviewImage: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (UpdatePublishedPostRequest) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current

    val parents = remember(categories) { categories.filter { it.parentId == null }.sortedBy { it.sortOrder } }

    var title by remember(post.id) { mutableStateOf(post.title) }
    var description by remember(post.id) { mutableStateOf(post.description) }
    var listingType by remember(post.id) { mutableStateOf(post.listingType.ifBlank { "GOODS" }) }
    var status by remember(post.id) { mutableStateOf(post.status.ifBlank { "PUBLISHED" }) }

    var selectedParentId by remember(post.id) {
        mutableStateOf(post.parentCategoryId.ifBlank { parents.firstOrNull()?.id ?: "" })
    }
    var selectedCategoryId by remember(post.id) {
        mutableStateOf(post.categoryId.ifBlank { post.category })
    }

    var priceType by remember(post.id) { mutableStateOf(post.priceType.ifBlank { "EXACT" }) }
    var priceText by remember(post.id) { mutableStateOf(post.price?.let { trimZeroPrice(it) } ?: "") }
    var priceMinText by remember(post.id) { mutableStateOf(post.priceMin?.let { trimZeroPrice(it) } ?: "") }
    var priceMaxText by remember(post.id) { mutableStateOf(post.priceMax?.let { trimZeroPrice(it) } ?: "") }
    var priceUnit by remember(post.id) { mutableStateOf(post.priceUnit ?: "") }

    var district by remember(post.id) { mutableStateOf(post.district ?: "") }
    var town by remember(post.id) { mutableStateOf(post.town ?: "") }
    var streetAddress by remember(post.id) { mutableStateOf(post.streetAddress ?: "") }

    var contactPhone by remember(post.id) { mutableStateOf(post.contactPhone ?: "") }
    var contactWechat by remember(post.id) { mutableStateOf(post.contactWechat ?: "") }
    var marketingHook by remember(post.id) { mutableStateOf(post.marketingHook ?: "") }
    var reviewNote by remember(post.id) { mutableStateOf(post.reviewNote ?: "") }

    var images by remember(post.id) { mutableStateOf(post.images) }
    var isTop by remember(post.id) { mutableStateOf(post.isTop) }
    var topScope by remember(post.id) { mutableStateOf(post.topScope ?: "CITY") }
    var isFeatured by remember(post.id) { mutableStateOf(post.isFeatured) }
    var isUrgent by remember(post.id) { mutableStateOf(post.isUrgent) }
    var isShadowBanned by remember(post.id) { mutableStateOf(post.isShadowBanned) }
    var refreshTimestamp by remember(post.id) { mutableStateOf(false) }
    var notifyUser by remember(post.id) { mutableStateOf(false) }
    var reason by remember(post.id) { mutableStateOf("") }
    var localError by remember(post.id) { mutableStateOf<String?>(null) }

    val childCats = remember(categories, selectedParentId) {
        categories.filter { it.parentId == selectedParentId }.sortedBy { it.sortOrder }
    }
    val availableTowns = remember(districts, district) {
        districts.firstOrNull { it.name == district }?.towns ?: emptyList()
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = scheme.surface,
            border = BorderStroke(0.8.dp, scheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("修改商品/服务信息", fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("ID: ${post.id}", fontSize = 10.5.sp, color = scheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { if (!saving) onDismiss() }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.size(19.dp))
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!localError.isNullOrBlank()) {
                        Surface(color = scheme.errorContainer, shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(localError ?: "", color = scheme.onErrorContainer, fontSize = 12.sp, modifier = Modifier.padding(9.dp))
                        }
                    }

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("信息标题（2-80字）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("详情描述") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    FilterGroupTitle("类型与状态")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactSelectPill("商品", listingType == "GOODS", { listingType = "GOODS" })
                        CompactSelectPill("服务", listingType == "SERVICE", { listingType = "SERVICE" })
                        Spacer(Modifier.width(4.dp))
                        listOf("PUBLISHED" to "已发布", "PAUSED" to "已暂停", "TAKEN_DOWN" to "已下架").forEach { (st, lb) ->
                            CompactSelectPill(
                                label = lb,
                                selected = status == st,
                                onClick = { status = st },
                                selectedContainerColor = scheme.secondaryContainer,
                                selectedContentColor = scheme.onSecondaryContainer
                            )
                        }
                    }

                    FilterGroupTitle("所属业务分类")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(parents, key = { it.id }) { p ->
                            CompactSelectPill(
                                label = p.name,
                                selected = selectedParentId == p.id,
                                onClick = {
                                    selectedParentId = p.id
                                    val first = categories.filter { it.parentId == p.id }.minByOrNull { it.sortOrder }
                                    selectedCategoryId = first?.id ?: p.id
                                }
                            )
                        }
                    }
                    if (childCats.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(childCats, key = { it.id }) { c ->
                                CompactSelectPill(
                                    label = c.name,
                                    selected = selectedCategoryId == c.id,
                                    onClick = { selectedCategoryId = c.id },
                                    selectedContainerColor = scheme.secondaryContainer,
                                    selectedContentColor = scheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    FilterGroupTitle("计价方式与金额")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("EXACT" to "一口价", "RANGE" to "区间价", "NEGOTIABLE" to "面议", "FREE" to "免费").forEach { (k, lb) ->
                            CompactSelectPill(lb, priceType == k, { priceType = k })
                        }
                    }
                    if (priceType == "EXACT") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = priceText,
                                onValueChange = { priceText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("金额（元）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = priceUnit,
                                onValueChange = { priceUnit = it },
                                label = { Text("单位（如 元/次）") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else if (priceType == "RANGE") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = priceMinText,
                                onValueChange = { priceMinText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("最低价（元）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = priceMaxText,
                                onValueChange = { priceMaxText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("最高价（元）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = priceUnit,
                            onValueChange = { priceUnit = it },
                            label = { Text("计价单位（可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    FilterGroupTitle("清远所属区县与乡镇")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            CompactSelectPill("清空", district.isBlank(), { district = ""; town = "" })
                        }
                        items(districts, key = { it.name }) { d ->
                            CompactSelectPill(
                                label = d.name,
                                selected = district == d.name,
                                onClick = {
                                    district = d.name
                                    if (!d.towns.contains(town)) town = ""
                                }
                            )
                        }
                    }
                    if (availableTowns.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                CompactSelectPill("不限乡镇", town.isBlank(), { town = "" })
                            }
                            items(availableTowns) { t ->
                                CompactSelectPill(t, town == t, { town = t })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = streetAddress,
                        onValueChange = { streetAddress = it },
                        label = { Text("详细街道/地址（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = contactPhone,
                            onValueChange = { contactPhone = it },
                            label = { Text("联系电话") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = contactWechat,
                            onValueChange = { contactWechat = it },
                            label = { Text("微信号") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterGroupTitle("已上传配图（${images.size} 张，点 × 删减）")
                        if (images.size < post.images.size) {
                            Text(
                                "撤销删图",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary,
                                modifier = Modifier.clickable { images = post.images }
                            )
                        }
                    }
                    if (images.isEmpty()) {
                        Text("当前无配图", fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(images.indices.toList()) { idx ->
                                val fullUrl = resolveAdminMediaUrl(images[idx])
                                Box(modifier = Modifier.size(68.dp)) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(fullUrl)
                                            .diskCachePolicy(CachePolicy.DISABLED)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(scheme.surfaceVariant)
                                            .clickable { onPreviewImage(fullUrl) }
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(scheme.error)
                                            .clickable { images = images.filterIndexed { i, _ -> i != idx } },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = "删除此图",
                                            tint = scheme.onError,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    FilterGroupTitle("推广标牌与风控开关")
                    EditSwitchRow("置顶展示", isTop) { isTop = it }
                    if (isTop) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("TOWN" to "乡镇置顶", "DISTRICT" to "区县置顶", "CITY" to "全市置顶").forEach { (sc, lb) ->
                                CompactSelectPill(lb, topScope == sc, { topScope = sc })
                            }
                        }
                    }
                    EditSwitchRow("首页精选推荐", isFeatured) { isFeatured = it }
                    EditSwitchRow("加急标识", isUrgent) { isUrgent = it }
                    EditSwitchRow("隐身限流（仅发布者可见）", isShadowBanned) { isShadowBanned = it }
                    EditSwitchRow("同时擦亮（刷新置前时间）", refreshTimestamp) { refreshTimestamp = it }

                    OutlinedTextField(
                        value = marketingHook,
                        onValueChange = { marketingHook = it },
                        label = { Text("营销卖点（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reviewNote,
                        onValueChange = { reviewNote = it },
                        label = { Text("运营备注（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("修改原因（写入审计日志）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    EditSwitchRow("保存后向发布者发送站内变更通知", notifyUser) { notifyUser = it }
                }

                HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !saving,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) { Text("取消") }
                    Button(
                        onClick = {
                            val trimmedTitle = title.trim()
                            val trimmedDesc = description.trim()
                            if (trimmedTitle.length < 2) {
                                localError = "信息标题至少需要 2 个字"
                                return@Button
                            }
                            if (trimmedDesc.length < 2) {
                                localError = "详情描述至少需要 2 个字"
                                return@Button
                            }
                            val parsedPrice = priceText.trim().toDoubleOrNull()
                            val parsedMin = priceMinText.trim().toDoubleOrNull()
                            val parsedMax = priceMaxText.trim().toDoubleOrNull()
                            if (priceType == "RANGE" && parsedMin != null && parsedMax != null && parsedMin > parsedMax) {
                                localError = "区间最低价不能大于最高价"
                                return@Button
                            }
                            localError = null
                            onSave(
                                UpdatePublishedPostRequest(
                                    title = trimmedTitle,
                                    description = trimmedDesc,
                                    category = selectedCategoryId.takeIf { it.isNotBlank() },
                                    listingType = listingType,
                                    priceType = priceType,
                                    price = if (priceType == "EXACT") parsedPrice else null,
                                    priceMin = if (priceType == "RANGE") parsedMin else null,
                                    priceMax = if (priceType == "RANGE") parsedMax else null,
                                    priceUnit = priceUnit.trim(),
                                    district = district.trim(),
                                    town = town.trim(),
                                    streetAddress = streetAddress.trim(),
                                    contactPhone = contactPhone.trim(),
                                    contactWechat = contactWechat.trim(),
                                    images = images,
                                    marketingHook = marketingHook.trim(),
                                    reviewNote = reviewNote.trim(),
                                    isTop = isTop,
                                    topScope = if (isTop) topScope else null,
                                    isFeatured = isFeatured,
                                    isUrgent = isUrgent,
                                    isShadowBanned = isShadowBanned,
                                    status = status,
                                    refreshTimestamp = refreshTimestamp,
                                    notifyUser = notifyUser,
                                    reason = reason.trim().takeIf { it.isNotEmpty() },
                                )
                            )
                        },
                        enabled = !saving,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1.4f).height(40.dp)
                    ) {
                        Text(if (saving) "保存中..." else "保存修改", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

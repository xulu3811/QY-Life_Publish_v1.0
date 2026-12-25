package com.qingyuan.lslife.admin.feature.approvals

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.qingyuan.lslife.admin.ui.components.CompactSubTabBar
import com.qingyuan.lslife.admin.ui.components.EmptyStateCard
import com.qingyuan.lslife.admin.ui.components.FeedbackBanner
import com.qingyuan.lslife.admin.ui.components.SectionCard
import com.qingyuan.lslife.admin.ui.components.SecureImagePreviewDialog
import com.qingyuan.lslife.admin.ui.components.StatusPill
import com.qingyuan.lslife.admin.ui.components.SubTabSpec
import com.qingyuan.lslife.admin.ui.components.extractFriendlyError
import com.qingyuan.lslife.admin.ui.components.formatIsoShort
import com.qingyuan.lslife.admin.ui.components.resolveAdminMediaUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

data class ApprovalsUiState(
    val loading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val wechatQr: WechatQrConfig? = null,
    val orders: List<PaymentOrderItem> = emptyList(),
    val orderStatusFilter: String = "AWAITING_VERIFY",
    val posts: List<AdminPostItem> = emptyList(),
    val postStatusFilter: String = "PENDING_MANUAL",
    val kycList: List<AdminKycItem> = emptyList(),
    val kycStatusFilter: String = "PENDING",
    val merchantCerts: List<MerchantCertItem> = emptyList(),
    val merchantStatusFilter: String = "PENDING_REVIEW",
    val reports: List<ReportItem> = emptyList(),
    val reportStatusFilter: String = "PENDING",
)

@HiltViewModel
class ApprovalsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AdminApiService,
    private val liveRepo: AdminLiveRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        liveRepo.snapshot.value.let { snap ->
            ApprovalsUiState(
                wechatQr = snap.wechatQr,
                orders = snap.pendingOrders,
                posts = snap.pendingPosts,
                kycList = snap.pendingKyc,
                merchantCerts = snap.pendingMerchants,
                reports = snap.pendingReports,
            )
        }
    )
    val state: StateFlow<ApprovalsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            liveRepo.snapshot.collect { snap ->
                val cur = _state.value
                _state.value = cur.copy(
                    wechatQr = snap.wechatQr ?: cur.wechatQr,
                    orders = if (cur.orderStatusFilter == "AWAITING_VERIFY") snap.pendingOrders else cur.orders,
                    posts = if (cur.postStatusFilter == "PENDING_MANUAL") snap.pendingPosts else cur.posts,
                    kycList = if (cur.kycStatusFilter == "PENDING") snap.pendingKyc else cur.kycList,
                    merchantCerts = if (cur.merchantStatusFilter == "PENDING_REVIEW") snap.pendingMerchants else cur.merchantCerts,
                    reports = if (cur.reportStatusFilter == "PENDING") snap.pendingReports else cur.reports,
                )
            }
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, isError = false)
    }

    fun loadTab(tabIndex: Int, silent: Boolean = true) {
        when (tabIndex) {
            0 -> loadPayments(silent = silent)
            1 -> loadPosts(silent = silent)
            2 -> loadKyc(silent = silent)
            3 -> loadMerchants(silent = silent)
            4 -> loadReports(silent = silent)
        }
    }

    fun loadPayments(status: String = _state.value.orderStatusFilter, silent: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = !silent, orderStatusFilter = status)
            runCatching {
                val qr = runCatching { api.getWechatQr().data }.getOrNull()
                val orders = api.getPaymentOrders(status = status).data?.items ?: emptyList()
                if (status == "AWAITING_VERIFY") {
                    liveRepo.updateApprovalsCache(wechatQr = qr, pendingOrders = orders)
                } else if (qr != null) {
                    liveRepo.updateApprovalsCache(wechatQr = qr)
                }
                _state.value = _state.value.copy(loading = false, wechatQr = qr ?: _state.value.wechatQr, orders = orders)
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = if (silent) _state.value.message else extractFriendlyError(err), isError = !silent)
            }
        }
    }

    fun uploadWechatQrFromUri(uri: Uri) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("无法读取所选图片")
                val body = bytes.toRequestBody("image/jpeg".toMediaTypeOrNull())
                val part = MultipartBody.Part.createFormData("image", "wechat_qr.jpg", body)
                val uploaded = api.uploadAdminImage(part).data
                    ?: throw IllegalStateException("收款码上传失败")
                val saved = api.updateWechatQr(
                    UpdateWechatQrRequest(
                        qrImageUrl = uploaded.url,
                        merchantName = _state.value.wechatQr?.merchantName?.ifBlank { "清远同城生活服务" },
                        instructions = _state.value.wechatQr?.instructions?.ifBlank { "请务必备注 6 位核销码，商户核实后秒开权益" },
                    )
                ).data
                _state.value = _state.value.copy(
                    loading = false,
                    wechatQr = saved,
                    message = "商户微信收款二维码已上传并实时生效",
                    isError = false
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
            }
        }
    }

    fun confirmPayment(orderId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.confirmPaymentOrder(orderId) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(
                        loading = false,
                        message = res.message.ifBlank { "已核销收款并秒开会员权益" },
                        isError = false
                    )
                    loadPayments()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun rejectPayment(orderId: String, reason: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.rejectPaymentOrder(orderId, RejectReasonRequest(reason)) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(loading = false, message = res.message.ifBlank { "已驳回收款单" }, isError = false)
                    loadPayments()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun loadPosts(status: String = _state.value.postStatusFilter, silent: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = !silent, postStatusFilter = status)
            runCatching {
                val items = api.getPosts(status = status).data?.items ?: emptyList()
                if (status == "PENDING_MANUAL") liveRepo.updateApprovalsCache(pendingPosts = items)
                _state.value = _state.value.copy(loading = false, posts = items)
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = if (silent) _state.value.message else extractFriendlyError(err), isError = !silent)
            }
        }
    }

    fun auditPost(postId: String, action: String, reason: String?, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.auditPost(postId, AuditActionRequest(action = action, reason = reason)) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(loading = false, message = res.message.ifBlank { "审核操作已完成" }, isError = false)
                    loadPosts()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun loadKyc(status: String = _state.value.kycStatusFilter, silent: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = !silent, kycStatusFilter = status)
            runCatching {
                val items = api.getKycRecords(status = status).data?.items ?: emptyList()
                if (status == "PENDING") liveRepo.updateApprovalsCache(pendingKyc = items)
                _state.value = _state.value.copy(loading = false, kycList = items)
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = if (silent) _state.value.message else extractFriendlyError(err), isError = !silent)
            }
        }
    }

    fun auditKyc(recordId: String, action: String, reason: String?, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.auditKyc(recordId, AuditActionRequest(action = action, reason = reason)) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(loading = false, message = res.message.ifBlank { "实名审核已完成" }, isError = false)
                    loadKyc()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun loadMerchants(status: String = _state.value.merchantStatusFilter, silent: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = !silent, merchantStatusFilter = status)
            runCatching {
                val items = api.getMerchantCerts(status = status).data ?: emptyList()
                if (status == "PENDING_REVIEW") liveRepo.updateApprovalsCache(pendingMerchants = items)
                _state.value = _state.value.copy(loading = false, merchantCerts = items)
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = if (silent) _state.value.message else extractFriendlyError(err), isError = !silent)
            }
        }
    }

    fun auditMerchant(certId: String, action: String, reason: String?, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.auditMerchantCert(certId, AuditActionRequest(action = action, reason = reason)) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(loading = false, message = res.message.ifBlank { "蓝V审核已完成" }, isError = false)
                    loadMerchants()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun loadReports(status: String = _state.value.reportStatusFilter, silent: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = !silent, reportStatusFilter = status)
            runCatching {
                val items = api.getReports(status = status).data ?: emptyList()
                if (status == "PENDING") liveRepo.updateApprovalsCache(pendingReports = items)
                _state.value = _state.value.copy(loading = false, reports = items)
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = if (silent) _state.value.message else extractFriendlyError(err), isError = !silent)
            }
        }
    }

    fun resolveReport(reportId: String, status: String, note: String, takeDown: Boolean, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.resolveReport(reportId, ResolveReportRequest(status = status, note = note, takeDownTarget = takeDown)) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(loading = false, message = res.message.ifBlank { "举报已处置" }, isError = false)
                    loadReports()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }
}

@Composable
fun ApprovalsScreen(
    selectedSubTab: Int,
    onSubTabChange: (Int) -> Unit,
    pendingCounts: PendingCounts,
    refreshTick: Int = 0,
    onRefreshBadges: () -> Unit,
    viewModel: ApprovalsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    var previewTarget by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var rejectDialog by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }

    val qrPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.uploadWechatQrFromUri(uri)
    }

    LaunchedEffect(selectedSubTab, pendingCounts, refreshTick) {
        viewModel.loadTab(selectedSubTab, silent = true)
    }

    previewTarget?.let { (url, title, sensitive) ->
        SecureImagePreviewDialog(
            imageUrl = url,
            title = title,
            isSensitivePii = sensitive,
            onDismiss = { previewTarget = null }
        )
    }

    rejectDialog?.let { (title, onConfirm) ->
        RejectReasonDialog(
            title = title,
            onDismiss = { rejectDialog = null },
            onSubmit = { reason ->
                rejectDialog = null
                onConfirm(reason)
            }
        )
    }

    val tabs = listOf(
        SubTabSpec("收款", pendingCounts.payments, isAlertBadge = true),
        SubTabSpec("信息", pendingCounts.posts),
        SubTabSpec("实名", pendingCounts.kyc),
        SubTabSpec("蓝V", pendingCounts.merchants),
        SubTabSpec("举报", pendingCounts.reports, isAlertBadge = true),
    )

    Column(modifier = Modifier.fillMaxSize()) {
        CompactSubTabBar(
            tabs = tabs,
            selectedIndex = selectedSubTab.coerceIn(0, tabs.lastIndex),
            onSelect = onSubTabChange
        )

        FeedbackBanner(
            message = state.message,
            isError = state.isError,
            onDismiss = { viewModel.clearMessage() }
        )

        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
        }

        when (selectedSubTab) {
            0 -> PaymentsTabBody(
                state = state,
                onFilter = { viewModel.loadPayments(it) },
                onRefresh = { viewModel.loadPayments(); onRefreshBadges() },
                onUploadQr = { qrPicker.launch("image/*") },
                onPreview = { url, title -> previewTarget = Triple(url, title, false) },
                onConfirm = { order ->
                    val action = { viewModel.confirmPayment(order.id, onRefreshBadges) }
                    if (activity != null) {
                        BiometricLockManager.authenticate(
                            activity = activity,
                            title = "核销收款二次安全校验",
                            subtitle = "确认已收到 ¥${order.amountYuan}（核销码 ${order.payRemarkCode}）并立即开通会员",
                            onSuccess = action,
                            onError = {}
                        )
                    } else action()
                },
                onReject = { order ->
                    rejectDialog = "驳回收款单（${order.payRemarkCode}）" to { reason ->
                        viewModel.rejectPayment(order.id, reason, onRefreshBadges)
                    }
                }
            )
            1 -> PostsTabBody(
                state = state,
                onFilter = { viewModel.loadPosts(it) },
                onRefresh = { viewModel.loadPosts(); onRefreshBadges() },
                onPreview = { url, title -> previewTarget = Triple(url, title, false) },
                onApprove = { post -> viewModel.auditPost(post.id, "APPROVE", null, onRefreshBadges) },
                onReject = { post ->
                    rejectDialog = "驳回信息《${post.title.take(14)}》" to { reason ->
                        viewModel.auditPost(post.id, "REJECT", reason, onRefreshBadges)
                    }
                },
                onTakeDown = { post ->
                    rejectDialog = "下架信息《${post.title.take(14)}》" to { reason ->
                        viewModel.auditPost(post.id, "TAKE_DOWN", reason, onRefreshBadges)
                    }
                }
            )
            2 -> KycTabBody(
                state = state,
                onFilter = { viewModel.loadKyc(it) },
                onRefresh = { viewModel.loadKyc(); onRefreshBadges() },
                onPreviewSensitive = { url, title -> previewTarget = Triple(url, title, true) },
                onApprove = { item -> viewModel.auditKyc(item.id, "APPROVE", null, onRefreshBadges) },
                onReject = { item ->
                    rejectDialog = "驳回实名（将物理销毁证件照）" to { reason ->
                        viewModel.auditKyc(item.id, "REJECT", reason, onRefreshBadges)
                    }
                }
            )
            3 -> MerchantsTabBody(
                state = state,
                onFilter = { viewModel.loadMerchants(it) },
                onRefresh = { viewModel.loadMerchants(); onRefreshBadges() },
                onPreviewSensitive = { url, title -> previewTarget = Triple(url, title, true) },
                onApprove = { item -> viewModel.auditMerchant(item.id, "APPROVE", null, onRefreshBadges) },
                onReject = { item ->
                    rejectDialog = "驳回蓝V商家「${item.storeName}」" to { reason ->
                        viewModel.auditMerchant(item.id, "REJECT", reason, onRefreshBadges)
                    }
                }
            )
            4 -> ReportsTabBody(
                state = state,
                onFilter = { viewModel.loadReports(it) },
                onRefresh = { viewModel.loadReports(); onRefreshBadges() },
                onResolveTakeDown = { rep -> viewModel.resolveReport(rep.id, "RESOLVED", "核实违规并下架目标内容", true, onRefreshBadges) },
                onResolveKeep = { rep -> viewModel.resolveReport(rep.id, "RESOLVED", "已核实处理并警告", false, onRefreshBadges) },
                onDismissInvalid = { rep -> viewModel.resolveReport(rep.id, "INVALID", "经核查未构成违规", false, onRefreshBadges) }
            )
        }
    }
}

@Composable
private fun FilterBar(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (key, label) ->
                FilterChip(
                    selected = selected == key,
                    onClick = { onSelect(key) },
                    label = { Text(label, fontSize = 11.5.sp) }
                )
            }
        }
        IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = scheme.primary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PaymentsTabBody(
    state: ApprovalsUiState,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onUploadQr: () -> Unit,
    onPreview: (String, String) -> Unit,
    onConfirm: (PaymentOrderItem) -> Unit,
    onReject: (PaymentOrderItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            SectionCard(contentPadding = PaddingValues(horizontal = 11.dp, vertical = 9.dp), verticalSpacing = 0.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(scheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.QrCode2, contentDescription = null, tint = scheme.secondary, modifier = Modifier.size(18.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("商户微信收款码", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text(
                                if (state.wechatQr?.qrImageUrl.isNullOrBlank()) "尚未上传收款码" else "已配置 · 支持相册随时替换",
                                fontSize = 10.5.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!state.wechatQr?.qrImageUrl.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = { onPreview(state.wechatQr!!.qrImageUrl, "当前商户微信收款码") },
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) { Text("查看", fontSize = 11.5.sp) }
                        }
                        FilledTonalButton(
                            onClick = onUploadQr,
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("上传码", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
        item {
            FilterBar(
                options = listOf(
                    "AWAITING_VERIFY" to "待核销",
                    "PENDING" to "扫码中",
                    "PAID" to "已开通",
                    "REJECTED" to "已驳回",
                    "ALL" to "全部",
                ),
                selected = state.orderStatusFilter,
                onSelect = onFilter,
                onRefresh = onRefresh
            )
        }
        if (state.orders.isEmpty()) {
            item { EmptyQueueCard("当前筛选下暂无微信收款核销订单") }
        } else {
            items(state.orders, key = { it.id }) { order ->
                val effectiveType = order.orderType.ifBlank { order.type }
                val displayProduct = order.skuName.ifBlank { order.skuCode }
                val confirmLabel = when {
                    effectiveType.startsWith("MEMBERSHIP") -> "确认已收款 · 开通会员"
                    effectiveType == "COIN_RECHARGE" -> "确认已收款 · 发放清远币"
                    else -> "确认已收款 · 立即开通"
                }
                val statusLabel = when (order.status) {
                    "AWAITING_VERIFY" -> "用户已点付款·待核实"
                    "PENDING" -> "扫码待付款"
                    "PAID" -> "已核销开通"
                    "REJECTED" -> "已驳回"
                    "EXPIRED" -> "已超时关闭"
                    else -> order.status
                }
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("¥${order.amountYuan}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                        StatusPill(
                            text = "核销码 ${order.payRemarkCode}",
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer
                        )
                    }
                    Text(
                        "套餐：$displayProduct · $statusLabel",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Text(
                        "用户：${order.user?.nickname ?: "-"} (${order.user?.phone ?: "-"})",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant
                    )
                    Text("单号：${order.outTradeNo} · ${formatIsoShort(order.createdAt)}", fontSize = 11.sp, color = scheme.onSurfaceVariant)

                    if (!order.paymentProofPreviewUrl.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { onPreview(order.paymentProofPreviewUrl, "付款凭证 · ${order.payRemarkCode}") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("查看用户微信付款截图")
                        }
                    }

                    if (order.status == "AWAITING_VERIFY" || order.status == "PENDING") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onReject(order) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                                modifier = Modifier.weight(1f)
                            ) { Text("驳回") }
                            Button(
                                onClick = { onConfirm(order) },
                                modifier = Modifier.weight(1.8f)
                            ) { Text(confirmLabel) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PostsTabBody(
    state: ApprovalsUiState,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onPreview: (String, String) -> Unit,
    onApprove: (AdminPostItem) -> Unit,
    onReject: (AdminPostItem) -> Unit,
    onTakeDown: (AdminPostItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FilterBar(
                options = listOf("PENDING_MANUAL" to "待审", "PUBLISHED" to "已上线", "REJECTED" to "已驳回", "ALL" to "全部"),
                selected = state.postStatusFilter,
                onSelect = onFilter,
                onRefresh = onRefresh
            )
        }
        if (state.posts.isEmpty()) {
            item { EmptyQueueCard("当前筛选下暂无分类信息") }
        } else {
            items(state.posts, key = { it.id }) { post ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(post.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        StatusPill(
                            text = post.status,
                            containerColor = if (post.status == "PENDING_MANUAL") scheme.tertiaryContainer else scheme.surfaceVariant,
                            contentColor = if (post.status == "PENDING_MANUAL") scheme.onTertiaryContainer else scheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "${post.category} · ${post.district ?: ""} ${post.town ?: ""} · 发布人 ${post.user?.nickname ?: "-"}",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant
                    )
                    if (post.description.isNotBlank()) {
                        Text(post.description.take(180), fontSize = 13.sp, color = scheme.onSurface)
                    }
                    if (!post.reviewNote.isNullOrBlank()) {
                        StatusPill(
                            text = "审校备注：${post.reviewNote}",
                            containerColor = scheme.errorContainer,
                            contentColor = scheme.onErrorContainer
                        )
                    }
                    if (post.images.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            post.images.take(3).forEach { rawUrl ->
                                val imgUrl = resolveAdminMediaUrl(rawUrl)
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(imgUrl)
                                        .diskCachePolicy(CachePolicy.DISABLED)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(scheme.surfaceVariant)
                                        .clickable { onPreview(imgUrl, post.title) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (post.status != "PUBLISHED") {
                            Button(onClick = { onApprove(post) }, modifier = Modifier.weight(1f)) { Text("通过上线") }
                        }
                        if (post.status == "PENDING_MANUAL") {
                            OutlinedButton(
                                onClick = { onReject(post) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                                modifier = Modifier.weight(1f)
                            ) { Text("驳回") }
                        }
                        if (post.status == "PUBLISHED") {
                            OutlinedButton(
                                onClick = { onTakeDown(post) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                                modifier = Modifier.weight(1f)
                            ) { Text("违规下架") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KycTabBody(
    state: ApprovalsUiState,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onPreviewSensitive: (String, String) -> Unit,
    onApprove: (AdminKycItem) -> Unit,
    onReject: (AdminKycItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FilterBar(
                options = listOf("PENDING" to "待审", "APPROVED" to "已通过", "REJECTED" to "已驳回"),
                selected = state.kycStatusFilter,
                onSelect = onFilter,
                onRefresh = onRefresh
            )
        }
        if (state.kycList.isEmpty()) {
            item { EmptyQueueCard("当前筛选下暂无个人实名审核申请") }
        } else {
            items(state.kycList, key = { it.id }) { item ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(item.realName.ifBlank { item.user?.nickname ?: "实名申请人" }, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("证件号：${item.idCardMasked} · 手机 ${item.user?.phone ?: "-"}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                        }
                        StatusPill(item.status, scheme.primaryContainer, scheme.onPrimaryContainer)
                    }
                    Text("提交时间：${formatIsoShort(item.createdAt)}", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                    if (item.status == "PENDING") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item.frontPreviewUrl?.let { url ->
                                FilledTonalButton(
                                    onClick = { onPreviewSensitive(url, "身份证人像面（防截屏）") },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) { Text("正面照", fontSize = 12.sp) }
                            }
                            item.backPreviewUrl?.let { url ->
                                FilledTonalButton(
                                    onClick = { onPreviewSensitive(url, "身份证国徽面（防截屏）") },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) { Text("反面照", fontSize = 12.sp) }
                            }
                            item.handheldPreviewUrl?.let { url ->
                                FilledTonalButton(
                                    onClick = { onPreviewSensitive(url, "手持证件照（防截屏）") },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) { Text("手持照", fontSize = 12.sp) }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onReject(item) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                                modifier = Modifier.weight(1f)
                            ) { Text("驳回并销毁原图") }
                            Button(onClick = { onApprove(item) }, modifier = Modifier.weight(1f)) { Text("核验通过") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MerchantsTabBody(
    state: ApprovalsUiState,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onPreviewSensitive: (String, String) -> Unit,
    onApprove: (MerchantCertItem) -> Unit,
    onReject: (MerchantCertItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FilterBar(
                options = listOf("PENDING_REVIEW" to "待审", "APPROVED" to "已认证", "REJECTED" to "已驳回"),
                selected = state.merchantStatusFilter,
                onSelect = onFilter,
                onRefresh = onRefresh
            )
        }
        if (state.merchantCerts.isEmpty()) {
            item { EmptyQueueCard("当前筛选下暂无商家蓝V认证申请") }
        } else {
            items(state.merchantCerts, key = { it.id }) { item ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(item.storeName, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("联系人：${item.contactName} (${item.contactPhone}) · ${item.certType}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                        }
                        StatusPill(item.status, scheme.primaryContainer, scheme.onPrimaryContainer)
                    }
                    item.licensePreviewUrl?.let { url ->
                        OutlinedButton(
                            onClick = { onPreviewSensitive(url, "${item.storeName} · 营业执照（防截屏）") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("查看加密营业执照原图（阅后即焚）") }
                    }
                    if (item.status == "PENDING_REVIEW") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onReject(item) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                                modifier = Modifier.weight(1f)
                            ) { Text("驳回") }
                            Button(onClick = { onApprove(item) }, modifier = Modifier.weight(1f)) { Text("授予蓝V认证") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportsTabBody(
    state: ApprovalsUiState,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onResolveTakeDown: (ReportItem) -> Unit,
    onResolveKeep: (ReportItem) -> Unit,
    onDismissInvalid: (ReportItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            FilterBar(
                options = listOf("PENDING" to "待处理", "RESOLVED" to "已核实", "INVALID" to "已驳回"),
                selected = state.reportStatusFilter,
                onSelect = onFilter,
                onRefresh = onRefresh
            )
        }
        if (state.reports.isEmpty()) {
            item { EmptyQueueCard("当前筛选下暂无违规举报工单") }
        } else {
            items(state.reports, key = { it.id }) { rep ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${rep.targetType} #${rep.targetId.take(10)}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        StatusPill(rep.status, scheme.tertiaryContainer, scheme.onTertiaryContainer)
                    }
                    Text("举报原因：${rep.reason}", fontSize = 13.sp, color = scheme.onSurface)
                    Text("举报人：${rep.reporter?.nickname ?: "-"} · ${formatIsoShort(rep.createdAt)}", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                    if (rep.status == "PENDING") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = { onResolveTakeDown(rep) },
                                colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                                modifier = Modifier.weight(1.3f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) { Text("下架并结案", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = { onResolveKeep(rep) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) { Text("核实警告", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = { onDismissInvalid(rep) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) { Text("无效驳回", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyQueueCard(text: String) {
    EmptyStateCard(
        title = text,
        subtitle = "实时哨兵将自动推送新提交工单",
        icon = Icons.Filled.CheckCircle
    )
}

@Composable
private fun RejectReasonDialog(
    title: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    val presets = listOf("信息内容涉嫌违规", "图片模糊/凭证不符", "核销码与收款记录不匹配", "重复/广告灌水")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { preset ->
                            SuggestionChip(
                                onClick = { reason = preset },
                                label = { Text(preset, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("驳回/处理原因（必填）") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(reason.trim()) },
                enabled = reason.trim().length >= 2
            ) { Text("确认提交") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

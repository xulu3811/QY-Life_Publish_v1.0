package com.qingyuan.lslife.admin.feature.manage

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.admin.BuildConfig
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.model.*
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.realtime.AdminRealtimeManager
import com.qingyuan.lslife.admin.core.security.BiometricLockManager
import com.qingyuan.lslife.admin.core.security.DeviceSecurityReport
import com.qingyuan.lslife.admin.core.security.SecureVault
import com.qingyuan.lslife.admin.core.service.AdminGuardService
import com.qingyuan.lslife.admin.core.service.BatteryWhitelistHelper
import com.qingyuan.lslife.admin.ui.components.EnforceSensitiveFlagSecure
import com.qingyuan.lslife.admin.ui.components.FeedbackBanner
import com.qingyuan.lslife.admin.ui.components.QrBitmapGenerator
import com.qingyuan.lslife.admin.ui.components.SectionCard
import com.qingyuan.lslife.admin.ui.components.StatusPill
import com.qingyuan.lslife.admin.ui.components.extractFriendlyError
import com.qingyuan.lslife.admin.ui.components.formatIsoShort
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ManageSubPage(val title: String) {
    HUB("管控与安全中心"),
    PUBLISHED_POSTS("已发布商品/服务管理"),
    USERS("用户与配额管理"),
    CATEGORIES("类目与敏感词库"),
    AUDIT_CHAIN("存证验真与审计日志"),
    OTA("安全 OTA 发版"),
    SECURITY("安全加固、TOTP 与哨兵推送"),
}

data class ManageUiState(
    val loading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val users: List<AdminUserItem> = emptyList(),
    val categories: List<AdminCategoryItem> = emptyList(),
    val words: List<SensitiveWordItem> = emptyList(),
    val testResult: ModerationTestResult? = null,
    val auditLogs: List<AdminAuditLogItem> = emptyList(),
    val chainReport: ChainVerifyReport? = null,
    val appVersions: List<AppVersionItem> = emptyList(),
    val totpSetup: TotpSetupData? = null,
    val publishPolicy: PublishPolicyDto = PublishPolicyDto(),
    val publishPolicyLoaded: Boolean = false,
    val savingPublishPolicy: Boolean = false,
    val publishedPostsTotal: Int? = null,
)

@HiltViewModel
class ManageViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AdminApiService,
    private val realtime: AdminRealtimeManager,
    private val liveRepo: AdminLiveRepository,
    val vault: SecureVault,
) : ViewModel() {

    private val _state = MutableStateFlow(
        liveRepo.snapshot.value.let { snap ->
            ManageUiState(
                publishPolicy = snap.publishPolicy ?: PublishPolicyDto(),
                publishPolicyLoaded = snap.publishPolicy != null,
                publishedPostsTotal = snap.publishedPostsTotal,
            )
        }
    )
    val state: StateFlow<ManageUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            liveRepo.snapshot.collect { snap ->
                _state.value = _state.value.copy(
                    publishPolicy = snap.publishPolicy ?: _state.value.publishPolicy,
                    publishPolicyLoaded = snap.publishPolicy != null || _state.value.publishPolicyLoaded,
                    publishedPostsTotal = snap.publishedPostsTotal ?: _state.value.publishedPostsTotal,
                )
            }
        }
        viewModelScope.launch {
            realtime.publishPolicyUpdates.collect { policy ->
                _state.value = _state.value.copy(publishPolicy = policy, publishPolicyLoaded = true)
            }
        }
    }

    fun loadPublishPolicy() {
        viewModelScope.launch {
            runCatching { api.getPublishPolicy().data }
                .onSuccess { policy ->
                    if (policy != null) {
                        liveRepo.updatePublishPolicyCache(policy)
                        _state.value = _state.value.copy(publishPolicy = policy, publishPolicyLoaded = true)
                    }
                }
            runCatching { api.getPublishedPosts(status = "PUBLISHED", page = 1, pageSize = 1).data }
                .onSuccess { pageDto ->
                    if (pageDto != null) {
                        liveRepo.updatePublishedPostsCache(firstPage = null)
                        _state.value = _state.value.copy(publishedPostsTotal = pageDto.stats.totalPublished)
                    }
                }
        }
    }

    fun toggleRequireRealNameForService(requireRealName: Boolean) {
        if (_state.value.savingPublishPolicy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(savingPublishPolicy = true)
            runCatching {
                api.updatePublishPolicy(UpdatePublishPolicyRequest(requireRealNameForServicePublish = requireRealName))
            }.onSuccess { res ->
                val updated = res.data ?: PublishPolicyDto(requireRealNameForServicePublish = requireRealName)
                liveRepo.updatePublishPolicyCache(updated)
                _state.value = _state.value.copy(
                    publishPolicy = updated,
                    publishPolicyLoaded = true,
                    savingPublishPolicy = false,
                    message = res.message.ifBlank {
                        if (requireRealName) {
                            "已开启实名发布管控：禁止未实名用户发布「商品/服务」"
                        } else {
                            "已关闭实名发布限制：允许未实名用户发布「商品/服务」并提交审批中心"
                        }
                    },
                    isError = false,
                )
            }.onFailure {
                _state.value = _state.value.copy(
                    savingPublishPolicy = false,
                    message = extractFriendlyError(it),
                    isError = true,
                )
            }
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, isError = false)
    }

    fun clearTotpSetup() {
        _state.value = _state.value.copy(totpSetup = null)
    }

    fun loadUsers(q: String = "") {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.getUsers(q = q).data?.items ?: emptyList() }
                .onSuccess { _state.value = _state.value.copy(loading = false, users = it) }
                .onFailure { _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true) }
        }
    }

    fun updateUserStatus(userId: String, status: String, reason: String) {
        viewModelScope.launch {
            runCatching { api.updateUserStatus(userId, UpdateUserStatusRequest(status, reason)) }
                .onSuccess {
                    _state.value = _state.value.copy(message = it.message.ifBlank { "用户状态已更新" }, isError = false)
                    loadUsers()
                }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun updateUserQuota(userId: String, freeQuota: Int?, paidQuota: Int?) {
        viewModelScope.launch {
            runCatching { api.updateUserQuota(userId, UpdateUserQuotaRequest(freeQuota, paidQuota)) }
                .onSuccess {
                    _state.value = _state.value.copy(message = "发帖配额已更新", isError = false)
                    loadUsers()
                }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun loadCategoriesAndWords() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching {
                val cats = api.getCategories().data ?: emptyList()
                val words = api.getSensitiveWords().data ?: emptyList()
                _state.value = _state.value.copy(loading = false, categories = cats, words = words)
            }.onFailure {
                _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true)
            }
        }
    }

    fun toggleCategoryActive(cat: AdminCategoryItem) {
        viewModelScope.launch {
            runCatching { api.updateCategory(cat.id, UpdateCategoryRequest(isActive = !cat.isActive)) }
                .onSuccess { loadCategoriesAndWords() }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun addWord(word: String, category: String, level: Int) {
        if (word.isBlank()) return
        viewModelScope.launch {
            runCatching { api.addSensitiveWord(AddSensitiveWordRequest(word = word.trim(), category = category, level = level)) }
                .onSuccess {
                    _state.value = _state.value.copy(message = it.message.ifBlank { "敏感词已热重载生效" }, isError = false)
                    loadCategoriesAndWords()
                }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun testModeration(content: String) {
        if (content.isBlank()) return
        viewModelScope.launch {
            runCatching { api.testSensitiveWord(ModerationTestRequest(content = content.trim())).data }
                .onSuccess { _state.value = _state.value.copy(testResult = it) }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun deleteWord(id: String) {
        viewModelScope.launch {
            runCatching { api.deleteSensitiveWord(id) }
                .onSuccess { loadCategoriesAndWords() }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun loadAuditLogs() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.getAuditLogs().data?.items ?: emptyList() }
                .onSuccess { _state.value = _state.value.copy(loading = false, auditLogs = it) }
                .onFailure { _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true) }
        }
    }

    fun verifyChain(sessionId: String) {
        if (sessionId.isBlank()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.verifyChatChain(sessionId.trim()).data }
                .onSuccess { _state.value = _state.value.copy(loading = false, chainReport = it) }
                .onFailure { _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true) }
        }
    }

    fun loadVersions() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.getAppVersions().data?.versions ?: emptyList() }
                .onSuccess { _state.value = _state.value.copy(loading = false, appVersions = it) }
                .onFailure { _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true) }
        }
    }

    fun publishVersion(req: PublishAppVersionRequest) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.publishAppVersion(req) }
                .onSuccess {
                    _state.value = _state.value.copy(loading = false, message = it.message.ifBlank { "安全 OTA 版本已发布" }, isError = false)
                    loadVersions()
                }
                .onFailure { _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true) }
        }
    }

    fun setupTotp(accountName: String?) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.setupTotp(TotpSetupRequest(accountName?.trim()?.takeIf { it.isNotEmpty() })).data }
                .onSuccess { _state.value = _state.value.copy(loading = false, totpSetup = it) }
                .onFailure { _state.value = _state.value.copy(loading = false, message = extractFriendlyError(it), isError = true) }
        }
    }

    fun verifyTotp(code: String) {
        viewModelScope.launch {
            runCatching { api.verifyTotp(TotpVerifyRequest(code)) }
                .onSuccess { res ->
                    res.data?.token?.takeIf { it.isNotBlank() }?.let { vault.updateToken(it) }
                    _state.value = _state.value.copy(totpSetup = null, message = res.message.ifBlank { "双因子认证已生效" }, isError = false)
                }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun changePassword(oldPwd: String, newPwd: String) {
        viewModelScope.launch {
            runCatching { api.changePassword(ChangePasswordRequest(oldPwd, newPwd)) }
                .onSuccess { res ->
                    res.data?.token?.takeIf { it.isNotBlank() }?.let { vault.updateToken(it) }
                    _state.value = _state.value.copy(message = res.message.ifBlank { "密码已更新并踢出其他设备" }, isError = false)
                }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun forceLogoutAll(reason: String) {
        viewModelScope.launch {
            runCatching { api.forceLogoutAll(ForceLogoutRequest(reason.ifBlank { "超级管理员执行全站紧急会话熔断" })) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(message = res.message.ifBlank { "全站会话已熔断" }, isError = false)
                }
                .onFailure { _state.value = _state.value.copy(message = extractFriendlyError(it), isError = true) }
        }
    }

    fun toggleGuardService(enabled: Boolean) {
        vault.setGuardEnabled(enabled)
        if (enabled) AdminGuardService.start(context) else AdminGuardService.stop(context)
    }
}

@Composable
fun ManagementScreen(
    profile: AdminProfile?,
    securityReport: DeviceSecurityReport,
    page: ManageSubPage,
    onPageChange: (ManageSubPage) -> Unit,
    onLogout: () -> Unit,
    viewModel: ManageViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    BackHandler(enabled = page != ManageSubPage.HUB) {
        onPageChange(ManageSubPage.HUB)
    }

    LaunchedEffect(page) {
        when (page) {
            ManageSubPage.HUB -> viewModel.loadPublishPolicy()
            ManageSubPage.USERS -> viewModel.loadUsers()
            ManageSubPage.CATEGORIES -> viewModel.loadCategoriesAndWords()
            ManageSubPage.AUDIT_CHAIN -> viewModel.loadAuditLogs()
            ManageSubPage.OTA -> viewModel.loadVersions()
            else -> {}
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        FeedbackBanner(
            message = state.message,
            isError = state.isError,
            onDismiss = { viewModel.clearMessage() }
        )

        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
        }

        when (page) {
            ManageSubPage.HUB -> ManagementHubBody(
                profile = profile,
                securityReport = securityReport,
                state = state,
                onToggleRequireRealName = { viewModel.toggleRequireRealNameForService(it) },
                onOpen = onPageChange,
                onLogout = onLogout
            )
            ManageSubPage.PUBLISHED_POSTS -> PublishedPostsManageBody()
            ManageSubPage.USERS -> UsersManageBody(state = state, viewModel = viewModel)
            ManageSubPage.CATEGORIES -> CategoriesWordsBody(state = state, viewModel = viewModel)
            ManageSubPage.AUDIT_CHAIN -> AuditChainBody(state = state, viewModel = viewModel)
            ManageSubPage.OTA -> OtaManageBody(state = state, viewModel = viewModel)
            ManageSubPage.SECURITY -> SecurityCenterBody(
                profile = profile,
                securityReport = securityReport,
                state = state,
                viewModel = viewModel
            )
        }
    }
}

@Composable
private fun ManagementHubBody(
    profile: AdminProfile?,
    securityReport: DeviceSecurityReport,
    state: ManageUiState,
    onToggleRequireRealName: (Boolean) -> Unit,
    onOpen: (ManageSubPage) -> Unit,
    onLogout: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val username = profile?.username?.ifBlank { "admin" } ?: "admin"
    val cleanIp = (profile?.lastLoginIp ?: "-").replace("[", "· ").replace("]", "").trim()

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 紧凑单行管理员身份与终端安全条（彻底消除大块留白与设备名错行）
        item {
            SectionCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalSpacing = 0.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = username.take(1).uppercase(),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            color = scheme.primary
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(username, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = scheme.onSurface)
                            StatusPill(
                                text = profile?.role ?: "admin",
                                containerColor = scheme.primaryContainer.copy(alpha = 0.7f),
                                contentColor = scheme.onPrimaryContainer
                            )
                            StatusPill(
                                text = "v${BuildConfig.VERSION_NAME}",
                                containerColor = scheme.surfaceVariant,
                                contentColor = scheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "上次登录 $cleanIp",
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StatusPill(
                            text = if (securityReport.isClean) "终端纯净" else "环境风险",
                            containerColor = if (securityReport.isClean) scheme.secondaryContainer else scheme.errorContainer,
                            contentColor = if (securityReport.isClean) scheme.onSecondaryContainer else scheme.onErrorContainer,
                            dotColor = if (securityReport.isClean) scheme.secondary else scheme.error
                        )
                        StatusPill(
                            text = if (profile?.totpEnabled == true) "TOTP已启" else "未开TOTP",
                            containerColor = if (profile?.totpEnabled == true) scheme.secondaryContainer.copy(alpha = 0.65f) else scheme.tertiaryContainer,
                            contentColor = if (profile?.totpEnabled == true) scheme.onSecondaryContainer else scheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        // 2. 精练单行式「实名发布管控」快速开关卡
        item {
            val requireRealName = state.publishPolicy.requireRealNameForServicePublish
            SectionCard(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalSpacing = 0.dp,
                containerColor = if (requireRealName) scheme.surface else scheme.tertiaryContainer.copy(alpha = 0.25f),
                borderColor = if (requireRealName) scheme.outlineVariant.copy(alpha = 0.85f) else scheme.tertiary.copy(alpha = 0.35f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (requireRealName) scheme.primaryContainer else scheme.tertiaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = if (requireRealName) scheme.primary else scheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("未实名禁发商品/服务", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            StatusPill(
                                text = if (!state.publishPolicyLoaded) "同步中" else if (requireRealName) "拦截中" else "允许提审",
                                containerColor = if (requireRealName) scheme.primaryContainer else scheme.tertiaryContainer,
                                contentColor = if (requireRealName) scheme.onPrimaryContainer else scheme.onTertiaryContainer
                            )
                        }
                        Text(
                            text = if (requireRealName) {
                                "已开启：禁止未实名用户提交商品/服务"
                            } else {
                                "已关闭：未实名提交后进入审批中心审核"
                            },
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = requireRealName,
                        enabled = state.publishPolicyLoaded && !state.savingPublishPolicy,
                        onCheckedChange = onToggleRequireRealName,
                    )
                }
            }
        }

        // 3. 业务内容与风控治理 —— 2×2 精致对称功能网格（零换行错位、一屏全览）
        item {
            Text(
                text = "业务运营与风控治理",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            )
            Spacer(Modifier.height(5.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ManageBentoTile(
                        icon = Icons.Filled.Storefront,
                        iconTint = scheme.primary,
                        iconBg = scheme.primaryContainer,
                        title = "商品/服务管理",
                        subtitle = "分类筛选 · 编辑 · 删减",
                        badgeText = state.publishedPostsTotal?.let { "在线 $it" },
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(ManageSubPage.PUBLISHED_POSTS) }
                    )
                    ManageBentoTile(
                        icon = Icons.Filled.Group,
                        iconTint = scheme.secondary,
                        iconBg = scheme.secondaryContainer,
                        title = "用户与配额",
                        subtitle = "检索 · 封禁 · 额度调整",
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(ManageSubPage.USERS) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ManageBentoTile(
                        icon = Icons.Filled.Category,
                        iconTint = scheme.tertiary,
                        iconBg = scheme.tertiaryContainer,
                        title = "类目与敏感词",
                        subtitle = "分类开关 · DFA 热重载",
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(ManageSubPage.CATEGORIES) }
                    )
                    ManageBentoTile(
                        icon = Icons.Filled.History,
                        iconTint = scheme.primary,
                        iconBg = scheme.surfaceVariant,
                        title = "存证与审计",
                        subtitle = "IM 哈希验真 · 审计留痕",
                        modifier = Modifier.weight(1f),
                        onClick = { onOpen(ManageSubPage.AUDIT_CHAIN) }
                    )
                }
            }
        }

        // 4. 发版与终端安全 —— 紧凑分组列表卡
        item {
            Text(
                text = "客户端发版与终端安全",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            )
            Spacer(Modifier.height(5.dp))
            SectionCard(contentPadding = PaddingValues(vertical = 2.dp), verticalSpacing = 0.dp) {
                ManageEntryRow(
                    icon = Icons.Filled.SystemUpdate,
                    iconTint = scheme.primary,
                    iconBg = scheme.primaryContainer.copy(alpha = 0.7f),
                    title = "安全 OTA 发版管理",
                    subtitle = "发布 C 端 HTTPS + SHA-256 强制/推荐更新"
                ) { onOpen(ManageSubPage.OTA) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.75f))
                ManageEntryRow(
                    icon = Icons.Filled.Security,
                    iconTint = scheme.secondary,
                    iconBg = scheme.secondaryContainer.copy(alpha = 0.7f),
                    title = "安全加固、TOTP 与推送哨兵",
                    subtitle = "指纹锁屏 · 防截屏 · 3级弹窗 · 全站熔断"
                ) { onOpen(ManageSubPage.SECURITY) }
            }
        }

        // 5. 紧凑安全退出按钮
        item {
            OutlinedButton(
                onClick = onLogout,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                border = BorderStroke(0.9.dp, scheme.error.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("安全退出并擦除本地加密凭据", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ManageBentoTile(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    badgeText: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = scheme.surface,
        border = BorderStroke(0.8.dp, scheme.outlineVariant.copy(alpha = 0.85f)),
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(17.dp))
                }
                if (!badgeText.isNullOrBlank()) {
                    StatusPill(
                        text = badgeText,
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 10.5.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ManageEntryRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun UsersManageBody(state: ManageUiState, viewModel: ManageViewModel) {
    val scheme = MaterialTheme.colorScheme
    val activity = LocalContext.current as? FragmentActivity
    var query by remember { mutableStateOf("") }
    var quotaUser by remember { mutableStateOf<AdminUserItem?>(null) }

    quotaUser?.let { u ->
        var freeQ by remember(u.id) { mutableStateOf(u.freeQuota.toString()) }
        var paidQ by remember(u.id) { mutableStateOf(u.paidQuota.toString()) }
        AlertDialog(
            onDismissRequest = { quotaUser = null },
            title = { Text("调整配额 · ${u.nickname}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = freeQ,
                        onValueChange = { freeQ = it.filter { c -> c.isDigit() } },
                        label = { Text("月度免费配额") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = paidQ,
                        onValueChange = { paidQ = it.filter { c -> c.isDigit() } },
                        label = { Text("付费加量配额") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateUserQuota(u.id, freeQ.toIntOrNull(), paidQ.toIntOrNull())
                    quotaUser = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { quotaUser = null }) { Text("取消") } }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索手机号或昵称...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { viewModel.loadUsers(query) }) { Text("查询") }
            }
        }
        items(state.users, key = { it.id }) { u ->
            SectionCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(u.nickname.ifBlank { u.phone ?: u.id }, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("${u.phone ?: "-"} · 会员 ${u.membershipTier} · 实名 ${u.realNameStatus}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                    StatusPill(
                        text = u.status,
                        containerColor = if (u.status == "active") scheme.secondaryContainer else scheme.errorContainer,
                        contentColor = if (u.status == "active") scheme.onSecondaryContainer else scheme.onErrorContainer
                    )
                }
                Text("配额：免费 ${u.freeQuota} / 付费 ${u.paidQuota} · 清远币 ${u.wallet?.coinBalance ?: 0}", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { quotaUser = u }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("调配额", fontSize = 12.sp)
                    }
                    if (u.status != "active") {
                        FilledTonalButton(
                            onClick = { viewModel.updateUserStatus(u.id, "active", "管理员解封恢复") },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("恢复正常", fontSize = 12.sp) }
                    }
                    if (u.status != "banned") {
                        OutlinedButton(
                            onClick = {
                                val doBan = { viewModel.updateUserStatus(u.id, "banned", "管理员手机端违规封禁") }
                                if (activity != null) {
                                    BiometricLockManager.authenticate(
                                        activity = activity,
                                        title = "封禁用户二次确认",
                                        subtitle = "封禁 ${u.nickname} 将立即断开其连接并下架全部信息",
                                        onSuccess = doBan,
                                        onError = {}
                                    )
                                } else doBan()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("封号断连", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

private val SENSITIVE_CATEGORY_OPTIONS = listOf(
    Triple("POLITICS", "涉政", 3),
    Triple("TERRORISM", "涉恐", 3),
    Triple("VIOLENCE", "暴力", 3),
    Triple("PORN", "色情", 2),
    Triple("GAMBLING", "赌博", 3),
    Triple("RUMOR", "谣言", 2),
    Triple("PROFANITY", "脏话", 2),
    Triple("PERSONAL_NAME", "姓名隐私", 2),
    Triple("PROHIBITED", "违禁", 3),
    Triple("SCAM", "涉诈", 2),
    Triple("GENERAL", "常规", 1),
)

private fun sensitiveCategoryLabel(code: String): String =
    SENSITIVE_CATEGORY_OPTIONS.firstOrNull { it.first == code }?.second ?: code

@Composable
private fun CategoriesWordsBody(state: ManageUiState, viewModel: ManageViewModel) {
    val scheme = MaterialTheme.colorScheme
    var newWord by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("POLITICS") }
    var level by remember { mutableIntStateOf(3) }
    var filterCategory by remember { mutableStateOf("ALL") }
    var keyword by remember { mutableStateOf("") }
    var testInput by remember { mutableStateOf("") }

    val filteredWords = remember(state.words, filterCategory, keyword) {
        state.words.filter { w ->
            (filterCategory == "ALL" || w.category == filterCategory) &&
                (keyword.isBlank() || w.word.contains(keyword.trim(), ignoreCase = true))
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            SectionCard {
                Text("新增违法违规敏感词（实时热重载）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newWord,
                        onValueChange = { newWord = it },
                        placeholder = { Text("输入违规敏感词...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        viewModel.addWord(newWord, selectedCategory, level)
                        newWord = ""
                    }) { Text("入库") }
                }
                Text("风险分类", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SENSITIVE_CATEGORY_OPTIONS) { (code, label, defaultLv) ->
                        FilterChip(
                            selected = selectedCategory == code,
                            onClick = {
                                selectedCategory = code
                                level = defaultLv
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "L1 人工复审", 2 to "L2 直接拦截", 3 to "L3 高危告警").forEach { (lv, label) ->
                        FilterChip(selected = level == lv, onClick = { level = lv }, label = { Text(label, fontSize = 11.sp) })
                    }
                }
            }
        }
        item {
            SectionCard {
                Text("在线违规词模拟检测", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = testInput,
                        onValueChange = { testInput = it },
                        placeholder = { Text("输入测试文本验证拦截规则...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = { viewModel.testModeration(testInput) }) { Text("检测") }
                }
                state.testResult?.let { res ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (res.pass) scheme.secondaryContainer else scheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = when (res.status) {
                                    "REJECTED" -> "已拦截（L${res.level}）：${res.note ?: "违规敏感词"}"
                                    "PENDING_MANUAL" -> "转人工复审（L${res.level}）：${res.note ?: ""}"
                                    else -> "检测通过（合规内容）"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (res.pass) scheme.onSecondaryContainer else scheme.onErrorContainer
                            )
                            if (res.matchedWords.isNotEmpty()) {
                                Text(
                                    text = "命中：${res.categoryLabels.joinToString("、")} · ${res.matchedWords.take(4).joinToString("、")}",
                                    fontSize = 11.sp,
                                    color = if (res.pass) scheme.onSecondaryContainer else scheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            SectionCard {
                Text("敏感词库（当前 ${filteredWords.size} / 共 ${state.words.size} 条）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = { Text("按关键词搜索词库...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = filterCategory == "ALL",
                            onClick = { filterCategory = "ALL" },
                            label = { Text("全部(${state.words.size})", fontSize = 11.sp) }
                        )
                    }
                    items(SENSITIVE_CATEGORY_OPTIONS) { (code, label, _) ->
                        val count = state.words.count { it.category == code }
                        FilterChip(
                            selected = filterCategory == code,
                            onClick = { filterCategory = code },
                            label = { Text("$label($count)", fontSize = 11.sp) }
                        )
                    }
                }
                filteredWords.take(60).forEach { w ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(w.word, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            StatusPill(
                                text = "${sensitiveCategoryLabel(w.category)} · L${w.level}",
                                containerColor = if (w.level >= 3) scheme.errorContainer else scheme.secondaryContainer,
                                contentColor = if (w.level >= 3) scheme.onErrorContainer else scheme.onSecondaryContainer
                            )
                        }
                        IconButton(onClick = { viewModel.deleteWord(w.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除", tint = scheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        item {
            SectionCard {
                Text("同城服务分类开关（共 ${state.categories.size} 项）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                state.categories.take(30).forEach { c ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${c.name} (${c.id})", fontSize = 12.sp)
                        Switch(checked = c.isActive, onCheckedChange = { viewModel.toggleCategoryActive(c) })
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditChainBody(state: ManageUiState, viewModel: ManageViewModel) {
    val scheme = MaterialTheme.colorScheme
    var sessionId by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            SectionCard {
                Text("司法级 IM 聊天 SHA-256 存证链校验", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = sessionId,
                        onValueChange = { sessionId = it },
                        placeholder = { Text("输入 ChatSession ID...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { viewModel.verifyChain(sessionId) }) { Text("验真") }
                }
                state.chainReport?.let { rep ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (rep.valid) scheme.secondaryContainer else scheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (rep.valid) "校验通过：共 ${rep.totalMessages} 条密文消息哈希链完整无篡改"
                            else "检测到链条异常：总计 ${rep.totalMessages} 条，断裂序号 ${rep.brokenSeq ?: "-"}",
                            fontSize = 12.sp,
                            color = if (rep.valid) scheme.onSecondaryContainer else scheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
        items(state.auditLogs, key = { it.id }) { log ->
            SectionCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(log.actionType, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = scheme.primary)
                    Text(formatIsoShort(log.createdAt), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                }
                Text("操作人：${log.admin?.username ?: "-"} · 目标 ${log.targetType}#${log.targetId.take(12)} · IP ${log.ip ?: "-"}", fontSize = 12.sp)
                if (!log.reason.isNullOrBlank()) {
                    Text("备注：${log.reason}", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun OtaManageBody(state: ManageUiState, viewModel: ManageViewModel) {
    val scheme = MaterialTheme.colorScheme
    var versionName by remember { mutableStateOf("") }
    var versionCode by remember { mutableStateOf("") }
    var downloadUrl by remember { mutableStateOf("https://43.163.203.127/releases/") }
    var sha256 by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var forced by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            SectionCard {
                Text("发布 C 端安全 OTA 版本", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = versionName, onValueChange = { versionName = it }, label = { Text("版本名如 1.6") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = versionCode, onValueChange = { versionCode = it.filter { c -> c.isDigit() } }, label = { Text("Code 如 16") }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                OutlinedTextField(value = downloadUrl, onValueChange = { downloadUrl = it }, label = { Text("HTTPS 下载地址") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = sha256, onValueChange = { sha256 = it.trim() }, label = { Text("APK 64 位 SHA-256 校验和") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("更新说明") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = forced, onCheckedChange = { forced = it })
                        Text("强制更新", fontSize = 13.sp)
                    }
                    Button(
                        onClick = {
                            val code = versionCode.toIntOrNull() ?: return@Button
                            viewModel.publishVersion(PublishAppVersionRequest(versionName.trim(), code, downloadUrl.trim(), notes.trim(), forced, true, sha256.trim()))
                        },
                        enabled = versionName.isNotBlank() && versionCode.isNotBlank() && sha256.length == 64 && notes.isNotBlank()
                    ) { Text("发布版本") }
                }
            }
        }
        items(state.appVersions, key = { it.id }) { v ->
            SectionCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("v${v.versionName} (${v.versionCode})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    StatusPill(
                        text = if (v.isActive) "当前激活" else "历史版本",
                        containerColor = if (v.isActive) scheme.secondaryContainer else scheme.surfaceVariant,
                        contentColor = if (v.isActive) scheme.onSecondaryContainer else scheme.onSurfaceVariant
                    )
                }
                Text(v.releaseNotes, fontSize = 12.sp)
                Text("SHA-256: ${v.sha256.take(24)}...", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SecurityCenterBody(
    profile: AdminProfile?,
    securityReport: DeviceSecurityReport,
    state: ManageUiState,
    viewModel: ManageViewModel,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val vault = viewModel.vault

    val globalFlagSecure by vault.globalFlagSecure.collectAsStateWithLifecycle()
    val bioTimeout by vault.biometricTimeoutMinutes.collectAsStateWithLifecycle()
    val guardEnabled by vault.guardEnabled.collectAsStateWithLifecycle()
    val notifyOps by vault.notifyOps.collectAsStateWithLifecycle()
    val notifyPayments by vault.notifyPayments.collectAsStateWithLifecycle()
    val notifyAudits by vault.notifyAudits.collectAsStateWithLifecycle()

    var oldPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var totpCode by remember { mutableStateOf("") }

    // TOTP 密钥与二维码展示弹窗（强制 FLAG_SECURE 防截屏）
    state.totpSetup?.let { setup ->
        EnforceSensitiveFlagSecure()
        val qrBmp: Bitmap? = remember(setup.otpauthUri) { QrBitmapGenerator.generate(setup.otpauthUri, 520) }
        AlertDialog(
            onDismissRequest = { viewModel.clearTotpSetup() },
            title = { Text("TOTP 双因子密钥配置（已开启防截屏）", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    qrBmp?.let { bmp ->
                        Image(bitmap = bmp.asImageBitmap(), contentDescription = "TOTP QR", modifier = Modifier.size(180.dp))
                    }
                    Text("Base32 密钥：${setup.secret}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    OutlinedTextField(
                        value = totpCode,
                        onValueChange = { totpCode = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("输入验证器 6 位动态码完成绑定") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.verifyTotp(totpCode) }, enabled = totpCode.length == 6) { Text("核验启用") }
            },
            dismissButton = { TextButton(onClick = { viewModel.clearTotpSetup() }) { Text("取消") } }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 推送哨兵与保活配置
        item {
            SectionCard {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = scheme.primary)
                    Text("运营哨兵实时推送与 3 级通知渠道", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                SwitchRow("前台常驻哨兵守护服务（防杀保活）", guardEnabled) { viewModel.toggleGuardService(it) }
                SwitchRow("紧急服务器与程序故障预警弹窗", notifyOps) { vault.setNotifyOps(it) }
                SwitchRow("微信收款待核销秒级弹窗提醒", notifyPayments) { vault.setNotifyPayments(it) }
                SwitchRow("信息/实名/蓝V/举报待审批弹窗", notifyAudits) { vault.setNotifyAudits(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { BatteryWhitelistHelper.requestIgnoreBatteryOptimizations(context) }, modifier = Modifier.weight(1f)) {
                        Text("电池白名单", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { BatteryWhitelistHelper.openNotificationSettings(context) }, modifier = Modifier.weight(1f)) {
                        Text("系统通知权限", fontSize = 12.sp)
                    }
                }
            }
        }

        // 2. 终端安全加固（生物识别锁 + 防截屏策略 + 环境自检）
        item {
            SectionCard {
                Text("终端安全加固策略", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("切后台自动指纹/面容锁屏超时", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "立即", 5 to "5分钟", 15 to "15分钟", -1 to "关闭").forEach { (min, label) ->
                        FilterChip(
                            selected = bioTimeout == min,
                            onClick = { vault.setBiometricTimeoutMinutes(min) },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                SwitchRow("全局防截屏/防录屏（关闭时仅证件/TOTP 强制防截屏）", globalFlagSecure) {
                    vault.setGlobalFlagSecure(it)
                }
                Text(
                    text = if (securityReport.isClean) "环境自检：通过（未发现 Root、调试器或篡改特征；证书双钉扎与禁代理抓包已启用）"
                    else "环境风险：${securityReport.findings.joinToString("；")}",
                    fontSize = 11.sp,
                    color = if (securityReport.isClean) scheme.secondary else scheme.error
                )
            }
        }

        // 3. TOTP 与修改密码
        item {
            SectionCard {
                Text("双因子认证（TOTP）与账号密码", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                FilledTonalButton(onClick = { viewModel.setupTotp(profile?.username) }, modifier = Modifier.fillMaxWidth()) {
                    Text("生成 / 轮换本地离线 TOTP 二维码")
                }
                OutlinedTextField(
                    value = oldPwd,
                    onValueChange = { oldPwd = it },
                    label = { Text("当前管理员密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPwd,
                    onValueChange = { newPwd = it },
                    label = { Text("新密码（8-64位含字母与数字）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        viewModel.changePassword(oldPwd, newPwd)
                        oldPwd = ""
                        newPwd = ""
                    },
                    enabled = oldPwd.isNotBlank() && newPwd.length >= 8,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("修改密码并踢出其他终端会话") }
            }
        }

        // 4. Superadmin 全站紧急会话熔断
        if (profile?.role == "superadmin") {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = scheme.error)
                            Text("Superadmin 紧急全站会话熔断", fontWeight = FontWeight.Bold, color = scheme.onErrorContainer)
                        }
                        Text("立即递增全库 C 端用户 tokenVersion 并断开所有在线 WebSocket 连接。", fontSize = 12.sp, color = scheme.onErrorContainer)
                        Button(
                            onClick = {
                                val trigger = { viewModel.forceLogoutAll("手机端超级管理员触发紧急全站熔断") }
                                if (activity != null) {
                                    BiometricLockManager.authenticate(
                                        activity = activity,
                                        title = "高危操作：全站紧急会话熔断",
                                        subtitle = "请通过指纹或锁屏密码核验超级管理员本人操作",
                                        onSuccess = trigger,
                                        onError = {}
                                    )
                                } else trigger()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("生物识别核验并执行全站强制下线") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

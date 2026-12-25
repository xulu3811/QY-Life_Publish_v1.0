package com.qingyuan.lslife.admin.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.model.AdminLoginRequest
import com.qingyuan.lslife.admin.core.model.AdminProfile
import com.qingyuan.lslife.admin.core.model.AdminRealtimeEvent
import com.qingyuan.lslife.admin.core.model.PendingCounts
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.network.SessionEventBus
import com.qingyuan.lslife.admin.core.realtime.AdminRealtimeManager
import com.qingyuan.lslife.admin.core.security.AdminClientCertManager
import com.qingyuan.lslife.admin.core.security.ClientCertStatus
import com.qingyuan.lslife.admin.core.security.DeviceSecurityReport
import com.qingyuan.lslife.admin.core.security.SecureVault
import com.qingyuan.lslife.admin.core.security.SecurityGuard
import com.qingyuan.lslife.admin.core.service.AdminGuardService
import com.qingyuan.lslife.admin.ui.components.extractFriendlyError
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject

data class LoginUiState(
    val loading: Boolean = false,
    val requireTotpStep: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class AdminSessionViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AdminApiService,
    val vault: SecureVault,
    val certManager: AdminClientCertManager,
    private val okHttpClient: OkHttpClient,
    val realtimeManager: AdminRealtimeManager,
    private val liveRepository: AdminLiveRepository,
    private val sessionBus: SessionEventBus,
) : ViewModel() {

    val sessionActive: StateFlow<Boolean> = vault.sessionActive
    val profile: StateFlow<AdminProfile?> = vault.profile
    val clientCertStatus: StateFlow<ClientCertStatus> = certManager.status
    val certInitialized: StateFlow<Boolean> = certManager.initialized
    val wsConnected: StateFlow<Boolean> = realtimeManager.connected
    val pendingCounts: StateFlow<PendingCounts> = realtimeManager.pendingCounts
    val opsAlertCount: StateFlow<Int> = realtimeManager.opsAlertCount
    val latestBannerEvent: StateFlow<AdminRealtimeEvent?> = realtimeManager.latestBannerEvent

    private val _certMessage = MutableStateFlow<String?>(null)
    val certMessage: StateFlow<String?> = _certMessage.asStateFlow()

    private val _loginState = MutableStateFlow(LoginUiState())
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val _biometricLocked = MutableStateFlow(false)
    val biometricLocked: StateFlow<Boolean> = _biometricLocked.asStateFlow()

    private val _sessionMessage = MutableStateFlow<String?>(null)
    val sessionMessage: StateFlow<String?> = _sessionMessage.asStateFlow()

    private val _securityReport = MutableStateFlow(SecurityGuard.inspectDevice(context))
    val securityReport: StateFlow<DeviceSecurityReport> = _securityReport.asStateFlow()

    private val _deepLinkRoute = MutableStateFlow<String?>(null)
    val deepLinkRoute: StateFlow<String?> = _deepLinkRoute.asStateFlow()

    init {
        viewModelScope.launch {
            sessionBus.sessionExpired.collect { reason ->
                AdminGuardService.stop(context)
                realtimeManager.disconnect()
                liveRepository.clearOnLogout()
                _biometricLocked.value = false
                _sessionMessage.value = reason
            }
        }
        viewModelScope.launch {
            certManager.initialized.first { it }
            if (vault.sessionActive.value && certManager.status.value.bound) {
                startGuardAndSync()
            }
        }
    }

    fun submitLogin(username: String, password: String, totp: String?) {
        if (!certManager.status.value.bound) {
            _loginState.value = _loginState.value.copy(
                error = "请先绑定本机专属硬件证书（导入 .p12 或系统 KeyChain），未授权终端仅限普通用户/商家访问"
            )
            return
        }
        val u = username.trim()
        val p = password
        val t = totp?.trim()?.takeIf { it.isNotEmpty() }
        if (u.isEmpty() || p.isEmpty()) {
            _loginState.value = _loginState.value.copy(error = "请输入管理员账号与密码")
            return
        }
        viewModelScope.launch {
            _loginState.value = _loginState.value.copy(loading = true, error = null)
            runCatching {
                api.login(AdminLoginRequest(username = u, password = p, totp = t))
            }.onSuccess { env ->
                val data = env.data
                if (data == null) {
                    _loginState.value = _loginState.value.copy(loading = false, error = env.message.ifBlank { "登录响应为空" })
                    return@onSuccess
                }
                if (data.requireTotp) {
                    _loginState.value = LoginUiState(loading = false, requireTotpStep = true, error = null)
                    return@onSuccess
                }
                val token = data.token
                val admin = data.admin
                if (!token.isNullOrBlank() && admin != null) {
                    vault.saveSession(token, admin)
                    _loginState.value = LoginUiState()
                    _sessionMessage.value = null
                    startGuardAndSync()
                } else {
                    _loginState.value = _loginState.value.copy(loading = false, error = "未获取到有效令牌")
                }
            }.onFailure { err ->
                _loginState.value = _loginState.value.copy(loading = false, error = extractFriendlyError(err))
            }
        }
    }

    fun resetLoginStep() {
        _loginState.value = LoginUiState()
    }

    fun clearSessionMessage() {
        _sessionMessage.value = null
    }

    fun clearCertMessage() {
        _certMessage.value = null
    }

    fun importP12Certificate(uri: Uri, password: String) {
        viewModelScope.launch {
            _certMessage.value = null
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                _certMessage.value = "无法读取所选证书文件，请重新选择 .p12 文件"
                return@launch
            }
            val res = certManager.importP12(bytes, password)
            res.onSuccess { status ->
                withContext(Dispatchers.IO) {
                    certManager.invalidateTlsSessions()
                    okHttpClient.dispatcher.cancelAll()
                    okHttpClient.connectionPool.evictAll()
                }
                _loginState.value = _loginState.value.copy(error = null)
                _certMessage.value = "硬件证书绑定成功：${status.deviceLabel}（指纹 ${status.fingerprintShort}）"
                if (vault.sessionActive.value) {
                    _biometricLocked.value = false
                    startGuardAndSync()
                }
            }.onFailure { err ->
                _certMessage.value = err.message ?: "证书导入失败，请核对文件与密码是否正确"
            }
        }
    }

    fun bindKeyChainAlias(alias: String) {
        viewModelScope.launch {
            _certMessage.value = null
            val res = certManager.bindKeyChainAlias(alias)
            res.onSuccess { status ->
                withContext(Dispatchers.IO) {
                    certManager.invalidateTlsSessions()
                    okHttpClient.dispatcher.cancelAll()
                    okHttpClient.connectionPool.evictAll()
                }
                _loginState.value = _loginState.value.copy(error = null)
                _certMessage.value = "系统 KeyChain 证书绑定成功：${status.deviceLabel}"
                if (vault.sessionActive.value) {
                    _biometricLocked.value = false
                    startGuardAndSync()
                }
            }.onFailure { err ->
                _certMessage.value = err.message ?: "系统证书绑定失败"
            }
        }
    }

    fun clearClientCert() {
        certManager.clearBoundCert()
        viewModelScope.launch(Dispatchers.IO) {
            okHttpClient.connectionPool.evictAll()
        }
        _certMessage.value = "已解除当前硬件证书绑定"
    }

    fun startGuardAndSync() {
        if (vault.guardEnabled.value) {
            AdminGuardService.start(context)
        }
        realtimeManager.connectIfLoggedIn()
        liveRepository.warmUpAllSilently()
        viewModelScope.launch {
            runCatching { api.getMe().data }
                .getOrNull()
                ?.let { vault.updateProfile(it) }
            realtimeManager.syncUnreadAndBadges(notifyNewEvents = false)
        }
    }

    fun refreshBadges() {
        viewModelScope.launch {
            realtimeManager.syncUnreadAndBadges(notifyNewEvents = false)
        }
        liveRepository.syncCoreSilently(force = false)
    }

    fun dismissBanner() {
        realtimeManager.dismissBanner()
    }

    fun onAppBackgrounded() {
        if (vault.sessionActive.value) {
            vault.recordBackgroundTimestamp()
        }
    }

    fun onAppResumed() {
        _securityReport.value = SecurityGuard.inspectDevice(context)
        if (!certManager.status.value.bound) return
        if (vault.shouldRequireBiometricUnlock()) {
            _biometricLocked.value = true
        } else if (vault.sessionActive.value) {
            realtimeManager.onNetworkAvailable()
            liveRepository.syncCoreSilently(force = false)
        }
    }

    fun unlockBiometric() {
        vault.markUnlocked()
        _biometricLocked.value = false
        realtimeManager.onNetworkAvailable()
        liveRepository.syncCoreSilently(force = false)
    }

    fun pushDeepLink(route: String?) {
        if (!route.isNullOrBlank()) {
            _deepLinkRoute.value = route
        }
    }

    fun consumeDeepLink() {
        _deepLinkRoute.value = null
    }

    fun logout() {
        realtimeManager.disconnect()
        AdminGuardService.stop(context)
        liveRepository.clearOnLogout()
        vault.clearSession()
        _biometricLocked.value = false
        _loginState.value = LoginUiState()
    }
}

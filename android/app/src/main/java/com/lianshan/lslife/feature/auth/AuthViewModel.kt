package com.qingyuan.lslife.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AuthMode { SmsOneClick, Password }

data class LoginUiState(
    val mode: AuthMode = AuthMode.SmsOneClick,
    val phone: String = "",
    val smsCode: String = "",
    val password: String = "",
    val agreedTerms: Boolean = false,
    val countdown: Int = 0,
    val sendingCode: Boolean = false,
    val loading: Boolean = false,
    val message: String? = null,
    val success: Boolean = false,
)

private val CN_MOBILE_REGEX = Regex("^1[3-9]\\d{9}$")
private val SMS_CODE_REGEX = Regex("^\\d{6}$")

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state

    private var countdownJob: Job? = null

    fun onPhoneChange(v: String) = _state.update { it.copy(phone = v.filter(Char::isDigit).take(11)) }
    fun clearPhone() = _state.update { it.copy(phone = "") }
    fun onSmsCodeChange(v: String) = _state.update { it.copy(smsCode = v.filter(Char::isDigit).take(6)) }
    fun onPasswordChange(v: String) = _state.update { it.copy(password = v.take(64)) }
    fun onAgreedTermsChange(agreed: Boolean) = _state.update { it.copy(agreedTerms = agreed) }
    fun clearMessage() = _state.update { it.copy(message = null) }

    fun switchMode(mode: AuthMode) {
        _state.update {
            it.copy(
                mode = mode,
                smsCode = "",
                password = "",
                message = null,
                success = false,
            )
        }
    }

    fun sendSmsCode() {
        val s = _state.value
        if (s.sendingCode || s.countdown > 0) return
        if (!CN_MOBILE_REGEX.matches(s.phone)) {
            _state.update { it.copy(message = "请输入正确的 11 位中国大陆手机号") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(sendingCode = true, message = null) }
            authRepository.sendSmsCode(s.phone, purpose = "auth")
                .onSuccess {
                    _state.update {
                        it.copy(
                            sendingCode = false,
                            countdown = 60,
                            message = "验证码已发送，请注意查收短信",
                        )
                    }
                    startCountdown()
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            sendingCode = false,
                            message = e.message ?: "验证码发送失败，请稍后重试",
                        )
                    }
                }
        }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (_state.value.countdown > 0) {
                delay(1000L)
                _state.update { it.copy(countdown = (it.countdown - 1).coerceAtLeast(0)) }
            }
        }
    }

    fun submit() {
        val s = _state.value
        if (s.loading) return
        if (!s.agreedTerms) {
            _state.update { it.copy(message = "请先阅读并勾选同意《用户协议与隐私政策》") }
            return
        }
        if (!CN_MOBILE_REGEX.matches(s.phone)) {
            _state.update { it.copy(message = "请输入正确的 11 位中国大陆手机号") }
            return
        }

        if (s.mode == AuthMode.SmsOneClick) {
            if (!SMS_CODE_REGEX.matches(s.smsCode)) {
                _state.update { it.copy(message = "请输入 6 位短信验证码") }
                return
            }
            viewModelScope.launch {
                _state.update { it.copy(loading = true, message = null) }
                authRepository.smsLogin(s.phone, s.smsCode)
                    .onSuccess { _state.update { it.copy(loading = false, success = true) } }
                    .onFailure { e ->
                        _state.update { it.copy(loading = false, message = e.message ?: "登录失败，请检查验证码") }
                    }
            }
        } else {
            if (s.password.isBlank()) {
                _state.update { it.copy(message = "请输入登录密码") }
                return
            }
            viewModelScope.launch {
                _state.update { it.copy(loading = true, message = null) }
                authRepository.login(s.phone, s.password)
                    .onSuccess { _state.update { it.copy(loading = false, success = true) } }
                    .onFailure { e ->
                        _state.update { it.copy(loading = false, message = e.message ?: "手机号或密码错误") }
                    }
            }
        }
    }
}

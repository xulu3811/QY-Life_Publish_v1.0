package com.qingyuan.lslife.core.data

import android.content.Context
import com.qingyuan.lslife.core.database.ImDao
import com.qingyuan.lslife.core.model.LoginResult
import com.qingyuan.lslife.core.model.User
import com.qingyuan.lslife.core.network.ApiService
import com.qingyuan.lslife.core.network.LoginRequest
import com.qingyuan.lslife.core.network.RealNameRequest
import com.qingyuan.lslife.core.network.RealtimeClient
import com.qingyuan.lslife.core.network.RegisterRequest
import com.qingyuan.lslife.core.network.safeCall
import com.qingyuan.lslife.core.network.safeCallNullable
import com.qingyuan.lslife.core.network.ResetPasswordRequest
import com.qingyuan.lslife.core.network.SendEmailCodeRequest
import com.qingyuan.lslife.core.network.SendSmsCodeRequest
import com.qingyuan.lslife.core.network.SmsLoginRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val api: ApiService,
    private val tokenStore: TokenStore,
    private val realtimeClient: RealtimeClient,
    private val imDao: ImDao,
    @ApplicationContext private val context: Context,
) {
    val isLoggedIn: Flow<Boolean> = tokenStore.tokenFlow.map { !it.isNullOrBlank() }
    val sessionExpiredEvents = tokenStore.sessionExpiredEvents

    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    fun cachedMe(): User? = _currentUser.value

    suspend fun sendSmsCode(phone: String, purpose: String = "auth"): Result<kotlinx.serialization.json.JsonElement?> =
        safeCallNullable { api.sendSmsCode(SendSmsCodeRequest(phone, purpose)) }

    suspend fun smsLogin(phone: String, code: String): Result<LoginResult> =
        safeCall { api.smsLogin(SmsLoginRequest(phone, code)) }
            .onSuccess {
                tokenStore.saveSession(it.token, it.refreshToken)
                _currentUser.value = it.user
            }

    suspend fun register(phone: String, email: String, password: String, nickname: String? = null): Result<LoginResult> =
        safeCall { api.register(RegisterRequest(phone, email, password, nickname)) }
            .onSuccess {
                tokenStore.saveSession(it.token, it.refreshToken)
                _currentUser.value = it.user
            }

    suspend fun sendEmailCode(email: String): Result<kotlinx.serialization.json.JsonElement?> =
        safeCallNullable { api.sendEmailCode(SendEmailCodeRequest(email)) }

    suspend fun resetPassword(email: String, code: String, newPassword: String): Result<kotlinx.serialization.json.JsonElement?> =
        safeCallNullable { api.resetPassword(ResetPasswordRequest(email, code, newPassword)) }

    suspend fun login(phone: String, password: String): Result<LoginResult> =
        safeCall { api.login(LoginRequest(phone, password)) }
            .onSuccess {
                tokenStore.saveSession(it.token, it.refreshToken)
                _currentUser.value = it.user
            }

    suspend fun changePassword(oldPassword: String, newPassword: String): Result<kotlinx.serialization.json.JsonElement?> =
        safeCallNullable { api.changePassword(com.qingyuan.lslife.core.network.ChangePasswordRequest(oldPassword, newPassword)) }
            .onSuccess { el ->
                val obj = el as? kotlinx.serialization.json.JsonObject
                val newToken = obj?.get("token")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                if (!newToken.isNullOrBlank()) {
                    tokenStore.save(newToken)
                }
            }

    suspend fun me(): Result<User> = safeCall { api.me() }.onSuccess { _currentUser.value = it }

    suspend fun performOcr(imageUrl: String): Result<com.qingyuan.lslife.core.network.OcrResponse> =
        safeCall { api.performOcr(com.qingyuan.lslife.core.network.OcrRequest(imageUrl)) }

    suspend fun realName(name: String, idCard: String, idCardFrontImage: String?, idCardBackImage: String?): Result<User> =
        safeCall { api.realName(RealNameRequest(name, idCard, idCardFrontImage, idCardBackImage)) }

    suspend fun updateProfile(nickname: String?, avatar: String?): Result<User> =
        safeCall { api.updateProfile(com.qingyuan.lslife.core.model.ProfileUpdateRequest(nickname, avatar)) }

    suspend fun logout() {
        // 商业隐私合规：退出登录立即断开 WebSocket、清空 Token、清空本地 Room 聊天记录与首页缓存，杜绝跨账号串读
        try {
            realtimeClient.disconnect()
        } catch (_: Exception) {}
        _currentUser.value = null
        tokenStore.clear()
        try {
            imDao.clearMessages()
            imDao.clearConversations()
            context.getSharedPreferences("home_cache", Context.MODE_PRIVATE).edit().clear().apply()
            context.getSharedPreferences("publish_local_draft", Context.MODE_PRIVATE).edit().clear().apply()
        } catch (_: Exception) {}
    }
}

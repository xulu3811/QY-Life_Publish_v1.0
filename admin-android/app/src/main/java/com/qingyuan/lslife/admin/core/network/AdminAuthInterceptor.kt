package com.qingyuan.lslife.admin.core.network

import android.content.Context
import android.os.Build
import com.qingyuan.lslife.admin.BuildConfig
import com.qingyuan.lslife.admin.core.security.SecureVault
import com.qingyuan.lslife.admin.core.security.SecurityGuard
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionEventBus @Inject constructor() {
    private val _sessionExpired = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val sessionExpired: SharedFlow<String> = _sessionExpired.asSharedFlow()

    fun emitExpired(reason: String) {
        _sessionExpired.tryEmit(reason)
    }
}

@Singleton
class AdminAuthInterceptor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: SecureVault,
    private val sessionBus: SessionEventBus,
) : Interceptor {

    private val deviceId: String by lazy { SecurityGuard.anonymousDeviceFingerprint(context) }

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val reqBuilder = original.newBuilder()
            .header("User-Agent", "QYAdminAndroid/${BuildConfig.VERSION_NAME}")
            .header("X-Device-Id", deviceId)
            .header("X-Admin-Device-Manufacturer", Build.MANUFACTURER ?: "")
            .header("X-Admin-Device-Brand", Build.BRAND ?: "")
            .header("X-Admin-Device-Model", Build.MODEL ?: "")
            .header("Accept", "application/json")

        val token = vault.cachedToken
        if (!token.isNullOrBlank() && original.header("Authorization") == null) {
            reqBuilder.header("Authorization", "Bearer $token")
        }

        val response = chain.proceed(reqBuilder.build())
        val isLoginCall = original.url.encodedPath.endsWith("/admin/login")
        if (response.code == 401 && !isLoginCall && !token.isNullOrBlank()) {
            vault.clearSession()
            sessionBus.emitExpired("管理员会话已过期或被吊销，请重新完成双因子登录")
        }
        return response
    }
}

package com.qingyuan.lslife.core.network

import android.content.Context
import com.qingyuan.lslife.BuildConfig
import com.qingyuan.lslife.core.data.TokenStore
import com.qingyuan.lslife.core.utils.DeviceFingerprintUtil
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 自动为请求附加 Bearer Token 与设备指纹，并内置 401 静默续签（30 天 RefreshToken）与会话失效自动登出闭环：
 * 1. 同步获取 Token，杜绝冷启动竞态；
 * 2. AccessToken（2 小时）过期返回 401 时，自动持 30 天 RefreshToken 静默调用 /api/auth/refresh 换新并无感重试原请求；
 * 3. 若无 RefreshToken 或 RefreshToken 已失效/被吊销，立即清空本地过期凭证并触发自动回退登录页，彻底杜绝“假登录僵尸态”。
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val tokenStore: TokenStore,
    @ApplicationContext private val context: Context,
) : Interceptor {

    private val refreshLock = Any()

    // 独立精简客户端，仅用于执行 /api/auth/refresh 避免拦截器递归
    private val refreshClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val token = tokenStore.getAccessTokenBlocking()
        val deviceId = DeviceFingerprintUtil.getDeviceId(context)
        val deviceRisk = DeviceFingerprintUtil.getDeviceRisk()

        val authedRequest = originalRequest.newBuilder()
            .header("X-Device-Id", deviceId)
            .header("X-Device-Risk", deviceRisk)
            .apply {
                if (!token.isNullOrBlank()) {
                    header("Authorization", "Bearer $token")
                }
            }
            .build()

        val response = chain.proceed(authedRequest)
        val path = originalRequest.url.encodedPath
        val isAuthEndpoint =
            path.endsWith("/auth/login") ||
                path.endsWith("/auth/register") ||
                path.endsWith("/auth/refresh")

        if (response.code != 401 || isAuthEndpoint || token.isNullOrBlank()) {
            return response
        }

        // 遇到 401：尝试单飞锁静默续签 AccessToken
        val refreshedToken = tryRefreshAccessToken(failedToken = token, deviceId = deviceId)
        if (!refreshedToken.isNullOrBlank()) {
            response.close()
            val retriedRequest = originalRequest.newBuilder()
                .header("X-Device-Id", deviceId)
                .header("X-Device-Risk", deviceRisk)
                .header("Authorization", "Bearer $refreshedToken")
                .build()
            return chain.proceed(retriedRequest)
        }

        // 无法续签（如旧版未存 refreshToken 或凭证已过期/被踢出）：立即清理失效 Token 并引导重新登录
        tokenStore.clearBlocking()
        tokenStore.emitSessionExpired("登录状态已过期，请重新登录")
        return response
    }

    private fun tryRefreshAccessToken(failedToken: String, deviceId: String): String? {
        synchronized(refreshLock) {
            val latest = tokenStore.getAccessTokenBlocking()
            if (!latest.isNullOrBlank() && latest != failedToken) {
                return latest
            }

            val refreshToken = tokenStore.getRefreshTokenBlocking()
            if (refreshToken.isNullOrBlank()) {
                return null
            }

            return runCatching {
                val payload = JSONObject().put("refreshToken", refreshToken).toString()
                val req = Request.Builder()
                    .url("${BuildConfig.API_BASE_URL}auth/refresh")
                    .header("X-Device-Id", deviceId)
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                refreshClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string() ?: return@use null
                    val dataObj = JSONObject(raw).optJSONObject("data") ?: return@use null
                    val newToken = dataObj.optString("token").ifBlank { dataObj.optString("accessToken") }
                    if (newToken.isNotBlank()) {
                        tokenStore.updateAccessTokenBlocking(newToken)
                        newToken
                    } else {
                        null
                    }
                }
            }.getOrNull()
        }
    }
}

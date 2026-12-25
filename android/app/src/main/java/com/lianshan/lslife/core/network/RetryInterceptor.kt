package com.qingyuan.lslife.core.network

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject

/**
 * 弱网自动重试拦截器（商业安全标准：仅对幂等 GET / HEAD 请求重试，绝不对 POST/PUT/DELETE 重复提交）。
 */
class RetryInterceptor @Inject constructor() : Interceptor {
    private val maxRetries = 2
    private val baseDelayMs = 1000L

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val isIdempotent = request.method.equals("GET", ignoreCase = true) ||
            request.method.equals("HEAD", ignoreCase = true)

        if (!isIdempotent) {
            return chain.proceed(request)
        }

        var error: IOException? = null
        var retryCount = 0

        while (retryCount <= maxRetries) {
            try {
                return chain.proceed(request)
            } catch (e: IOException) {
                error = e
                retryCount++
                if (retryCount <= maxRetries) {
                    try {
                        Thread.sleep(baseDelayMs * (1L shl (retryCount - 1)))
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw e
                    }
                }
            }
        }

        throw error ?: IOException("Unknown network error")
    }
}

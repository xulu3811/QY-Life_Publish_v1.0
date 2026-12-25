package com.qingyuan.lslife.admin.di

import android.content.Context
import coil.ImageLoader
import coil.request.CachePolicy
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.qingyuan.lslife.admin.BuildConfig
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.network.AdminAuthInterceptor
import com.qingyuan.lslife.admin.core.security.AdminClientCertManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.CertificatePinner
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @OptIn(ExperimentalSerializationApi::class)
    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(
        authInterceptor: AdminAuthInterceptor,
        certManager: AdminClientCertManager,
    ): OkHttpClient {
        // 双层 SPKI 公钥钉扎（根 CA + 叶证书）+ mTLS 专属设备客户端证书 + 禁用系统 HTTP 代理
        val pinner = CertificatePinner.Builder()
            .add(BuildConfig.PIN_HOST, BuildConfig.PIN_CA_SHA256)
            .add(BuildConfig.PIN_HOST, BuildConfig.PIN_LEAF_SHA256)
            .build()

        val trustManager = certManager.createCaTrustManager()
        val sslContext = certManager.createSslContext(trustManager)

        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
        }

        return OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .certificatePinner(pinner)
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .addInterceptor(authInterceptor)
            .addInterceptor(logging)
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun provideAdminApiService(retrofit: Retrofit): AdminApiService =
        retrofit.create(AdminApiService::class.java)

    /**
     * 隐私零落盘图片加载器：
     * 强制禁用磁盘缓存 (CachePolicy.DISABLED)，确保实名身份证/营业执照原图仅存于内存、阅后即焚。
     */
    @Provides
    @Singleton
    fun provideSecureImageLoader(
        @ApplicationContext context: Context,
        client: OkHttpClient,
    ): ImageLoader =
        ImageLoader.Builder(context)
            .okHttpClient(client)
            .diskCachePolicy(CachePolicy.DISABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .crossfade(true)
            .build()
}

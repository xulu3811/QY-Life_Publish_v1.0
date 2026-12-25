package com.qingyuan.lslife.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qingyuan.lslife.core.model.NotificationMode
import com.qingyuan.lslife.core.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "ls_session")

@Singleton
class TokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val tokenKey = stringPreferencesKey("token")
    private val refreshTokenKey = stringPreferencesKey("refresh_token")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val notificationModeKey = stringPreferencesKey("notification_mode")
    private val keepAliveKey = booleanPreferencesKey("keep_alive_im")

    @Volatile
    var cachedToken: String? = null
        private set

    @Volatile
    var cachedRefreshToken: String? = null
        private set

    @Volatile
    private var hydrated: Boolean = false

    private val _sessionExpiredEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val sessionExpiredEvents: SharedFlow<String> = _sessionExpiredEvents.asSharedFlow()

    init {
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch {
            context.dataStore.data.collect { prefs ->
                cachedToken = prefs[tokenKey]
                cachedRefreshToken = prefs[refreshTokenKey]
                hydrated = true
            }
        }
    }

    val tokenFlow: Flow<String?> = context.dataStore.data.map { it[tokenKey] }
    val themeModeFlow: Flow<ThemeMode> = context.dataStore.data.map {
        ThemeMode.fromStorage(it[themeModeKey])
    }
    val notificationModeFlow: Flow<NotificationMode> = context.dataStore.data.map {
        NotificationMode.fromStorage(it[notificationModeKey])
    }
    val keepAliveFlow: Flow<Boolean> = context.dataStore.data.map {
        it[keepAliveKey] ?: true
    }

    suspend fun current(): String? = tokenFlow.first()

    /** 供 OkHttp 同步读取，彻底消除 App 冷启动 DataStore 异步未加载导致的无 Token 竞态 */
    fun getAccessTokenBlocking(): String? {
        if (!hydrated) {
            runBlocking {
                val prefs = context.dataStore.data.first()
                cachedToken = prefs[tokenKey]
                cachedRefreshToken = prefs[refreshTokenKey]
                hydrated = true
            }
        }
        return cachedToken
    }

    fun getRefreshTokenBlocking(): String? {
        if (!hydrated) {
            getAccessTokenBlocking()
        }
        return cachedRefreshToken
    }

    suspend fun save(token: String) {
        cachedToken = token
        hydrated = true
        context.dataStore.edit { it[tokenKey] = token }
    }

    suspend fun saveSession(accessToken: String, refreshToken: String?) {
        cachedToken = accessToken
        if (!refreshToken.isNullOrBlank()) {
            cachedRefreshToken = refreshToken
        }
        hydrated = true
        context.dataStore.edit { prefs ->
            prefs[tokenKey] = accessToken
            if (!refreshToken.isNullOrBlank()) {
                prefs[refreshTokenKey] = refreshToken
            }
        }
    }

    fun updateAccessTokenBlocking(accessToken: String) {
        cachedToken = accessToken
        hydrated = true
        runBlocking {
            context.dataStore.edit { it[tokenKey] = accessToken }
        }
    }

    suspend fun clear() {
        cachedToken = null
        cachedRefreshToken = null
        hydrated = true
        context.dataStore.edit {
            it.remove(tokenKey)
            it.remove(refreshTokenKey)
        }
    }

    fun clearBlocking() {
        cachedToken = null
        cachedRefreshToken = null
        hydrated = true
        runBlocking {
            context.dataStore.edit {
                it.remove(tokenKey)
                it.remove(refreshTokenKey)
            }
        }
    }

    fun emitSessionExpired(reason: String) {
        _sessionExpiredEvents.tryEmit(reason)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[themeModeKey] = mode.storageValue }
    }

    suspend fun setNotificationMode(mode: NotificationMode) {
        context.dataStore.edit { it[notificationModeKey] = mode.storageValue }
    }

    suspend fun setKeepAlive(enabled: Boolean) {
        context.dataStore.edit { it[keepAliveKey] = enabled }
    }
}

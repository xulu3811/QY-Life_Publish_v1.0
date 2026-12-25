package com.qingyuan.lslife.admin.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.qingyuan.lslife.admin.core.model.AdminProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 硬件级安全凭据保险箱：
 * 利用 AndroidKeyStore (TEE/SE) 生成不可导出的 256 位 AES-GCM 主密钥，
 * 对 Admin JWT 与管理员会话信息做强加密落盘，彻底杜绝明文 Token 泄露。
 */
@Singleton
class SecureVault @Inject constructor(
    @ApplicationContext context: Context,
    private val json: Json,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    var cachedToken: String? = null
        private set

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive.asStateFlow()

    private val _profile = MutableStateFlow<AdminProfile?>(null)
    val profile: StateFlow<AdminProfile?> = _profile.asStateFlow()

    private val _globalFlagSecure = MutableStateFlow(false)
    val globalFlagSecure: StateFlow<Boolean> = _globalFlagSecure.asStateFlow()

    private val _biometricTimeoutMinutes = MutableStateFlow(5)
    val biometricTimeoutMinutes: StateFlow<Int> = _biometricTimeoutMinutes.asStateFlow()

    private val _guardEnabled = MutableStateFlow(true)
    val guardEnabled: StateFlow<Boolean> = _guardEnabled.asStateFlow()

    private val _notifyOps = MutableStateFlow(true)
    val notifyOps: StateFlow<Boolean> = _notifyOps.asStateFlow()

    private val _notifyPayments = MutableStateFlow(true)
    val notifyPayments: StateFlow<Boolean> = _notifyPayments.asStateFlow()

    private val _notifyAudits = MutableStateFlow(true)
    val notifyAudits: StateFlow<Boolean> = _notifyAudits.asStateFlow()

    init {
        cachedToken = decryptValue(prefs.getString(KEY_TOKEN_ENC, null))
        _sessionActive.value = !cachedToken.isNullOrBlank()
        decryptValue(prefs.getString(KEY_PROFILE_ENC, null))?.let { raw ->
            runCatching { json.decodeFromString<AdminProfile>(raw) }.getOrNull()?.let {
                _profile.value = it
            }
        }
        _globalFlagSecure.value = prefs.getBoolean(KEY_GLOBAL_FLAG_SECURE, false)
        _biometricTimeoutMinutes.value = prefs.getInt(KEY_BIOMETRIC_TIMEOUT_MIN, 5)
        _guardEnabled.value = prefs.getBoolean(KEY_GUARD_ENABLED, true)
        _notifyOps.value = prefs.getBoolean(KEY_NOTIFY_OPS, true)
        _notifyPayments.value = prefs.getBoolean(KEY_NOTIFY_PAYMENTS, true)
        _notifyAudits.value = prefs.getBoolean(KEY_NOTIFY_AUDITS, true)
    }

    fun saveSession(token: String, admin: AdminProfile) {
        cachedToken = token
        _profile.value = admin
        _sessionActive.value = true
        prefs.edit()
            .putString(KEY_TOKEN_ENC, encryptValue(token))
            .putString(KEY_PROFILE_ENC, encryptValue(json.encodeToString(admin)))
            .apply()
    }

    fun updateToken(token: String) {
        cachedToken = token
        _sessionActive.value = token.isNotBlank()
        prefs.edit().putString(KEY_TOKEN_ENC, encryptValue(token)).apply()
    }

    fun updateProfile(admin: AdminProfile) {
        _profile.value = admin
        prefs.edit().putString(KEY_PROFILE_ENC, encryptValue(json.encodeToString(admin))).apply()
    }

    fun clearSession() {
        cachedToken = null
        _profile.value = null
        _sessionActive.value = false
        prefs.edit()
            .remove(KEY_TOKEN_ENC)
            .remove(KEY_PROFILE_ENC)
            .remove(KEY_LAST_BACKGROUND_MS)
            .apply()
    }

    fun getLastEventSeq(): Long = prefs.getLong(KEY_LAST_EVENT_SEQ, 0L)

    fun setLastEventSeq(seq: Long) {
        if (seq > getLastEventSeq()) {
            prefs.edit().putLong(KEY_LAST_EVENT_SEQ, seq).apply()
        }
    }

    fun recordBackgroundTimestamp(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_BACKGROUND_MS, nowMs).apply()
    }

    fun shouldRequireBiometricUnlock(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (cachedToken.isNullOrBlank()) return false
        val timeoutMin = _biometricTimeoutMinutes.value
        if (timeoutMin < 0) return false
        val lastBg = prefs.getLong(KEY_LAST_BACKGROUND_MS, 0L)
        if (lastBg == 0L) return false
        return (nowMs - lastBg) >= timeoutMin * 60_000L
    }

    fun markUnlocked() {
        prefs.edit().remove(KEY_LAST_BACKGROUND_MS).apply()
    }

    fun setGlobalFlagSecure(enabled: Boolean) {
        _globalFlagSecure.value = enabled
        prefs.edit().putBoolean(KEY_GLOBAL_FLAG_SECURE, enabled).apply()
    }

    fun setBiometricTimeoutMinutes(minutes: Int) {
        _biometricTimeoutMinutes.value = minutes
        prefs.edit().putInt(KEY_BIOMETRIC_TIMEOUT_MIN, minutes).apply()
    }

    fun setGuardEnabled(enabled: Boolean) {
        _guardEnabled.value = enabled
        prefs.edit().putBoolean(KEY_GUARD_ENABLED, enabled).apply()
    }

    fun setNotifyOps(enabled: Boolean) {
        _notifyOps.value = enabled
        prefs.edit().putBoolean(KEY_NOTIFY_OPS, enabled).apply()
    }

    fun setNotifyPayments(enabled: Boolean) {
        _notifyPayments.value = enabled
        prefs.edit().putBoolean(KEY_NOTIFY_PAYMENTS, enabled).apply()
    }

    fun setNotifyAudits(enabled: Boolean) {
        _notifyAudits.value = enabled
        prefs.edit().putBoolean(KEY_NOTIFY_AUDITS, enabled).apply()
    }

    fun saveClientCertP12(base64P12: String, password: String) {
        prefs.edit()
            .putString(KEY_CLIENT_CERT_P12_ENC, encryptValue(base64P12))
            .putString(KEY_CLIENT_CERT_PW_ENC, encryptValue(password))
            .remove(KEY_CLIENT_CERT_ALIAS_ENC)
            .apply()
    }

    fun loadClientCertP12(): Pair<String, String>? {
        val p12 = decryptValue(prefs.getString(KEY_CLIENT_CERT_P12_ENC, null))
        val pw = decryptValue(prefs.getString(KEY_CLIENT_CERT_PW_ENC, null))
        if (p12.isNullOrBlank() || pw == null) return null
        return p12 to pw
    }

    fun saveKeyChainAlias(alias: String) {
        prefs.edit()
            .putString(KEY_CLIENT_CERT_ALIAS_ENC, encryptValue(alias))
            .remove(KEY_CLIENT_CERT_P12_ENC)
            .remove(KEY_CLIENT_CERT_PW_ENC)
            .apply()
    }

    fun loadKeyChainAlias(): String? =
        decryptValue(prefs.getString(KEY_CLIENT_CERT_ALIAS_ENC, null))?.takeIf { it.isNotBlank() }

    fun clearClientCert() {
        prefs.edit()
            .remove(KEY_CLIENT_CERT_P12_ENC)
            .remove(KEY_CLIENT_CERT_PW_ENC)
            .remove(KEY_CLIENT_CERT_ALIAS_ENC)
            .apply()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encryptValue(plaintext: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptValue(encoded: String?): String? {
        if (encoded.isNullOrBlank()) return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "qy_admin_vault_master_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "qy_admin_secure_vault"
        private const val KEY_TOKEN_ENC = "token_enc"
        private const val KEY_PROFILE_ENC = "profile_enc"
        private const val KEY_LAST_EVENT_SEQ = "last_event_seq"
        private const val KEY_LAST_BACKGROUND_MS = "last_bg_ms"
        private const val KEY_GLOBAL_FLAG_SECURE = "global_flag_secure"
        private const val KEY_BIOMETRIC_TIMEOUT_MIN = "biometric_timeout_min"
        private const val KEY_GUARD_ENABLED = "guard_enabled"
        private const val KEY_NOTIFY_OPS = "notify_ops"
        private const val KEY_NOTIFY_PAYMENTS = "notify_payments"
        private const val KEY_NOTIFY_AUDITS = "notify_audits"
        private const val KEY_CLIENT_CERT_P12_ENC = "client_cert_p12_enc"
        private const val KEY_CLIENT_CERT_PW_ENC = "client_cert_pw_enc"
        private const val KEY_CLIENT_CERT_ALIAS_ENC = "client_cert_alias_enc"
    }
}

package com.qingyuan.lslife.admin.core.security

import android.content.Context
import android.os.Build
import android.security.KeyChain
import android.util.Base64
import com.qingyuan.lslife.admin.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

enum class ClientCertSource {
    NONE,
    PKCS12_VAULT,
    ANDROID_KEYCHAIN,
}

data class ClientCertStatus(
    val bound: Boolean = false,
    val source: ClientCertSource = ClientCertSource.NONE,
    val deviceLabel: String = "",
    val certCn: String = "",
    val fingerprintShort: String = "",
    val currentHardware: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
)

/**
 * 运营台三终端 mTLS 硬件客户端证书管理器：
 * 1. 支持 App 内一键导入 .p12（经 AndroidKeyStore AES-256-GCM 加密存储）或从系统 KeyChain 选择；
 * 2. 绑定前强制核验证书 CN 与当前运行手机硬件（三星 SM-S926U1 / OPPO Find X8）一致性，严禁跨设备盗用；
 * 3. 提供动态 X509ExtendedKeyManager，绑定/更换证书后无需重启 App 即可立即生效。
 */
@Singleton
class AdminClientCertManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: SecureVault,
) {
    private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _status = MutableStateFlow(ClientCertStatus())
    val status: StateFlow<ClientCertStatus> = _status.asStateFlow()

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    @Volatile
    private var activePrivateKey: PrivateKey? = null

    @Volatile
    private var activeCertChain: Array<X509Certificate>? = null

    @Volatile
    private var boundKeyChainAlias: String? = null

    @Volatile
    private var activeSslContext: SSLContext? = null

    init {
        bgScope.launch {
            try {
                restoreFromVault()
            } finally {
                _initialized.value = true
            }
        }
    }

    private fun restoreFromVault() {
        val p12Pair = vault.loadClientCertP12()
        if (p12Pair != null) {
            runCatching {
                val bytes = Base64.decode(p12Pair.first, Base64.NO_WRAP)
                loadP12Internal(bytes, p12Pair.second)
            }.onSuccess { loaded ->
                val hwCheck = verifyCertMatchesCurrentDevice(loaded.chain[0])
                if (hwCheck.isSuccess) {
                    activePrivateKey = loaded.privateKey
                    activeCertChain = loaded.chain
                    boundKeyChainAlias = null
                    _status.value = buildStatus(
                        cert = loaded.chain[0],
                        deviceLabel = hwCheck.getOrThrow(),
                        source = ClientCertSource.PKCS12_VAULT,
                    )
                } else {
                    clearBoundCert()
                }
            }
            return
        }

        val alias = vault.loadKeyChainAlias()
        if (!alias.isNullOrBlank()) {
            boundKeyChainAlias = alias
            runCatching {
                val pk = KeyChain.getPrivateKey(context, alias)
                val chain = KeyChain.getCertificateChain(context, alias)
                if (pk != null && !chain.isNullOrEmpty()) {
                    val hwCheck = verifyCertMatchesCurrentDevice(chain[0])
                    if (hwCheck.isSuccess) {
                        activePrivateKey = pk
                        activeCertChain = chain
                        _status.value = buildStatus(
                            cert = chain[0],
                            deviceLabel = hwCheck.getOrThrow(),
                            source = ClientCertSource.ANDROID_KEYCHAIN,
                        )
                    } else {
                        clearBoundCert()
                    }
                }
            }
        }
    }

    suspend fun importP12(p12Bytes: ByteArray, password: String): Result<ClientCertStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val loaded = loadP12Internal(p12Bytes, password)
                val deviceLabel = verifyCertMatchesCurrentDevice(loaded.chain[0]).getOrThrow()
                val encoded = Base64.encodeToString(p12Bytes, Base64.NO_WRAP)
                vault.saveClientCertP12(encoded, password)
                activePrivateKey = loaded.privateKey
                activeCertChain = loaded.chain
                boundKeyChainAlias = null
                invalidateTlsSessions()
                val nextStatus = buildStatus(
                    cert = loaded.chain[0],
                    deviceLabel = deviceLabel,
                    source = ClientCertSource.PKCS12_VAULT,
                )
                _status.value = nextStatus
                nextStatus
            }
        }

    suspend fun bindKeyChainAlias(alias: String): Result<ClientCertStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pk = KeyChain.getPrivateKey(context, alias)
                    ?: throw IllegalStateException("无法从系统 KeyChain 读取私钥，请确认证书已正确安装")
                val chain = KeyChain.getCertificateChain(context, alias)
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalStateException("无法从系统 KeyChain 读取证书链")
                val deviceLabel = verifyCertMatchesCurrentDevice(chain[0]).getOrThrow()
                vault.saveKeyChainAlias(alias)
                activePrivateKey = pk
                activeCertChain = chain
                boundKeyChainAlias = alias
                invalidateTlsSessions()
                val nextStatus = buildStatus(
                    cert = chain[0],
                    deviceLabel = deviceLabel,
                    source = ClientCertSource.ANDROID_KEYCHAIN,
                )
                _status.value = nextStatus
                nextStatus
            }
        }

    fun clearBoundCert() {
        vault.clearClientCert()
        activePrivateKey = null
        activeCertChain = null
        boundKeyChainAlias = null
        invalidateTlsSessions()
        _status.value = ClientCertStatus()
    }

    fun invalidateTlsSessions() {
        runCatching {
            val ctx = activeSslContext?.clientSessionContext ?: return
            val ids = ctx.ids
            while (ids.hasMoreElements()) {
                val id = ids.nextElement()
                ctx.getSession(id)?.invalidate()
            }
        }
    }

    fun createCaTrustManager(): X509TrustManager {
        val cf = CertificateFactory.getInstance("X.509")
        val caCert = context.resources.openRawResource(R.raw.qylife_ca).use { input ->
            cf.generateCertificate(input)
        }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("qylife_ca", caCert)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(trustStore)
        }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    fun createSslContext(trustManager: X509TrustManager): SSLContext {
        val keyManager = createDynamicKeyManager()
        return SSLContext.getInstance("TLS").apply {
            init(arrayOf(keyManager), arrayOf(trustManager), SecureRandom())
            activeSslContext = this
        }
    }

    private fun ensureKeyLoadedOnBackground(): Pair<PrivateKey, Array<X509Certificate>>? {
        val pk = activePrivateKey
        val chain = activeCertChain
        if (pk != null && !chain.isNullOrEmpty()) return pk to chain

        val alias = boundKeyChainAlias ?: return null
        return runCatching {
            val loadedPk = KeyChain.getPrivateKey(context, alias)
            val loadedChain = KeyChain.getCertificateChain(context, alias)
            if (loadedPk != null && !loadedChain.isNullOrEmpty()) {
                activePrivateKey = loadedPk
                activeCertChain = loadedChain
                loadedPk to loadedChain
            } else {
                null
            }
        }.getOrNull()
    }

    private fun createDynamicKeyManager(): X509ExtendedKeyManager = object : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? {
            return if (ensureKeyLoadedOnBackground() != null) arrayOf(ACTIVE_ALIAS) else null
        }

        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            socket: Socket?,
        ): String? {
            return if (ensureKeyLoadedOnBackground() != null) ACTIVE_ALIAS else null
        }

        override fun chooseEngineClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            engine: SSLEngine?,
        ): String? {
            return if (ensureKeyLoadedOnBackground() != null) ACTIVE_ALIAS else null
        }

        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

        override fun chooseServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            socket: Socket?,
        ): String? = null

        override fun getCertificateChain(alias: String?): Array<X509Certificate>? {
            if (alias != ACTIVE_ALIAS) return null
            return ensureKeyLoadedOnBackground()?.second
        }

        override fun getPrivateKey(alias: String?): PrivateKey? {
            if (alias != ACTIVE_ALIAS) return null
            return ensureKeyLoadedOnBackground()?.first
        }
    }

    private data class LoadedP12(
        val privateKey: PrivateKey,
        val chain: Array<X509Certificate>,
    )

    private fun loadP12Internal(p12Bytes: ByteArray, password: String): LoadedP12 {
        val ks = KeyStore.getInstance("PKCS12")
        val pwdChars = password.toCharArray()
        ByteArrayInputStream(p12Bytes).use { input ->
            ks.load(input, pwdChars)
        }
        val aliases = ks.aliases()
        while (aliases.hasMoreElements()) {
            val alias = aliases.nextElement()
            if (ks.isKeyEntry(alias)) {
                val key = ks.getKey(alias, pwdChars) as? PrivateKey ?: continue
                val certs = ks.getCertificateChain(alias)
                    ?.mapNotNull { it as? X509Certificate }
                    ?.toTypedArray()
                    ?.takeIf { it.isNotEmpty() }
                    ?: continue
                return LoadedP12(key, certs)
            }
        }
        throw IllegalArgumentException("证书文件内未找到有效的客户端私钥或密码不正确")
    }

    private fun extractCommonName(cert: X509Certificate): String {
        val dn = cert.subjectX500Principal?.name.orEmpty()
        val match = Regex("(?i)(?:^|,)\\s*CN=([^,]+)").find(dn)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun sha1Hex(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(cert.encoded)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun buildStatus(
        cert: X509Certificate,
        deviceLabel: String,
        source: ClientCertSource,
    ): ClientCertStatus {
        val fp = sha1Hex(cert)
        val fpShort = if (fp.length >= 14) "${fp.take(8)}…${fp.takeLast(6)}" else fp
        return ClientCertStatus(
            bound = true,
            source = source,
            deviceLabel = deviceLabel,
            certCn = extractCommonName(cert),
            fingerprintShort = fpShort,
            currentHardware = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        )
    }

    private fun verifyCertMatchesCurrentDevice(cert: X509Certificate): Result<String> {
        val cn = extractCommonName(cert)
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().trim()
        val currentDesc = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        return when (cn) {
            "qy-admin-pc-seth" -> Result.failure(
                IllegalStateException("该证书为电脑端 Seth 专属证书，禁止在手机端导入使用")
            )
            "qy-admin-phone-s24plus" -> {
                val isSamsung = manufacturer.contains("samsung") || brand.contains("samsung")
                val isS24Plus = model.equals("SM-S926U1", ignoreCase = true)
                if (isSamsung && isS24Plus) {
                    Result.success("三星 Galaxy S24+ (SM-S926U1)")
                } else {
                    Result.failure(
                        IllegalStateException("硬件不匹配：该证书仅授权三星 Galaxy S24+ (SM-S926U1)，当前终端为 $currentDesc")
                    )
                }
            }
            "qy-admin-phone-findx8" -> {
                val isOppo = manufacturer.contains("oppo") || brand.contains("oppo")
                if (isOppo) {
                    Result.success("OPPO Find X8 ($model)")
                } else {
                    Result.failure(
                        IllegalStateException("硬件不匹配：该证书仅授权 OPPO Find X8，当前终端为 $currentDesc")
                    )
                }
            }
            else -> Result.failure(
                IllegalStateException("未受信任的证书主体（CN=$cn），请使用清远运营台专属设备证书")
            )
        }
    }

    companion object {
        private const val ACTIVE_ALIAS = "qy_admin_active_mtls"
    }
}

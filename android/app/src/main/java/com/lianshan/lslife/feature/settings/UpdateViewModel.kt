package com.qingyuan.lslife.feature.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.BuildConfig
import com.qingyuan.lslife.core.model.AppVersionInfo
import com.qingyuan.lslife.core.network.ApiService
import com.qingyuan.lslife.core.network.RealtimeClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject

private const val PREFS_NAME = "ota_prefs"
private const val KEY_LAST_DIALOG_SHOWN_AT = "last_dialog_shown_at"
private const val TWENTY_FOUR_HOURS_MS = 24L * 60L * 60L * 1000L
private const val PUBLIC_BROWSER_DOWNLOAD_PAGE = "https://43.163.203.127/download"

/**
 * 商业级应用内安全 OTA 升级 ViewModel：
 * 1. 使用应用内置 OkHttpClient（原生信任钉扎根 CA @raw/qylife_ca）流式下载 APK，彻底解决系统 DownloadManager 无法信任私有 IP CA 导致的 0% 失败；
 * 2. 边下载边计算 SHA-256 摘要并实时上报进度与字节数，下载完毕自动校验完整性；
 * 3. Android 8+ 自动检测「允许安装未知应用」权限，未授权时精准引导前往本应用授权页，返回后自动拉起系统安装器弹窗；
 * 4. 任何网络异常均提供精确中文报错、一键重试及浏览器免证书告警备用下载页。
 */
@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val apiService: ApiService,
    private val realtimeClient: RealtimeClient,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    /** 独立流式下载客户端：不挂载鉴权/日志体拦截器，避免 18MB 安装包缓冲或泄露令牌；原生共享进程 network_security_config（信任 @raw/qylife_ca） */
    private val otaHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _updateInfo = MutableStateFlow<AppVersionInfo?>(null)
    val updateInfo: StateFlow<AppVersionInfo?> = _updateInfo.asStateFlow()

    /** 下载进度 0..100，-1 表示未开始或失败 */
    private val _downloadProgress = MutableStateFlow(-1)
    val downloadProgress: StateFlow<Int> = _downloadProgress.asStateFlow()

    private val _downloadedBytes = MutableStateFlow(0L)
    val downloadedBytes: StateFlow<Long> = _downloadedBytes.asStateFlow()

    private val _totalBytes = MutableStateFlow(0L)
    val totalBytes: StateFlow<Long> = _totalBytes.asStateFlow()

    private val _isDownloading = MutableStateFlow(false)
    val isDownloading: StateFlow<Boolean> = _isDownloading.asStateFlow()

    private val _downloadedApkUri = MutableStateFlow<Uri?>(null)
    val downloadedApkUri: StateFlow<Uri?> = _downloadedApkUri.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /** 当用户点击安装但尚未开启本应用「安装未知应用」权限时置 true，返回应用后自动继续拉起安装 */
    private val _pendingInstallAfterPermission = MutableStateFlow(false)
    val pendingInstallAfterPermission: StateFlow<Boolean> = _pendingInstallAfterPermission.asStateFlow()

    /** 手动检查更新状态与反馈消息（用于「关于清远同城 -> 检查更新」） */
    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private val _manualCheckMessage = MutableStateFlow<String?>(null)
    val manualCheckMessage: StateFlow<String?> = _manualCheckMessage.asStateFlow()

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            realtimeClient.events.collect { text ->
                try {
                    val obj = Json.parseToJsonElement(text).jsonObject
                    val eventType = obj["event"]?.jsonPrimitive?.content ?: obj["type"]?.jsonPrimitive?.content
                    if (eventType == "APP_UPDATE_AVAILABLE") {
                        checkForUpdate(ignoreCooldown = true)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun checkForUpdate(ignoreCooldown: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val response = apiService.getLatestAppVersion()
                val serverVersion = response.data ?: return@launch
                if (serverVersion.versionCode <= BuildConfig.VERSION_CODE) return@launch

                if (!ignoreCooldown && !serverVersion.isForced) {
                    val lastShownAt = prefs.getLong(KEY_LAST_DIALOG_SHOWN_AT, 0L)
                    if (System.currentTimeMillis() - lastShownAt < TWENTY_FOUR_HOURS_MS) return@launch
                }

                if (_updateInfo.value?.versionCode != serverVersion.versionCode) {
                    _errorMessage.value = null
                    _downloadProgress.value = -1
                    _downloadedBytes.value = 0L
                    _downloadedApkUri.value = null
                    _pendingInstallAfterPermission.value = false
                }
                _updateInfo.value = serverVersion
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** 手动检查更新（用于「设置与隐私 -> 关于清远同城 -> 检查更新」）：忽略 24 小时冷却并明确反馈已是最新或拉起更新弹窗 */
    fun checkForUpdateManually() {
        if (_isCheckingUpdate.value) return
        _isCheckingUpdate.value = true
        _manualCheckMessage.value = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val response = apiService.getLatestAppVersion()
                val serverVersion = response.data
                if (serverVersion == null || serverVersion.versionCode <= BuildConfig.VERSION_CODE) {
                    _manualCheckMessage.value = "当前已是最新版本 v${BuildConfig.VERSION_NAME}"
                    return@launch
                }
                if (_updateInfo.value?.versionCode != serverVersion.versionCode) {
                    _errorMessage.value = null
                    _downloadProgress.value = -1
                    _downloadedBytes.value = 0L
                    _downloadedApkUri.value = null
                    _pendingInstallAfterPermission.value = false
                }
                _updateInfo.value = serverVersion
            } catch (e: Exception) {
                e.printStackTrace()
                _manualCheckMessage.value = "检查更新失败，请检查网络连接后重试"
            } finally {
                _isCheckingUpdate.value = false
            }
        }
    }

    fun clearManualCheckMessage() {
        _manualCheckMessage.value = null
    }

    fun dismissUpdate() {
        downloadJob?.cancel()
        _isDownloading.value = false
        _downloadProgress.value = -1
        _downloadedBytes.value = 0L
        _errorMessage.value = null
        _downloadedApkUri.value = null
        _pendingInstallAfterPermission.value = false
        prefs.edit().putLong(KEY_LAST_DIALOG_SHOWN_AT, System.currentTimeMillis()).apply()
        _updateInfo.value = null
    }

    /** 使用 OkHttpClient 直接流式下载 APK 并进行 SHA-256 校验（原生兼容私有根 CA + 大文件无超时中断） */
    fun startDownload(downloadUrl: String, versionName: String) {
        if (_isDownloading.value) return
        val resolvedUrl = resolveDirectApkUrl(downloadUrl, versionName)
        if (!resolvedUrl.startsWith("https://", ignoreCase = true) &&
            !resolvedUrl.startsWith("http://", ignoreCase = true)
        ) {
            _errorMessage.value = "无效的下载地址"
            _downloadProgress.value = -1
            return
        }

        val expectedSha256 = _updateInfo.value?.sha256?.trim()?.lowercase()
        val expectedFileSize = _updateInfo.value?.fileSize ?: 0L

        _errorMessage.value = null
        _downloadedApkUri.value = null
        _isDownloading.value = true
        _downloadProgress.value = 0
        _downloadedBytes.value = 0L
        _totalBytes.value = expectedFileSize

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch(Dispatchers.IO) {
            var tempFile: File? = null
            try {
                val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
                // 零残留：清理旧版本临时安装包
                otaDir.listFiles()?.forEach { runCatching { it.delete() } }

                val destFile = File(otaDir, "QingyuanLife-v$versionName.apk")
                tempFile = File(otaDir, "QingyuanLife-v$versionName.apk.part")

                val request = Request.Builder()
                    .url(resolvedUrl)
                    .get()
                    .build()

                otaHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("服务器响应异常 (HTTP ${response.code})")
                    }
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (contentType.contains("text/html")) {
                        throw IllegalStateException("下载地址返回了网页而非安装包，请点击下方「浏览器打开官方页」更新")
                    }
                    val body = response.body ?: throw IllegalStateException("安装包数据流为空")
                    val total = body.contentLength().takeIf { it > 0L } ?: expectedFileSize
                    _totalBytes.value = total

                    val digest = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    var lastEmitAt = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buf)
                                if (read == -1) break
                                output.write(buf, 0, read)
                                digest.update(buf, 0, read)
                                copied += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmitAt >= 120L || (total > 0L && copied >= total)) {
                                    lastEmitAt = now
                                    _downloadedBytes.value = copied
                                    if (total > 0L) {
                                        _downloadProgress.value = ((copied * 100L) / total).toInt().coerceIn(0, 99)
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    if (copied < 100 * 1024L) {
                        throw IllegalStateException("下载文件不完整，请重试")
                    }

                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!expectedSha256.isNullOrBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                        throw IllegalStateException("安装包 SHA-256 安全校验未通过，请重试")
                    }

                    if (destFile.exists()) destFile.delete()
                    if (!tempFile.renameTo(destFile)) {
                        tempFile.copyTo(destFile, overwrite = true)
                        tempFile.delete()
                    }

                    val apkUri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        destFile,
                    )
                    _downloadedBytes.value = copied
                    _totalBytes.value = copied
                    _downloadProgress.value = 100
                    _isDownloading.value = false
                    _downloadedApkUri.value = apkUri
                    prefs.edit().putLong(KEY_LAST_DIALOG_SHOWN_AT, System.currentTimeMillis()).apply()
                }
            } catch (e: CancellationException) {
                runCatching { tempFile?.delete() }
                _isDownloading.value = false
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                runCatching { tempFile?.delete() }
                _isDownloading.value = false
                _downloadProgress.value = -1
                _errorMessage.value = e.message?.takeIf { it.isNotBlank() } ?: "下载失败，请检查网络后重试"
            }
        }
    }

    /** 兼容服务端相对路径、明文同源地址或 /download 落地页，统一规范为直连 HTTPS APK 二进制流地址 */
    private fun resolveDirectApkUrl(rawUrl: String, versionName: String): String {
        val base = BuildConfig.API_BASE_URL.trimEnd('/').removeSuffix("/api")
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("/apks/", ignoreCase = true) && trimmed.endsWith(".apk", ignoreCase = true)) {
            return "$base$trimmed"
        }
        if (trimmed.endsWith(".apk", ignoreCase = true)) {
            val baseHost = Uri.parse(base).host
            val rawUri = Uri.parse(trimmed)
            if (rawUri.scheme.equals("http", ignoreCase = true) &&
                !baseHost.isNullOrBlank() &&
                rawUri.host.equals(baseHost, ignoreCase = true)
            ) {
                return trimmed.replaceFirst("http://", "https://", ignoreCase = true)
            }
            return trimmed
        }
        return "$base/apks/QY_life_v$versionName.apk"
    }

    fun needsInstallPermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
    }

    /** 触发安装：若 Android 8+ 尚未开启本应用「允许安装未知应用」，自动跳转本应用授权设置页并标记返回后自动安装 */
    fun triggerInstallOrRequestPermission(apkUri: Uri) {
        if (needsInstallPermission()) {
            _pendingInstallAfterPermission.value = true
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                e.printStackTrace()
                _errorMessage.value = "请在系统设置中允许「清远同城」安装应用，或点击下方用浏览器更新"
            }
            return
        }
        _pendingInstallAfterPermission.value = false
        launchSystemInstaller(apkUri)
    }

    /** 从系统授权页返回前台时自动检测权限并立即拉起系统安装弹窗 */
    fun resumePendingInstallIfPermitted() {
        val uri = _downloadedApkUri.value ?: return
        if (_pendingInstallAfterPermission.value && !needsInstallPermission()) {
            _pendingInstallAfterPermission.value = false
            launchSystemInstaller(uri)
        }
    }

    private fun launchSystemInstaller(apkUri: Uri) {
        try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
        } catch (e: Exception) {
            e.printStackTrace()
            _errorMessage.value = "拉起系统安装器失败，请点击下方「浏览器打开官方页」更新"
        }
    }

    /** 备用方案：直接打开 HTTPS 官方下载指引页（云服务器已封锁 80 端口，统一走 443 加密通道） */
    fun openOfficialDownloadPageInBrowser() {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PUBLIC_BROWSER_DOWNLOAD_PAGE)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

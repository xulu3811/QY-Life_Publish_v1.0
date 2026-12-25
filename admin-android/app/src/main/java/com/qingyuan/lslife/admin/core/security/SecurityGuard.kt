package com.qingyuan.lslife.admin.core.security

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Debug
import android.provider.Settings
import android.view.WindowManager
import java.io.File
import java.security.MessageDigest

data class DeviceSecurityReport(
    val isRooted: Boolean,
    val isDebuggerAttached: Boolean,
    val isDebuggableBuild: Boolean,
    val isEmulatorLikely: Boolean,
    val findings: List<String>,
) {
    val isClean: Boolean get() = !isRooted && !isDebuggerAttached
}

object SecurityGuard {

    private val suBinaryPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/su/bin/su",
        "/system/app/Superuser.apk",
        "/sbin/.magisk",
    )

    fun inspectDevice(context: Context): DeviceSecurityReport {
        val findings = mutableListOf<String>()

        val hasSu = suBinaryPaths.any { runCatching { File(it).exists() }.getOrDefault(false) }
        val hasTestKeys = Build.TAGS?.contains("test-keys") == true
        val isRooted = hasSu || hasTestKeys
        if (hasSu) findings += "检测到提权二进制（su/Magisk）"
        if (hasTestKeys) findings += "系统签名包含 test-keys 特征"

        val isDebugger = Debug.isDebuggerConnected() || Debug.waitingForDebugger()
        if (isDebugger) findings += "检测到活跃调试器挂载"

        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) findings += "当前为 Debug 调试构建"

        val fp = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val isEmulator = fp.contains("generic") || fp.contains("emulator") || model.contains("sdk_gphone") || model.contains("emulator")
        if (isEmulator) findings += "检测到模拟器运行环境"

        return DeviceSecurityReport(
            isRooted = isRooted,
            isDebuggerAttached = isDebugger,
            isDebuggableBuild = isDebuggable,
            isEmulatorLikely = isEmulator,
            findings = findings,
        )
    }

    fun applyFlagSecure(activity: Activity?, enabled: Boolean) {
        val window = activity?.window ?: return
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun anonymousDeviceFingerprint(context: Context): String {
        val raw = "${Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"}|${Build.MANUFACTURER}|${Build.MODEL}|qy_admin"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}

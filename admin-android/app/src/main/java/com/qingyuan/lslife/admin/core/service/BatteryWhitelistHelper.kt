package com.qingyuan.lslife.admin.core.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

object BatteryWhitelistHelper {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }

    fun openNotificationSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun vendorKeepAliveHint(): String {
        val brand = Build.MANUFACTURER.lowercase()
        return when {
            brand.contains("xiaomi") || brand.contains("redmi") ->
                "小米/红米：请在「应用设置 → 省电策略」设为「无限制」，并开启「自启动」"
            brand.contains("huawei") || brand.contains("honor") ->
                "华为/荣耀：请在「应用启动管理」关闭自动管理，手动开启「允许自启动/后台活动」"
            brand.contains("oppo") || brand.contains("realme") || brand.contains("oneplus") ->
                "OPPO/一加：请在「耗电管理」开启「允许完全后台行为」与「允许自启动」"
            brand.contains("vivo") || brand.contains("iqoo") ->
                "vivo/iQOO：请在「电池 → 后台耗电管理」选择「允许后台高耗电」并允许自启动"
            else ->
                "建议关闭系统电池优化并允许通知悬浮弹窗，确保锁屏实时接收故障与审批推送"
        }
    }
}

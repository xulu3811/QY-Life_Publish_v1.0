package com.qingyuan.lslife.admin

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.service.AdminFallbackWorker
import dagger.hilt.android.HiltAndroidApp
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class AdminApplication : Application(), ImageLoaderFactory {

    @Inject
    lateinit var secureImageLoader: ImageLoader

    @Inject
    lateinit var liveRepository: AdminLiveRepository

    override fun onCreate() {
        super.onCreate()
        liveRepository.attachProcessLifecycle()
        createNotificationChannels()
        scheduleFallbackHeartbeat()
    }

    override fun newImageLoader(): ImageLoader = secureImageLoader

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val notifySound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val alarmAttr = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .build()

        val msgAttr = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .build()

        // 1. 紧急服务器安全 & 程序服务故障通道（最高优先级弹窗 + 强震动 + 锁屏可见）
        val opsChannel = NotificationChannel(
            CHANNEL_OPS_CRITICAL,
            "紧急服务器与程序故障预警",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "接收服务器入侵、资源过载、PostgreSQL/Redis/PM2/5xx 故障实时报警"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 150, 350, 150, 450)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(alarmSound, alarmAttr)
        }

        // 2. 微信收款待核销高优通道
        val paymentChannel = NotificationChannel(
            CHANNEL_PAYMENT_URGENT,
            "微信收款待核销提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "用户提交微信付款凭证后立即横幅弹窗告知，便于秒级核销开通会员"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 220, 120, 260)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(notifySound, msgAttr)
        }

        // 3. 内容/实名/蓝V/举报待审批通道
        val auditChannel = NotificationChannel(
            CHANNEL_AUDIT_PENDING,
            "待审批事项通知（信息/实名/蓝V/举报）",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "新信息待审、个人实名认证、商家蓝V入驻与违规举报工单弹窗提醒"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 180, 120, 180)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(notifySound, msgAttr)
        }

        // 4. 前台守护哨兵常驻通道（静默低优不打扰）
        val guardChannel = NotificationChannel(
            CHANNEL_GUARD_FOREGROUND,
            "清远运营哨兵后台值守",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持加密 WebSocket 实时告警长连接，防止国产手机后台查杀漏报"
            enableVibration(false)
            setShowBadge(false)
        }

        nm.createNotificationChannels(listOf(opsChannel, paymentChannel, auditChannel, guardChannel))
    }

    private fun scheduleFallbackHeartbeat() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<AdminFallbackWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            AdminFallbackWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        const val CHANNEL_OPS_CRITICAL = "qy_admin_ops_critical_v1"
        const val CHANNEL_PAYMENT_URGENT = "qy_admin_payment_urgent_v1"
        const val CHANNEL_AUDIT_PENDING = "qy_admin_audit_pending_v1"
        const val CHANNEL_GUARD_FOREGROUND = "qy_admin_guard_fg_v1"
    }
}

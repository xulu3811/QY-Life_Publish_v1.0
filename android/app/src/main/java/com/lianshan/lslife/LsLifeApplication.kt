package com.qingyuan.lslife

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.map.Mapper
import com.qingyuan.lslife.ui.components.resolveMediaUrl
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class LsLifeApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                // 全局兜底：将服务端相对路径（/assets/...、/uploads/...）自动映射为完整 HTTPS URL，防止任意页面漏调 resolveMediaUrl 导致空白图
                add(Mapper<String, Uri> { data, _ ->
                    val trimmed = data.trim()
                    if (trimmed.startsWith("/assets/") || trimmed.startsWith("/uploads/")) {
                        resolveMediaUrl(trimmed)?.let { Uri.parse(it) }
                    } else {
                        null
                    }
                })
            }
            .crossfade(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            
            // 清理旧渠道，确保新渠道配置（高优横幅弹窗+系统提示音+震动）全量生效
            try {
                notificationManager.deleteNotificationChannel("lslife_im_channel")
                notificationManager.deleteNotificationChannel("lslife_im_channel_v2")
                notificationManager.deleteNotificationChannel("lslife_im_channel_v3")
                notificationManager.deleteNotificationChannel("lslife_im_channel_v4")
            } catch (e: Exception) {
                e.printStackTrace()
            }

            // 1. 即时通信高优横幅弹窗通知渠道 (必须为 IMPORTANCE_HIGH 才能弹窗横幅与亮屏)
            val imChannel = NotificationChannel(
                CHANNEL_ID_IM,
                "即时通信新消息提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "接收同城买家、商家及业务订单的实时聊天弹窗与横幅提示"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 200, 250)
                enableLights(true)
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                val soundUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                val audioAttributes = android.media.AudioAttributes.Builder()
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .build()
                setSound(soundUri, audioAttributes)
            }
            
            // 2. 前台保活守护服务长驻通知渠道
            val fgChannel = NotificationChannel(
                CHANNEL_ID_FOREGROUND,
                "即时通信后台守护服务",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持即时通信长连接在应用挂起或后台时的持续运作，防止漏回商机"
                enableVibration(false)
                setShowBadge(false)
            }
            
            notificationManager.createNotificationChannels(listOf(imChannel, fgChannel))
        }
    }

    companion object {
        const val CHANNEL_ID_IM = "lslife_im_channel_v5"
        const val CHANNEL_ID_FOREGROUND = "lslife_foreground_service"
    }
}

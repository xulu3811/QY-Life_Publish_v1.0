package com.qingyuan.lslife.core.service

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.qingyuan.lslife.LsLifeApplication
import com.qingyuan.lslife.MainActivity
import com.qingyuan.lslife.R
import com.qingyuan.lslife.core.data.IncomingChatAlert
import com.qingyuan.lslife.core.data.TokenStore
import com.qingyuan.lslife.core.model.NotificationMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 商业级 IM 通知弹窗与铃声协调中心：
 * - 前台态（用户不在当前聊天窗口内）：由顶部应用内悬浮卡片展示，并由本调度器统一播放清脆提示音与震动，同时写入静默通知栏留底（杜绝双响）；
 * - 后台/锁屏态：发射 Android IMPORTANCE_HIGH + MessagingStyle 系统横幅弹窗、系统提示铃声与震动，点击直达对应私聊会话。
 */
@Singleton
class ImNotificationDispatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tokenStore: TokenStore,
) {
    @Volatile
    private var lastAlertTimeMs = 0L

    fun isAppInForeground(): Boolean {
        return try {
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        } catch (_: Exception) {
            false
        }
    }

    /** 收到新私聊消息时统一分派系统通知或前台提示音（返回 true 表示当前处于前台，需展示应用内悬浮弹窗） */
    suspend fun dispatchIncomingChat(alert: IncomingChatAlert): Boolean {
        val now = System.currentTimeMillis()
        val shouldPlayFeedback = (now - lastAlertTimeMs) >= 900L
        if (shouldPlayFeedback) {
            lastAlertTimeMs = now
        }

        val mode = runCatching { tokenStore.notificationModeFlow.first() }.getOrDefault(NotificationMode.RINGTONE)
        val foreground = isAppInForeground()

        if (foreground) {
            if (shouldPlayFeedback) {
                playInAppAlertSoundAndVibrate(mode)
            }
            // 前台同时写入静默系统通知（不重复响铃/不抢焦点），方便用户稍后从通知栏回看
            postSystemChatNotification(alert = alert, mode = NotificationMode.SILENT, silentCompanion = true)
            return true
        } else {
            // 后台 / 锁屏：由高优通知渠道原生触发顶部横幅弹窗（Heads-Up）+ 铃声 + 震动
            postSystemChatNotification(alert = alert, mode = mode, silentCompanion = false)
            if (shouldPlayFeedback && mode != NotificationMode.SILENT) {
                // 部分国产 ROM 对自建渠道默认关闭震动，后台补发一次轻震动兜底
                vibrateOnce(mode == NotificationMode.VIBRATE)
            }
            return false
        }
    }

    /** 播放前台铃声与震动（供聊天新消息与支付确认弹窗复用） */
    fun playInAppAlertSoundAndVibrate(mode: NotificationMode) {
        when (mode) {
            NotificationMode.RINGTONE -> {
                playNotificationChime()
                vibrateOnce(strong = false)
            }
            NotificationMode.VIBRATE -> {
                vibrateOnce(strong = true)
            }
            NotificationMode.SILENT -> Unit
        }
    }

    private fun playNotificationChime() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
            if (uri != null) {
                val ringtone = RingtoneManager.getRingtone(context, uri)
                if (ringtone != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        ringtone.audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    }
                    ringtone.play()
                    return
                }
            }
        } catch (_: Exception) {
            // Fall through to ToneGenerator
        }
        // 设备未设置默认通知铃声时的系统蜂鸣音兜底
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { tone.release() }
            }, 400L)
        } catch (_: Exception) {
        }
    }

    private fun vibrateOnce(strong: Boolean) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (strong) {
                    VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 180), -1)
                } else {
                    VibrationEffect.createOneShot(140, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(if (strong) 260L else 140L)
            }
        } catch (_: Exception) {
        }
    }

    private fun postSystemChatNotification(
        alert: IncomingChatAlert,
        mode: NotificationMode,
        silentCompanion: Boolean,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return
            }
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("navigate_to_chat_session_id", alert.sessionId)
            putExtra("navigate_to_chat_sender_id", alert.senderId)
            putExtra("navigate_to_chat_sender_name", alert.senderName)
        }
        val requestCode = alert.sessionId.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val senderPerson = Person.Builder()
            .setKey(alert.senderId)
            .setName(alert.senderName)
            .build()

        val style = NotificationCompat.MessagingStyle(senderPerson)
            .addMessage(alert.previewText, alert.createdAt, senderPerson)

        val builder = NotificationCompat.Builder(context, LsLifeApplication.CHANNEL_ID_IM)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(alert.senderName)
            .setContentText(alert.previewText)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(silentCompanion)
            .setSilent(silentCompanion || mode == NotificationMode.SILENT)
            .setContentIntent(pendingIntent)

        if (!silentCompanion) {
            builder.setPriority(NotificationCompat.PRIORITY_HIGH)
            if (mode == NotificationMode.RINGTONE) {
                val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                builder.setDefaults(NotificationCompat.DEFAULT_ALL)
                if (soundUri != null) builder.setSound(soundUri)
            } else if (mode == NotificationMode.VIBRATE) {
                builder.setVibrate(longArrayOf(0, 220, 140, 220))
            }
        } else {
            builder.setPriority(NotificationCompat.PRIORITY_DEFAULT)
        }

        try {
            NotificationManagerCompat.from(context).notify(
                if (alert.sessionId.isNotBlank()) alert.sessionId.hashCode() else 10087,
                builder.build(),
            )
        } catch (_: Exception) {
        }
    }

    /** 进入某聊天会话时自动清除该会话的系统通知栏残留 */
    fun cancelSessionNotification(sessionId: String) {
        if (sessionId.isBlank() || sessionId == "new") return
        try {
            NotificationManagerCompat.from(context).cancel(sessionId.hashCode())
        } catch (_: Exception) {
        }
    }
}

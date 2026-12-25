package com.qingyuan.lslife.admin.core.realtime

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.qingyuan.lslife.admin.AdminApplication
import com.qingyuan.lslife.admin.MainActivity
import com.qingyuan.lslife.admin.R
import com.qingyuan.lslife.admin.core.model.AdminRealtimeEvent
import com.qingyuan.lslife.admin.core.security.SecureVault
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AdminNotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: SecureVault,
) {
    fun notifyEvent(event: AdminRealtimeEvent) {
        when (event.channel) {
            "OPS_CRITICAL" -> if (!vault.notifyOps.value) return
            "PAYMENT_URGENT" -> if (!vault.notifyPayments.value) return
            else -> if (!vault.notifyAudits.value) return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val channelId = when (event.channel) {
            "OPS_CRITICAL" -> AdminApplication.CHANNEL_OPS_CRITICAL
            "PAYMENT_URGENT" -> AdminApplication.CHANNEL_PAYMENT_URGENT
            else -> AdminApplication.CHANNEL_AUDIT_PENDING
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_ROUTE, event.route)
            putExtra(EXTRA_TARGET_ID, event.targetId ?: "")
        }

        val notifId = (event.id.ifBlank { "${event.type}_${event.seq}" }).hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isOps = event.channel == "OPS_CRITICAL"
        val soundUri = if (isOps && event.severity == "CRITICAL") {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }

        val prefix = when (event.channel) {
            "OPS_CRITICAL" -> if (event.severity == "CRITICAL") "[严重故障] " else "[运维预警] "
            "PAYMENT_URGENT" -> "[收款待核销] "
            else -> "[待审批] "
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_shield)
            .setContentTitle(prefix + event.title)
            .setContentText(event.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(if (isOps) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(soundUri)
            .setVibrate(
                if (isOps) longArrayOf(0, 350, 150, 350, 150, 450)
                else longArrayOf(0, 220, 120, 220)
            )
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    companion object {
        const val EXTRA_NAV_ROUTE = "extra_admin_nav_route"
        const val EXTRA_TARGET_ID = "extra_admin_target_id"
    }
}

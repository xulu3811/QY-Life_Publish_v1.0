package com.qingyuan.lslife.admin.core.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.qingyuan.lslife.admin.AdminApplication
import com.qingyuan.lslife.admin.MainActivity
import com.qingyuan.lslife.admin.R
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.realtime.AdminRealtimeManager
import com.qingyuan.lslife.admin.core.security.SecureVault
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 清远运营哨兵后台常驻守护服务：
 * - Android 14+ 合规前台服务通知，实时动态展示 WSS 在线状态与待办/预警计数；
 * - 托管一次性票据加密 WSS 长连接；
 * - 监听 5G/Wi-Fi 网络切换，0 秒重连并后台预热全量数据快照，打开 App 秒看实时动态。
 */
@AndroidEntryPoint
class AdminGuardService : Service() {

    @Inject lateinit var realtimeManager: AdminRealtimeManager
    @Inject lateinit var liveRepository: AdminLiveRepository
    @Inject lateinit var vault: SecureVault

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        registerNetworkCallback()
        serviceScope.launch {
            vault.guardEnabled.collect { enabled ->
                if (!enabled || vault.cachedToken.isNullOrBlank()) {
                    realtimeManager.disconnect()
                    stopSelf()
                }
            }
        }
        // 实时刷新前台守护通知摘要，确保哨兵运行态肉眼可见
        serviceScope.launch {
            combine(
                realtimeManager.connected,
                realtimeManager.pendingCounts,
                realtimeManager.opsAlertCount,
            ) { connected, pending, alerts ->
                Triple(connected, pending.total, alerts)
            }.collect { (connected, pendingTotal, alerts) ->
                updateForegroundNotification(connected, pendingTotal, alerts)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        if (!vault.guardEnabled.value || vault.cachedToken.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        realtimeManager.connectIfLoggedIn()
        liveRepository.warmUpAllSilently()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(connected: Boolean, pendingTotal: Int, opsAlerts: Int): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val statusPrefix = if (connected) "WSS 实时在线" else "哨兵重连中"
        val summaryText = "$statusPrefix · 待审批 $pendingTotal 项 · 运维预警 $opsAlerts 项"

        return NotificationCompat.Builder(this, AdminApplication.CHANNEL_GUARD_FOREGROUND)
            .setSmallIcon(R.drawable.ic_notification_shield)
            .setContentTitle("清远运营哨兵 · 实时值守中")
            .setContentText(summaryText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
    }

    private fun startForegroundNotification() {
        val notification = buildNotification(
            connected = realtimeManager.connected.value,
            pendingTotal = realtimeManager.pendingCounts.value.total,
            opsAlerts = realtimeManager.opsAlertCount.value,
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    FOREGROUND_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                )
            } else {
                startForeground(FOREGROUND_ID, notification)
            }
        }
    }

    private fun updateForegroundNotification(connected: Boolean, pendingTotal: Int, opsAlerts: Int) {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(FOREGROUND_ID, buildNotification(connected, pendingTotal, opsAlerts))
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    realtimeManager.onNetworkAvailable()
                    liveRepository.syncCoreSilently(force = false)
                }
            }
            cm.registerNetworkCallback(req, networkCallback!!)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        runCatching {
            networkCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    companion object {
        private const val FOREGROUND_ID = 20086

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, AdminGuardService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, AdminGuardService::class.java))
            }
        }
    }
}

package com.qingyuan.lslife.core.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.qingyuan.lslife.LsLifeApplication
import com.qingyuan.lslife.MainActivity
import com.qingyuan.lslife.R
import com.qingyuan.lslife.core.data.ImRepository
import com.qingyuan.lslife.core.data.TokenStore
import com.qingyuan.lslife.core.network.RealtimeClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 即时通信后台保活守护服务：
 * 1. 挂载低打扰常驻前台通知，提升系统进程存活优先级，保障锁屏/后台可秒收 WebSocket 消息弹窗与铃声；
 * 2. 监听 4G/5G/Wi-Fi 网络切换，断网恢复瞬间唤醒 WebSocket 重连并同步会话增量；
 * 3. 消息系统通知与前台横幅由 ImRepository + ImNotificationDispatcher 统一去重调度，彻底杜绝漏弹或双响。
 */
@AndroidEntryPoint
class LsLifeImService : Service() {

    @Inject lateinit var imRepository: ImRepository
    @Inject lateinit var realtimeClient: RealtimeClient
    @Inject lateinit var tokenStore: TokenStore

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        imRepository.initRepository()

        serviceScope.launch {
            if (!tokenStore.keepAliveFlow.first()) {
                stopSelf()
                return@launch
            }
            registerNetworkListener()

            tokenStore.keepAliveFlow.collect { keepAlive ->
                if (!keepAlive) {
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundServiceNotification()
        serviceScope.launch {
            if (!tokenStore.keepAliveFlow.first()) {
                stopForegroundCompat()
                stopSelf()
                return@launch
            }
            realtimeClient.ensureConnected()
            imRepository.syncConversationsQuietly()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundServiceNotification() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(this, LsLifeApplication.CHANNEL_ID_FOREGROUND)
            .setContentTitle("清远同城 · 即时消息守护中")
            .setContentText("保持加密私聊长连接，新消息即时弹窗响铃提醒")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    FOREGROUND_NOTIFICATION_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING,
                )
            } else {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun registerNetworkListener() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    super.onAvailable(network)
                    serviceScope.launch {
                        realtimeClient.ensureConnected()
                        imRepository.syncConversationsQuietly()
                    }
                }
            }
            cm.registerNetworkCallback(request, networkCallback!!)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        stopForegroundCompat()
        try {
            networkCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val FOREGROUND_NOTIFICATION_ID = 10086

        fun start(context: Context) {
            try {
                val intent = Intent(context, LsLifeImService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, LsLifeImService::class.java)
                context.stopService(intent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

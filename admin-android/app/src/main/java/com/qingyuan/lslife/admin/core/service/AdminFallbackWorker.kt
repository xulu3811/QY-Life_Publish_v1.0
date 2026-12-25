package com.qingyuan.lslife.admin.core.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.realtime.AdminRealtimeManager
import com.qingyuan.lslife.admin.core.security.SecureVault
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * WorkManager 15 分钟兜底巡检：
 * 即使手机进入深度 Doze 或厂商强杀后台服务，也能定期差量补拉未读待审批事件与运维故障并重新拉起哨兵。
 */
class AdminFallbackWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun secureVault(): SecureVault
        fun realtimeManager(): AdminRealtimeManager
        fun liveRepository(): AdminLiveRepository
    }

    override suspend fun doWork(): Result {
        val ep = EntryPointAccessors.fromApplication(applicationContext, WorkerEntryPoint::class.java)
        val vault = ep.secureVault()
        if (vault.cachedToken.isNullOrBlank()) return Result.success()

        return runCatching {
            val rt = ep.realtimeManager()
            rt.syncUnreadAndBadges(notifyNewEvents = true)
            ep.liveRepository().syncCoreSilently(force = true)
            if (vault.guardEnabled.value && !rt.connected.value) {
                AdminGuardService.start(applicationContext)
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "qy_admin_fallback_heartbeat"
    }
}

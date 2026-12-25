package com.qingyuan.lslife.admin.core.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.qingyuan.lslife.admin.core.security.SecureVault
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

class AdminBootReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun secureVault(): SecureVault
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val ep = EntryPointAccessors.fromApplication(context.applicationContext, ReceiverEntryPoint::class.java)
            val vault = ep.secureVault()
            if (vault.guardEnabled.value && !vault.cachedToken.isNullOrBlank()) {
                AdminGuardService.start(context.applicationContext)
            }
        }
    }
}

package com.qingyuan.lslife.admin

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.admin.core.realtime.AdminNotificationHelper
import com.qingyuan.lslife.admin.core.security.SecureVault
import com.qingyuan.lslife.admin.core.security.SecurityGuard
import com.qingyuan.lslife.admin.ui.AdminApp
import com.qingyuan.lslife.admin.ui.AdminSessionViewModel
import com.qingyuan.lslife.admin.ui.components.LocalSensitiveWindowController
import com.qingyuan.lslife.admin.ui.components.SensitiveWindowController
import com.qingyuan.lslife.admin.ui.theme.QYAdminTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 继承 FragmentActivity 以原生支撑 androidx.biometric.BiometricPrompt 生物识别锁与高危二次核验。
 */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var vault: SecureVault
    private val sessionViewModel: AdminSessionViewModel by viewModels()

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 用户授权通知后立即支持 Android 13+ 顶栏横幅弹窗 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        handleDeepLinkIntent(intent)

        setContent {
            val globalFlagSecure by vault.globalFlagSecure.collectAsStateWithLifecycle()
            var sensitiveOverlayCount by remember { mutableIntStateOf(0) }

            LaunchedEffect(globalFlagSecure, sensitiveOverlayCount) {
                SecurityGuard.applyFlagSecure(this@MainActivity, globalFlagSecure || sensitiveOverlayCount > 0)
            }

            val controller = remember {
                SensitiveWindowController(
                    onAcquire = { sensitiveOverlayCount += 1 },
                    onRelease = { sensitiveOverlayCount = (sensitiveOverlayCount - 1).coerceAtLeast(0) }
                )
            }

            CompositionLocalProvider(LocalSensitiveWindowController provides controller) {
                QYAdminTheme {
                    AdminApp(sessionViewModel = sessionViewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        sessionViewModel.onAppResumed()
    }

    override fun onStop() {
        super.onStop()
        sessionViewModel.onAppBackgrounded()
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val route = intent?.getStringExtra(AdminNotificationHelper.EXTRA_NAV_ROUTE)
        if (!route.isNullOrBlank()) {
            sessionViewModel.pushDeepLink(route)
            intent.removeExtra(AdminNotificationHelper.EXTRA_NAV_ROUTE)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

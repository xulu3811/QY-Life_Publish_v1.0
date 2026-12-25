package com.qingyuan.lslife.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.admin.core.security.BiometricLockManager
import com.qingyuan.lslife.admin.feature.approvals.ApprovalsScreen
import com.qingyuan.lslife.admin.feature.auth.AdminLoginScreen
import com.qingyuan.lslife.admin.feature.dashboard.DashboardScreen
import com.qingyuan.lslife.admin.feature.manage.ManageSubPage
import com.qingyuan.lslife.admin.feature.manage.ManagementScreen
import com.qingyuan.lslife.admin.feature.ops.OpsScreen
import com.qingyuan.lslife.admin.feature.security.SecurityGuardScreen
import com.qingyuan.lslife.admin.ui.components.StatusPill

@Composable
fun AdminApp(
    sessionViewModel: AdminSessionViewModel,
) {
    val scheme = MaterialTheme.colorScheme
    val sessionActive by sessionViewModel.sessionActive.collectAsStateWithLifecycle()
    val profile by sessionViewModel.profile.collectAsStateWithLifecycle()
    val loginState by sessionViewModel.loginState.collectAsStateWithLifecycle()
    val biometricLocked by sessionViewModel.biometricLocked.collectAsStateWithLifecycle()
    val sessionMessage by sessionViewModel.sessionMessage.collectAsStateWithLifecycle()
    val securityReport by sessionViewModel.securityReport.collectAsStateWithLifecycle()
    val clientCertStatus by sessionViewModel.clientCertStatus.collectAsStateWithLifecycle()
    val certInitialized by sessionViewModel.certInitialized.collectAsStateWithLifecycle()
    val certMessage by sessionViewModel.certMessage.collectAsStateWithLifecycle()
    val wsConnected by sessionViewModel.wsConnected.collectAsStateWithLifecycle()
    val pendingCounts by sessionViewModel.pendingCounts.collectAsStateWithLifecycle()
    val opsAlertCount by sessionViewModel.opsAlertCount.collectAsStateWithLifecycle()
    val liveBanner by sessionViewModel.latestBannerEvent.collectAsStateWithLifecycle()
    val deepLinkRoute by sessionViewModel.deepLinkRoute.collectAsStateWithLifecycle()

    if (!certInitialized) {
        Surface(modifier = Modifier.fillMaxSize(), color = scheme.background) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(color = scheme.primary)
                Spacer(modifier = Modifier.height(12.dp))
                Text("正在核验终端硬件证书...", fontSize = 13.sp, color = scheme.onSurfaceVariant)
            }
        }
        return
    }

    if (!sessionActive || !clientCertStatus.bound) {
        AdminLoginScreen(
            state = loginState,
            securityReport = securityReport,
            clientCertStatus = clientCertStatus,
            certMessage = certMessage,
            sessionMessage = sessionMessage,
            hasExistingSession = sessionActive,
            onClearSessionMessage = { sessionViewModel.clearSessionMessage() },
            onClearCertMessage = { sessionViewModel.clearCertMessage() },
            onImportP12 = { uri, pw -> sessionViewModel.importP12Certificate(uri, pw) },
            onBindKeyChainAlias = { alias -> sessionViewModel.bindKeyChainAlias(alias) },
            onClearCert = { sessionViewModel.clearClientCert() },
            onLogin = { u, p, t -> sessionViewModel.submitLogin(u, p, t) },
            onBackToCredentials = { sessionViewModel.resetLoginStep() }
        )
        return
    }

    var currentTab by remember { mutableIntStateOf(0) }
    var approvalSubTab by remember { mutableIntStateOf(0) }
    var approvalRefreshTick by remember { mutableIntStateOf(0) }
    var opsSubTab by remember { mutableIntStateOf(0) }
    var securitySubTab by remember { mutableIntStateOf(0) }
    var manageSubPage by remember { mutableStateOf(ManageSubPage.HUB) }

    fun navigateByRoute(route: String) {
        when {
            route.startsWith("approvals/payments") -> { currentTab = 1; approvalSubTab = 0; approvalRefreshTick += 1 }
            route.startsWith("approvals/posts") -> { currentTab = 1; approvalSubTab = 1; approvalRefreshTick += 1 }
            route.startsWith("approvals/kyc") -> { currentTab = 1; approvalSubTab = 2; approvalRefreshTick += 1 }
            route.startsWith("approvals/merchants") -> { currentTab = 1; approvalSubTab = 3; approvalRefreshTick += 1 }
            route.startsWith("approvals/reports") -> { currentTab = 1; approvalSubTab = 4; approvalRefreshTick += 1 }
            route.startsWith("ops/server") -> { currentTab = 2; opsSubTab = 0 }
            route.startsWith("ops/service") -> { currentTab = 2; opsSubTab = 1 }
            route.startsWith("ops/") -> { currentTab = 2; opsSubTab = 2 }
            route.startsWith("security/optimize") -> { currentTab = 3; securitySubTab = 1 }
            route.startsWith("security/logs") -> { currentTab = 3; securitySubTab = 2 }
            route.startsWith("security/") -> { currentTab = 3; securitySubTab = 0 }
            else -> { currentTab = 0 }
        }
    }

    LaunchedEffect(deepLinkRoute) {
        deepLinkRoute?.let { r ->
            navigateByRoute(r)
            sessionViewModel.consumeDeepLink()
        }
    }

    val titles = listOf("运营驾驶舱", "审批中心", "运维哨兵", "安全卫士", "管控中心")

    val navItemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = scheme.primary,
        selectedTextColor = scheme.primary,
        indicatorColor = scheme.primaryContainer,
        unselectedIconColor = scheme.onSurfaceVariant,
        unselectedTextColor = scheme.onSurfaceVariant,
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = scheme.background,
            topBar = {
                // 紧凑精致单层顶栏：在管控子页直接切换为「返回 + 子页标题」，消除双层顶栏叠加浪费空间
                val inManageSubPage = currentTab == 4 && manageSubPage != ManageSubPage.HUB
                Surface(color = scheme.surface) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .height(46.dp)
                                .padding(horizontal = if (inManageSubPage) 6.dp else 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (inManageSubPage) 2.dp else 8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (inManageSubPage) {
                                    IconButton(
                                        onClick = { manageSubPage = ManageSubPage.HUB },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "返回管控中心",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Text(
                                        text = manageSubPage.title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = scheme.onSurface,
                                        maxLines = 1
                                    )
                                } else {
                                    Text(
                                        text = titles[currentTab],
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        color = scheme.onSurface
                                    )
                                    if (currentTab != 4) {
                                        Text(
                                            text = profile?.username ?: "admin",
                                            fontSize = 11.5.sp,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            StatusPill(
                                text = if (wsConnected) "哨兵在线" else "重连中",
                                containerColor = if (wsConnected) scheme.secondaryContainer else scheme.tertiaryContainer,
                                contentColor = if (wsConnected) scheme.onSecondaryContainer else scheme.onTertiaryContainer,
                                dotColor = if (wsConnected) scheme.secondary else scheme.tertiary,
                                modifier = Modifier.padding(end = if (inManageSubPage) 8.dp else 0.dp)
                            )
                        }
                        HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.7f))
                    }
                }
            },
            bottomBar = {
                Surface(color = scheme.surface) {
                    Column {
                        HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.7f))
                        NavigationBar(
                            containerColor = scheme.surface,
                            tonalElevation = 0.dp,
                            modifier = Modifier.heightIn(min = 64.dp)
                        ) {
                            NavigationBarItem(
                                selected = currentTab == 0,
                                onClick = { currentTab = 0 },
                                colors = navItemColors,
                                icon = { Icon(Icons.Filled.Dashboard, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                label = { Text("驾驶舱", fontSize = 11.sp, fontWeight = if (currentTab == 0) FontWeight.Bold else FontWeight.Normal) }
                            )
                            NavigationBarItem(
                                selected = currentTab == 1,
                                onClick = { currentTab = 1 },
                                colors = navItemColors,
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (pendingCounts.total > 0) {
                                                Badge(containerColor = scheme.error, contentColor = scheme.onError) {
                                                    Text("${pendingCounts.total}")
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, modifier = Modifier.size(21.dp))
                                    }
                                },
                                label = { Text("审批", fontSize = 11.sp, fontWeight = if (currentTab == 1) FontWeight.Bold else FontWeight.Normal) }
                            )
                            NavigationBarItem(
                                selected = currentTab == 2,
                                onClick = { currentTab = 2 },
                                colors = navItemColors,
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (opsAlertCount > 0) {
                                                Badge(containerColor = scheme.error, contentColor = scheme.onError) {
                                                    Text("$opsAlertCount")
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Filled.MonitorHeart, contentDescription = null, modifier = Modifier.size(21.dp))
                                    }
                                },
                                label = { Text("运维", fontSize = 11.sp, fontWeight = if (currentTab == 2) FontWeight.Bold else FontWeight.Normal) }
                            )
                            NavigationBarItem(
                                selected = currentTab == 3,
                                onClick = { currentTab = 3 },
                                colors = navItemColors,
                                icon = { Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                label = { Text("安全卫士", fontSize = 11.sp, fontWeight = if (currentTab == 3) FontWeight.Bold else FontWeight.Normal) }
                            )
                            NavigationBarItem(
                                selected = currentTab == 4,
                                onClick = {
                                    if (currentTab == 4) {
                                        manageSubPage = ManageSubPage.HUB
                                    } else {
                                        currentTab = 4
                                    }
                                },
                                colors = navItemColors,
                                icon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(21.dp)) },
                                label = { Text("管控", fontSize = 11.sp, fontWeight = if (currentTab == 4) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // 前台实时高优推送横幅（收款 / 待审 / 服务器故障）
                liveBanner?.let { ev ->
                    val isDanger = ev.channel == "OPS_CRITICAL" || ev.severity == "CRITICAL"
                    Surface(
                        color = if (isDanger) scheme.errorContainer else scheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = if (isDanger) scheme.error else scheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    ev.title,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = if (isDanger) scheme.onErrorContainer else scheme.onPrimaryContainer
                                )
                                Text(
                                    ev.body,
                                    fontSize = 11.sp,
                                    color = if (isDanger) scheme.onErrorContainer else scheme.onPrimaryContainer,
                                    maxLines = 2
                                )
                            }
                            TextButton(
                                onClick = {
                                    navigateByRoute(ev.route)
                                    sessionViewModel.dismissBanner()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) { Text("处理", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            IconButton(
                                onClick = { sessionViewModel.dismissBanner() },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "关闭", modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        0 -> DashboardScreen(
                            onJumpApproval = { sub ->
                                approvalSubTab = sub
                                currentTab = 1
                            },
                            onJumpOps = { sub ->
                                opsSubTab = sub
                                currentTab = 2
                            },
                            onJumpManage = { subPage ->
                                manageSubPage = subPage
                                currentTab = 4
                            },
                            onJumpRoute = { route -> navigateByRoute(route) },
                            onRefreshBadges = { sessionViewModel.refreshBadges() }
                        )
                        1 -> ApprovalsScreen(
                            selectedSubTab = approvalSubTab,
                            onSubTabChange = { approvalSubTab = it },
                            pendingCounts = pendingCounts,
                            refreshTick = approvalRefreshTick,
                            onRefreshBadges = { sessionViewModel.refreshBadges() }
                        )
                        2 -> OpsScreen(
                            selectedSubTab = opsSubTab,
                            onSubTabChange = { opsSubTab = it },
                            onRefreshBadges = { sessionViewModel.refreshBadges() }
                        )
                        3 -> SecurityGuardScreen(
                            deviceReport = securityReport,
                            selectedSubTab = securitySubTab,
                            onSubTabChange = { securitySubTab = it },
                            onRefreshBadges = { sessionViewModel.refreshBadges() }
                        )
                        4 -> ManagementScreen(
                            profile = profile,
                            securityReport = securityReport,
                            page = manageSubPage,
                            onPageChange = { manageSubPage = it },
                            onLogout = { sessionViewModel.logout() }
                        )
                    }
                }
            }
        }

        // 切后台超时生物识别安全锁屏遮罩
        if (biometricLocked) {
            BiometricLockOverlay(
                onUnlocked = { sessionViewModel.unlockBiometric() },
                onLogout = { sessionViewModel.logout() }
            )
        }
    }
}

@Composable
private fun BiometricLockOverlay(
    onUnlocked: () -> Unit,
    onLogout: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val activity = LocalContext.current as? FragmentActivity
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun triggerAuth() {
        if (activity == null) {
            onUnlocked()
            return
        }
        BiometricLockManager.authenticate(
            activity = activity,
            title = "清远运营台安全锁屏",
            subtitle = "验证手机指纹、面容或锁屏密码继续管理操作",
            onSuccess = onUnlocked,
            onError = { errorMsg = it }
        )
    }

    LaunchedEffect(Unit) {
        triggerAuth()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = scheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Filled.Fingerprint,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text("应用已自动安全锁定", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Text("为防止手机离手期间越权操作，请完成生物识别解锁", fontSize = 13.sp, color = scheme.onSurfaceVariant)
            if (!errorMsg.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(errorMsg ?: "", fontSize = 12.sp, color = scheme.error)
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = { triggerAuth() },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("验证指纹 / 密码解锁")
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onLogout) {
                Text("切换管理员账号重新登录", color = scheme.error)
            }
        }
    }
}

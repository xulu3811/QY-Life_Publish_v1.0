package com.qingyuan.lslife.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.BuildConfig
import com.qingyuan.lslife.core.model.NotificationMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenBindPhone: () -> Unit = {},
    onOpenBindEmail: () -> Unit = {},
    onOpenChangePassword: () -> Unit = {},
    onLoggedOut: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val maskedPhone = state.phone?.let { if (it.length >= 11) "${it.substring(0, 3)}****${it.substring(7)}" else it } ?: "未绑定"
    val maskedEmail = state.email?.let { if (it.indexOf("@") > 1) "${it.substring(0, 2)}***${it.substring(it.indexOf("@"))}" else it } ?: "未设置"
    var confirmClear by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffect(state.loggedOut) {
        if (state.loggedOut) onLoggedOut()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val scheme = MaterialTheme.colorScheme
    Scaffold(
        containerColor = scheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            "设置与隐私",
                            fontSize = com.qingyuan.lslife.ui.theme.Dimens.topBarTitleText,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = scheme.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface),
                )
                HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = com.qingyuan.lslife.ui.theme.Dimens.screenPadding, vertical = 10.dp),
        ) {
            
            // 模块 1: 账号与安全
            SettingsGroupCard(title = "账号与安全") {
                SettingsActionRow(
                    icon = Icons.Outlined.PhoneAndroid,
                    title = "手机号绑定",
                    subtitle = "更换或解绑手机号",
                    rightText = maskedPhone,
                    onClick = onOpenBindPhone
                )
                SettingsActionRow(
                    icon = Icons.Outlined.Email,
                    title = "安全邮箱",
                    subtitle = "用于接收重要通知与账单",
                    rightText = maskedEmail,
                    onClick = onOpenBindEmail
                )
                SettingsActionRow(
                    icon = Icons.Outlined.Lock,
                    title = "修改密码",
                    subtitle = "定期更改密码以保障账号安全",
                    onClick = onOpenChangePassword,
                    showDivider = false
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 模块 2: 消息与存储
            SettingsGroupCard(title = "消息与存储") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) {
                    Icon(
                        Icons.Outlined.Notifications,
                        contentDescription = null,
                        tint = Color(0xFF374151).copy(alpha = 0.8f),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "消息通知提醒", 
                            fontSize = 14.sp, 
                            fontWeight = FontWeight.Medium, 
                            color = Color(0xFF374151)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            "选择接收同城消息的提醒方式", 
                            fontSize = 11.sp, 
                            color = Color(0xFF9CA3AF)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                M3SegmentedControl(
                    items = NotificationMode.entries,
                    selectedItem = state.notificationMode,
                    itemLabel = { it.label },
                    onItemSelected = { viewModel.setNotificationMode(it) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(
                    modifier = Modifier.padding(start = 50.dp, end = 16.dp), 
                    thickness = 0.5.dp, 
                    color = Color(0xFFF3F4F6)
                )

                SettingsActionRow(
                    icon = Icons.Outlined.CleaningServices,
                    title = "清理本地缓存",
                    subtitle = "清除临时图片与商家数据缓存",
                    rightText = if (state.clearingCache) "清理中..." else "立即清理",
                    onClick = { confirmClear = true },
                    showDivider = false
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 模块 3: 关于与条款
            SettingsGroupCard(title = "关于与条款") {
                SettingsActionRow(
                    icon = Icons.Outlined.PrivacyTip,
                    title = "隐私政策与服务协议",
                    subtitle = "了解同城信息安全与保护方式",
                    onClick = onOpenPrivacy,
                    showDivider = true
                )
                SettingsActionRow(
                    icon = Icons.Outlined.Info,
                    title = "关于清远同城",
                    subtitle = "当前版本 v${BuildConfig.VERSION_NAME}",
                    onClick = onOpenAbout,
                    showDivider = false
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // 底部账号状态按钮：严格对齐真实登录态（已登录显示“退出登录”，未登录/失效显示“前往登录”）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable {
                        if (state.isLoggedIn) {
                            confirmLogout = true
                        } else {
                            onLoggedOut()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (state.isLoggedIn) "退出登录" else "前往登录",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.isLoggedIn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "© 2026 清远市 · 智慧同城生活平台",
                fontSize = 10.sp,
                color = Color(0xFF9CA3AF),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清理本地缓存？", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text("清理将释放存储空间，不会影响您的正常使用。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearCache()
                    },
                ) { Text("确认清理", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = { Text("退出后将无法接收同城商家的实时私聊消息。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        viewModel.logout()
                    },
                ) { Text("确认退出", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            },
        )
    }
}

@Composable
private fun SettingsGroupCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(com.qingyuan.lslife.ui.theme.Dimens.cardRadius),
        color = scheme.surface,
        border = androidx.compose.foundation.BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)) {
            Text(
                text = title,
                fontSize = com.qingyuan.lslife.ui.theme.Dimens.sectionTitleText,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(horizontal = com.qingyuan.lslife.ui.theme.Dimens.cardPadding).padding(bottom = 4.dp)
            )
            content()
        }
    }
}

@Composable
private fun <T> M3SegmentedControl(
    items: List<T>,
    selectedItem: T,
    itemLabel: (T) -> String,
    onItemSelected: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { item ->
            val isSelected = item == selectedItem
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(com.qingyuan.lslife.ui.theme.Dimens.chipHeight)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) scheme.surface else Color.Transparent)
                    .clickable { onItemSelected(item) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = itemLabel(item),
                    fontSize = com.qingyuan.lslife.ui.theme.Dimens.chipText,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    rightText: String? = null,
    onClick: () -> Unit,
    showDivider: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = com.qingyuan.lslife.ui.theme.Dimens.menuRowHeight)
                .padding(horizontal = com.qingyuan.lslife.ui.theme.Dimens.cardPadding, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(com.qingyuan.lslife.ui.theme.Dimens.menuRowIconBg)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = title,
                    tint = scheme.onSurface.copy(alpha = 0.85f),
                    modifier = Modifier.size(com.qingyuan.lslife.ui.theme.Dimens.menuIconSize)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = com.qingyuan.lslife.ui.theme.Dimens.menuTitleText,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface
                )
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        subtitle,
                        fontSize = 11.5.sp,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
            if (rightText != null) {
                Text(
                    rightText,
                    fontSize = com.qingyuan.lslife.ui.theme.Dimens.chipText,
                    color = scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Icon(
                Icons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(12.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 60.dp, end = com.qingyuan.lslife.ui.theme.Dimens.cardPadding),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.55f)
            )
        }
    }
}

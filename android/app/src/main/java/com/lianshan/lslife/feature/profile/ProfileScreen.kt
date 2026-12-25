package com.qingyuan.lslife.feature.profile

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.ui.SessionViewModel
import com.qingyuan.lslife.ui.components.GoogleAvatar
import com.qingyuan.lslife.ui.components.LoadingBox
import com.qingyuan.lslife.ui.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onOpenSettings: () -> Unit,
    onOpenPersonalInfo: () -> Unit,
    onOpenMembership: () -> Unit,
    onOpenMessage: () -> Unit,
    onOpenRealName: () -> Unit,
    onOpenMyPosts: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenFootprints: () -> Unit,
    onOpenFollowList: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenMerchantCertify: () -> Unit,
    onOpenPromotionCenter: () -> Unit,
    onLoggedOut: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
    sessionViewModel: SessionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val user = state.user
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        viewModel.load()
    }

    LaunchedEffect(state.loggedOut) {
        if (state.loggedOut) {
            onLoggedOut()
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearMessage()
        }
    }

    if (state.loading && user == null) {
        LoadingBox(Modifier.fillMaxSize())
        return
    }

    val isSignedToday = state.signInStatus?.isSignedToday == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .verticalScroll(scrollState)
            .padding(horizontal = Dimens.screenPadding, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(Dimens.sectionGap)
    ) {
        // 1. 个人信息名片 + 每日签到胶囊 + 协调 4 项统计
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Dimens.cardRadius),
            color = scheme.surface,
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Column(modifier = Modifier.padding(horizontal = Dimens.cardPadding, vertical = 14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (user == null) {
                                    onLoggedOut()
                                } else {
                                    onOpenPersonalInfo()
                                }
                            }
                            .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GoogleAvatar(url = user?.avatar, size = 52.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user?.nickname ?: "未登录",
                                fontSize = Dimens.topBarTitleText,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (user?.role == "ADMIN" || user?.role == "SUPERADMIN") {
                                    M3Badge(text = "平台管理", bgColor = scheme.primaryContainer, textColor = scheme.onPrimaryContainer)
                                }
                                if (user?.realNameStatus == "verified") {
                                    M3Badge(text = "已实名", bgColor = scheme.primaryContainer.copy(alpha = 0.7f), textColor = scheme.primary)
                                } else {
                                    M3Badge(text = "未实名", bgColor = scheme.surfaceVariant, textColor = scheme.onSurfaceVariant)
                                }
                                if (user?.membershipTier == "premium") {
                                    M3Badge(text = "至尊会员", bgColor = scheme.tertiaryContainer, textColor = scheme.onTertiaryContainer)
                                } else if (user?.membershipTier == "vip") {
                                    M3Badge(text = "VIP", bgColor = scheme.tertiaryContainer, textColor = scheme.onTertiaryContainer)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        onClick = { if (!isSignedToday && !state.isSigningIn) viewModel.executeSignIn() },
                        modifier = Modifier.height(30.dp),
                        shape = RoundedCornerShape(15.dp),
                        color = if (isSignedToday) scheme.surfaceVariant else scheme.primaryContainer,
                        border = BorderStroke(0.5.dp, if (isSignedToday) scheme.outlineVariant else scheme.primary.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isSignedToday) Icons.Outlined.CheckCircle else Icons.Outlined.CardGiftcard,
                                contentDescription = null,
                                tint = if (isSignedToday) scheme.onSurfaceVariant else scheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (state.isSigningIn) "签到中" else if (isSignedToday) "已签到" else "每日签到",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSignedToday) scheme.onSurfaceVariant else scheme.onPrimaryContainer
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(9.dp))
                HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    M3StatItem(count = "${user?.favoritesCount ?: 0}", label = "收藏", onClick = onOpenFavorites, modifier = Modifier.weight(1f))
                    StatDivider()
                    M3StatItem(count = "${user?.footprintsCount ?: 0}", label = "足迹", onClick = onOpenFootprints, modifier = Modifier.weight(1f))
                    StatDivider()
                    M3StatItem(count = "${user?.followingCount ?: 0}", label = "关注", onClick = onOpenFollowList, modifier = Modifier.weight(1f))
                    StatDivider()
                    M3StatItem(count = "${user?.followersCount ?: 0}", label = "粉丝", onClick = onOpenFollowList, modifier = Modifier.weight(1f))
                }
            }
        }

        // 2. 我的发布（统一 36dp 浅底圆角托盘，5 项均衡对齐）
        M3GroupCard(
            title = "我的发布",
            actionText = "管理",
            onActionClick = { onOpenMyPosts("ALL") }
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                M3GridItem(icon = Icons.AutoMirrored.Outlined.List, label = "全部", onClick = { onOpenMyPosts("ALL") }, modifier = Modifier.weight(1f))
                M3GridItem(icon = Icons.Outlined.Drafts, label = "草稿箱", accent = true, onClick = { onOpenMyPosts("DRAFT") }, modifier = Modifier.weight(1f))
                M3GridItem(icon = Icons.Outlined.PendingActions, label = "审核中", onClick = { onOpenMyPosts("PENDING") }, modifier = Modifier.weight(1f))
                M3GridItem(icon = Icons.Outlined.Visibility, label = "展示中", onClick = { onOpenMyPosts("PUBLISHED") }, modifier = Modifier.weight(1f))
                M3GridItem(icon = Icons.Outlined.Archive, label = "已下架", onClick = { onOpenMyPosts("ARCHIVED") }, modifier = Modifier.weight(1f))
            }
        }

        // 4. 商业与资产（并排双资产卡 + 精简推广中心入口，统一 10 PC = 1 元人民币）
        val coinBalance = kotlin.math.round(user?.walletBalance ?: 0.0).toInt().coerceAtLeast(0)
        val balanceYuan = coinBalance / 10.0
        M3GroupCard(
            title = "商业与资产",
            subtitle = "10 PC = 1 元人民币"
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(horizontal = Dimens.cardPadding, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onOpenWallet,
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(Dimens.menuRowIconBg)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surface.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.AccountBalanceWallet, null, tint = scheme.primary, modifier = Modifier.size(Dimens.menuIconSize))
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("账户余额", fontSize = 11.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                            Spacer(Modifier.height(1.dp))
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = coinBalance.toString(),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.primary,
                                    maxLines = 1
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "PC",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.primary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(bottom = 1.dp)
                                )
                            }
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = "折合 ¥%.2f".format(balanceYuan),
                                fontSize = 10.5.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val tierLabel = when (user?.membershipTier) {
                    "premium" -> "至尊会员"
                    "vip" -> "VIP 生效中"
                    else -> "开通享特权"
                }
                val tierSubLabel = when (user?.membershipTier) {
                    "premium", "vip" -> "尊享权益生效中"
                    else -> "发帖 · 曝光特权"
                }
                Surface(
                    onClick = onOpenMembership,
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(Dimens.menuRowIconBg)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surface.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.WorkspacePremium, null, tint = scheme.tertiary, modifier = Modifier.size(Dimens.menuIconSize))
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("超级会员", fontSize = 11.5.sp, color = scheme.onSurfaceVariant, maxLines = 1)
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = tierLabel,
                                fontSize = Dimens.sectionTitleText,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onTertiaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = tierSubLabel,
                                fontSize = 10.5.sp,
                                color = scheme.onTertiaryContainer.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            M3MenuRow(
                icon = Icons.AutoMirrored.Outlined.TrendingUp,
                title = "推广中心",
                rightText = "置顶 · 擦亮曝光",
                onClick = onOpenPromotionCenter,
                showDivider = false
            )
        }

        // 5. 认证、服务与系统设置（一屏完整可见，无需下滑）
        M3GroupCard(title = "认证与服务") {
            M3MenuRow(
                icon = Icons.Outlined.VerifiedUser,
                title = "实名认证",
                rightText = if (user?.realNameStatus == "verified") "已实名" else "去认证",
                rightHighlight = user?.realNameStatus != "verified",
                onClick = onOpenRealName
            )
            M3MenuRow(
                icon = Icons.Outlined.Storefront,
                title = "商家入驻 / 蓝V认证",
                rightText = when (state.merchantCertStatus) {
                    "PENDING" -> "审核中"
                    "APPROVED" -> "已认证"
                    "REJECTED" -> "被驳回"
                    "SUSPENDED" -> "需打卡"
                    else -> "去认证"
                },
                onClick = {
                    if (state.merchantCertStatus != "PENDING" && state.merchantCertStatus != "APPROVED" && state.merchantCertStatus != "SUSPENDED") {
                        onOpenMerchantCertify()
                    }
                }
            )
            M3MenuRow(
                icon = Icons.Outlined.Settings,
                title = "设置与隐私",
                onClick = onOpenSettings,
                showDivider = false
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }

    if (state.merchantCertStatus == "SUSPENDED") {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("资质即将到期 / 长期未打卡") },
            text = { Text("您的商家服务长时间未维护或资质即将过期。请确认您的店铺仍在正常营业中，以恢复商家的正常展示和权益。") },
            confirmButton = {
                Button(onClick = { viewModel.confirmMerchantActive() }) {
                    Text("确认正常营业")
                }
            },
            properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
        )
    }
}

@Composable
private fun StatDivider() {
    Box(
        modifier = Modifier
            .width(0.5.dp)
            .height(20.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    )
}

@Composable
fun M3GroupCard(
    title: String,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Dimens.cardRadius),
        color = scheme.surface,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.cardPadding)
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = Dimens.sectionTitleText,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
                if (!actionText.isNullOrBlank() && onActionClick != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onActionClick() }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(actionText, fontSize = Dimens.chipText, color = scheme.primary, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, modifier = Modifier.size(11.dp), tint = scheme.primary)
                    }
                } else if (!subtitle.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.surfaceVariant.copy(alpha = 0.75f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = subtitle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
            content()
        }
    }
}

@Composable
fun M3GridItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    badgeCount: Int = 0,
    accent: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val tileBg = if (accent) scheme.primaryContainer.copy(alpha = 0.65f) else scheme.surfaceVariant.copy(alpha = 0.65f)
        val iconTint = if (accent) scheme.primary else scheme.onSurface
        Box(
            modifier = Modifier
                .size(Dimens.profileGridTileSize)
                .clip(RoundedCornerShape(12.dp))
                .background(tileBg),
            contentAlignment = Alignment.Center
        ) {
            if (badgeCount > 0) {
                BadgedBox(badge = { Badge { Text(if (badgeCount > 99) "99+" else badgeCount.toString()) } }) {
                    Icon(icon, null, modifier = Modifier.size(Dimens.profileGridIconSize), tint = iconTint)
                }
            } else {
                Icon(icon, null, modifier = Modifier.size(Dimens.profileGridIconSize), tint = iconTint)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = Dimens.gridLabelText,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun M3StatItem(
    count: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 2.dp)
    ) {
        Text(
            text = count,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
    }
}

@Composable
fun M3MenuRow(
    icon: ImageVector,
    title: String,
    rightText: String? = null,
    rightHighlight: Boolean = false,
    showDivider: Boolean = true,
    titleColor: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val resolvedTitleColor = if (titleColor == Color.Unspecified) scheme.onSurface else titleColor
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Dimens.menuRowHeight)
                .padding(horizontal = Dimens.cardPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(Dimens.menuRowIconBg)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, modifier = Modifier.size(Dimens.menuIconSize), tint = resolvedTitleColor.copy(alpha = 0.85f))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(text = title, fontSize = Dimens.menuTitleText, fontWeight = FontWeight.Medium, color = resolvedTitleColor, modifier = Modifier.weight(1f))
            if (rightText != null) {
                Text(
                    text = rightText,
                    fontSize = Dimens.chipText,
                    fontWeight = if (rightHighlight) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (rightHighlight) scheme.primary else scheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, modifier = Modifier.size(12.dp), tint = scheme.onSurfaceVariant.copy(alpha = 0.55f))
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 60.dp, end = Dimens.cardPadding),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.55f)
            )
        }
    }
}

@Composable
fun M3Badge(text: String, bgColor: Color, textColor: Color) {
    Box(
        modifier = Modifier
            .height(20.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = textColor)
    }
}

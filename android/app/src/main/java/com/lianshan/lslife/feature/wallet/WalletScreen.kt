package com.qingyuan.lslife.feature.wallet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.R
import com.qingyuan.lslife.core.model.RechargePackage
import com.qingyuan.lslife.core.model.WalletLog
import com.qingyuan.lslife.ui.components.LoadingBox
import com.qingyuan.lslife.ui.components.PaymentBottomSheet
import com.qingyuan.lslife.ui.theme.Dimens
import kotlin.math.abs
import kotlin.math.round

private const val PC_PER_YUAN = 10.0

private data class PackageDisplaySpec(
    val totalCoins: Int,
    val baseCoins: Int,
    val bonusCoins: Int,
    val saveYuan: Double,
)

/**
 * 统一按 10 PC = 1 元人民币 换算拆分基础币与赠送币，
 * 兼容服务端标准化下发及历史未拆分套餐结构，杜绝错误折扣展示。
 */
private fun resolvePackageDisplay(pkg: RechargePackage): PackageDisplaySpec {
    val rawTotal = pkg.totalCoins?.takeIf { it > 0 } ?: (pkg.coinsAmount + pkg.bonusCoins)
    val rate = pkg.exchangeRate.takeIf { it > 0 }?.toDouble() ?: PC_PER_YUAN
    val expectedBase = round(pkg.price * rate).toInt().coerceIn(0, rawTotal)
    val effectiveBonus = if (pkg.bonusCoins > 0) {
        pkg.bonusCoins
    } else {
        (rawTotal - expectedBase).coerceAtLeast(0)
    }
    val effectiveBase = (rawTotal - effectiveBonus).coerceAtLeast(0)
    val saveYuan = pkg.saveYuan?.takeIf { it >= 0.0 } ?: (effectiveBonus / rate)
    return PackageDisplaySpec(
        totalCoins = rawTotal,
        baseCoins = effectiveBase,
        bonusCoins = effectiveBonus,
        saveYuan = saveYuan,
    )
}

private fun formatCompactYuan(yuan: Double): String {
    val rounded = round(yuan)
    return if (abs(yuan - rounded) < 0.005) {
        rounded.toInt().toString()
    } else {
        "%.2f".format(yuan)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    onNavigateBack: () -> Unit,
    viewModel: WalletViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val virtualCoinName = stringResource(id = R.string.virtual_coin_name)
    val snackbarHostState = remember { SnackbarHostState() }
    val scheme = MaterialTheme.colorScheme

    var showLogsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val selectedPackage = uiState.packages.find { it.id == uiState.selectedPackageId }
        ?: uiState.packages.firstOrNull()
    val selectedSpec = selectedPackage?.let { resolvePackageDisplay(it) }
    val balanceYuan = uiState.coinBalance / PC_PER_YUAN

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            "我的钱包",
                            fontSize = Dimens.topBarTitleText,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = scheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                viewModel.loadLogs()
                                showLogsSheet = true
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ReceiptLong,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "账单明细",
                                fontSize = Dimens.chipText,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface)
                )
                HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (selectedPackage != null && selectedSpec != null) {
                Surface(
                    shadowElevation = 0.dp,
                    color = scheme.surface,
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.7f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .navigationBarsPadding(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    "实付 ",
                                    fontSize = 12.sp,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                                Text(
                                    "¥%.2f".format(selectedPackage.price),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.primary
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (selectedSpec.bonusCoins > 0) {
                                    "到账 ${selectedSpec.totalCoins} $virtualCoinName（含赠 ${selectedSpec.bonusCoins} $virtualCoinName）"
                                } else {
                                    "到账 ${selectedSpec.totalCoins} $virtualCoinName"
                                },
                                fontSize = 11.5.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = { viewModel.startRechargeOrder() },
                            colors = ButtonDefaults.buttonColors(containerColor = scheme.primary),
                            shape = RoundedCornerShape(22.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Icon(
                                Icons.Outlined.QrCode2,
                                contentDescription = null,
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "微信扫码充值",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        if (uiState.isLoading && uiState.packages.isEmpty()) {
            LoadingBox(Modifier.padding(paddingValues).fillMaxSize())
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 清远币资产总览主卡（清晰呈现 PC 余额 + 人民币等值 + 10 PC = 1 元汇率标准）
            Surface(
                shape = RoundedCornerShape(Dimens.cardRadius),
                color = scheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(0.5.dp, scheme.primary.copy(alpha = 0.22f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 15.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(scheme.surface.copy(alpha = 0.9f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = "当前账户余额（清远币）",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.surface.copy(alpha = 0.88f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Security,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "SSL 加密保障",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = scheme.primary
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            AnimatedContent(targetState = uiState.coinBalance, label = "wallet_balance") { balance ->
                                Text(
                                    text = balance.toString(),
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.primary,
                                    lineHeight = 36.sp
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = virtualCoinName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.primary,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = scheme.surface.copy(alpha = 0.9f)
                        ) {
                            Text(
                                text = "折合 ¥%.2f".format(balanceYuan),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = scheme.primary.copy(alpha = 0.16f))
                    Spacer(Modifier.height(9.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.CurrencyExchange,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "官方汇率：10 $virtualCoinName = 1 元人民币",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onPrimaryContainer.copy(alpha = 0.88f)
                            )
                        }
                        Text(
                            text = "永久有效",
                            fontSize = 11.sp,
                            color = scheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            // 2. 平台资金与权益保障栏（结构化卡片，三等分对齐）
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = scheme.surface,
                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WalletFeatureItemCompact(
                        icon = Icons.Outlined.Storefront,
                        iconTint = scheme.primary,
                        title = "全场景通用",
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .height(16.dp)
                            .background(scheme.outlineVariant.copy(alpha = 0.8f))
                    )
                    WalletFeatureItemCompact(
                        icon = Icons.Outlined.Bolt,
                        iconTint = scheme.tertiary,
                        title = "核验秒到账",
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .height(16.dp)
                            .background(scheme.outlineVariant.copy(alpha = 0.8f))
                    )
                    WalletFeatureItemCompact(
                        icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                        iconTint = scheme.secondary,
                        title = "透明可对账",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3. 待核实清远币充值提示条
            uiState.pendingCoinOrder?.let { pending ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.tertiaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(0.5.dp, scheme.tertiary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Outlined.HourglassTop,
                            contentDescription = null,
                            tint = scheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp).padding(top = 1.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "充值订单待运营台核实 · ¥%.2f".format(pending.amountCents / 100.0),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onTertiaryContainer
                            )
                            Text(
                                text = "核对码：${pending.payRemarkCode ?: "-"} · 管理员核实微信收款后清远币将自动到账，无需重复付款。",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = scheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // 4. 充值套餐区（独立卡片容器 + 零遮挡角标位 + 精确 10 PC = 1 元算法）
            Surface(
                shape = RoundedCornerShape(Dimens.cardRadius),
                color = scheme.surface,
                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "选择充值套餐",
                            fontSize = Dimens.sectionTitleText,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.primaryContainer.copy(alpha = 0.7f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "10 $virtualCoinName = 1 元 · 多充多送",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary
                            )
                        }
                    }

                    val chunkedPackages = uiState.packages.chunked(3)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        chunkedPackages.forEach { rowPackages ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowPackages.forEach { pkg ->
                                    val isSelected = selectedPackage?.id == pkg.id
                                    val spec = resolvePackageDisplay(pkg)
                                    RechargePackageCard(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        pkg = pkg,
                                        spec = spec,
                                        virtualCoinName = virtualCoinName,
                                        isSelected = isSelected,
                                        onClick = { viewModel.selectPackage(pkg.id) }
                                    )
                                }
                                if (rowPackages.size < 3) {
                                    repeat(3 - rowPackages.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    // 当前已选套餐实时到账明细条
                    if (selectedPackage != null && selectedSpec != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = scheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = if (selectedSpec.bonusCoins > 0) {
                                        "到账明细：${selectedSpec.baseCoins} + 赠 ${selectedSpec.bonusCoins} = ${selectedSpec.totalCoins} $virtualCoinName（等值 ¥${"%.2f".format(selectedSpec.totalCoins / PC_PER_YUAN)}，立省 ¥${formatCompactYuan(selectedSpec.saveYuan)}）"
                                    } else {
                                        "到账明细：${selectedSpec.totalCoins} $virtualCoinName（按 10 $virtualCoinName = 1 元标准汇率换算）"
                                    },
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 5. 充值须知与说明（独立规整卡片）
            Surface(
                shape = RoundedCornerShape(Dimens.cardRadius),
                color = scheme.surface,
                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "充值须知与说明",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                    }
                    WalletRuleRow("1.", "兑换标准：清远币（PC）与人民币官方换算比例为 10 PC = 1 元人民币，选择高档位套餐可享额外赠币。")
                    WalletRuleRow("2.", "永久有效：充值成功的清远币将存入个人账户中，永久有效，不设过期时间。")
                    WalletRuleRow("3.", "使用范围：仅用于本平台同城信息置顶推广、擦亮刷新、急售醒目标签及永久曝光卡兑换。")
                    WalletRuleRow("4.", "到账说明：微信扫码付款并提交凭证后由清远运营台人工核对放行，核实后秒级到账。")
                }
            }

            Spacer(Modifier.height(12.dp))
        }

        if (uiState.paymentSheetVisible) {
            val activeOrder = uiState.activePaymentOrder
            PaymentBottomSheet(
                amount = activeOrder?.amountYuan?.takeIf { it > 0.0 } ?: (selectedPackage?.price ?: 0.0),
                skuName = activeOrder?.skuName ?: (selectedPackage?.name ?: "清远币充值"),
                merchantName = activeOrder?.merchantName ?: "清远同城官方收款商户",
                wechatQrUrl = activeOrder?.wechatQrUrl,
                payRemarkCode = activeOrder?.payRemarkCode,
                instructions = activeOrder?.instructions
                    ?: "请使用微信扫描上方收款码完成付款，并在微信转账备注填写核对码；点击“我已微信扫码付款”后收到款项即刻发放清远币",
                isLoadingOrder = uiState.paymentLoadingOrder,
                isSubmittingProof = uiState.paymentSubmitting,
                awaitingVerify = activeOrder?.awaitingVerify == true,
                confirmedMessage = activeOrder?.confirmedMessage,
                errorMessage = activeOrder?.errorMessage,
                onRetryCreateOrder = { viewModel.startRechargeOrder() },
                onDismissRequest = { viewModel.dismissPaymentOrder() },
                onSubmitPaymentProof = { proofUri ->
                    val oid = activeOrder?.orderId
                    if (!oid.isNullOrBlank()) {
                        viewModel.submitRechargePaymentProof(oid, proofUri)
                    }
                }
            )
        }

        if (showLogsSheet) {
            WalletLogsBottomSheet(
                logs = uiState.logs,
                isLoading = uiState.isLoadingLogs,
                virtualCoinName = virtualCoinName,
                onDismiss = { showLogsSheet = false }
            )
        }
    }
}

@Composable
private fun WalletRuleRow(index: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = index,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(18.dp)
        )
        Text(
            text = text,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun WalletFeatureItemCompact(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun RechargePackageCard(
    modifier: Modifier = Modifier,
    pkg: RechargePackage,
    spec: PackageDisplaySpec,
    virtualCoinName: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val hasBonus = spec.bonusCoins > 0

    Surface(
        onClick = onClick,
        modifier = modifier,
        color = if (isSelected) scheme.primaryContainer.copy(alpha = 0.42f) else scheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.8.dp else 0.8.dp,
            color = if (isSelected) scheme.primary else scheme.outlineVariant
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 独立顶角徽标位（固定高度 20dp，彻底杜绝与 PC 金额数字重叠）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp),
                contentAlignment = Alignment.TopEnd
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(bottomStart = 9.dp))
                        .background(
                            when {
                                hasBonus && isSelected -> scheme.primary
                                hasBonus -> scheme.tertiaryContainer
                                else -> scheme.surfaceVariant
                            }
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (hasBonus) "赠 ${spec.bonusCoins} $virtualCoinName" else "基础档",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            hasBonus && isSelected -> scheme.onPrimary
                            hasBonus -> scheme.onTertiaryContainer
                            else -> scheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 中间清远币数量 + 优惠/汇率说明
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = spec.totalCoins.toString(),
                        fontSize = if (spec.totalCoins >= 1000) 19.sp else 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = virtualCoinName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = if (hasBonus) "立省 ¥${formatCompactYuan(spec.saveYuan)}" else "标准汇率",
                    fontSize = 10.5.sp,
                    fontWeight = if (hasBonus) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        hasBonus && isSelected -> scheme.primary
                        hasBonus -> scheme.tertiary
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(Modifier.weight(1f))

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 10.dp),
                thickness = 0.5.dp,
                color = if (isSelected) scheme.primary.copy(alpha = 0.22f) else scheme.outlineVariant.copy(alpha = 0.7f)
            )

            // 底部实付人民币价格栏
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "¥${formatCompactYuan(pkg.price)}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) scheme.primary else scheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletLogsBottomSheet(
    logs: List<WalletLog>,
    isLoading: Boolean,
    virtualCoinName: String,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "账单明细记录",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                    Text(
                        "单位：$virtualCoinName（10 $virtualCoinName = 1 元人民币）",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = scheme.primary, modifier = Modifier.size(24.dp))
                }
            } else if (logs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = null,
                            tint = scheme.outlineVariant,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "暂无交易明细记录",
                            fontSize = 13.sp,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(logs) { log ->
                        val isPositive = log.amount > 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.background)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = formatTradeType(log.tradeType),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!log.remark.isNullOrBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = log.remark,
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = log.createdAt.take(16).replace("T", " "),
                                    fontSize = 10.5.sp,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = if (isPositive) "+${log.amount} $virtualCoinName" else "${log.amount} $virtualCoinName",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPositive) scheme.primary else scheme.error
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "结余 ${log.balanceAfter} $virtualCoinName (¥${"%.2f".format(log.balanceAfter / PC_PER_YUAN)})",
                                    fontSize = 10.sp,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTradeType(type: String): String = when (type.lowercase()) {
    "recharge" -> "微信扫码充值"
    "signin_reward" -> "每日签到奖励"
    "consume_top" -> "同城置顶推广"
    "consume_refresh" -> "信息擦亮刷新"
    "consume_tag" -> "急售醒目标签"
    "exchange_cards" -> "兑换永久曝光卡"
    "admin_adjust" -> "运营台余额调整"
    "promotion" -> "推广购买"
    "publish" -> "信息发布"
    "order" -> "服务消耗"
    else -> type
}

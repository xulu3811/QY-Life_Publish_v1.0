package com.qingyuan.lslife.feature.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.core.model.MembershipPlan
import com.qingyuan.lslife.ui.components.GoogleAvatar
import com.qingyuan.lslife.ui.components.LoadingBox
import com.qingyuan.lslife.ui.components.PaymentBottomSheet
import com.qingyuan.lslife.ui.components.resolveMediaUrl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembershipScreen(
    onBack: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val user = state.user

    LaunchedEffect(Unit) { viewModel.load() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val isMerchant = user?.role?.contains("MERCHANT") == true || state.merchantCertStatus == "APPROVED"
    val isSuperAdmin = user?.role == "SUPERADMIN" || user?.role == "ADMIN"

    val fallbackMerchantPlans = remember {
        listOf(
            MembershipPlan(
                skuCode = "merchant_vip_month",
                tier = "merchant_vip_month",
                name = "认证商家蓝V月卡",
                price = 99.0,
                period = "月",
                benefits = listOf("每月享 50 条同城商业发布额度", "开通即赠 50 张月度置顶曝光卡", "认证商家蓝V专属标识与优先展示")
            ),
            MembershipPlan(
                skuCode = "merchant_vip_quarter",
                tier = "merchant_vip_quarter",
                name = "认证商家蓝V季卡",
                price = 268.0,
                period = "季",
                benefits = listOf("每月享 80 条同城商业发布额度", "开通即赠 150 张月度置顶曝光卡", "认证商家蓝V专属标识与优先展示")
            )
        )
    }

    val fallbackPersonalPlans = remember {
        listOf(
            MembershipPlan(
                skuCode = "vip_month",
                tier = "vip",
                name = "清远同城 VIP 月卡",
                price = 19.9,
                period = "月",
                benefits = listOf("每月享 30 条同城免费发布额度", "开通即赠 30 张月度置顶曝光卡", "专属 VIP 尊贵标识与优先审核通道")
            ),
            MembershipPlan(
                skuCode = "premium_month",
                tier = "premium",
                name = "清远同城至尊会员月卡",
                price = 39.9,
                period = "月",
                benefits = listOf("每月享 80 条同城免费发布额度", "开通即赠 100 张月度置顶曝光卡", "专属至尊标识与优先极速响应")
            ),
            MembershipPlan(
                skuCode = "vip_quarter",
                tier = "vip",
                name = "清远同城 VIP 季卡",
                price = 49.9,
                period = "季",
                benefits = listOf("90天 VIP 尊贵标识", "每月享 30 条同城免费发布额度", "开通即赠 90 张月度置顶曝光卡")
            ),
            MembershipPlan(
                skuCode = "vip_year",
                tier = "premium",
                name = "清远同城年度尊享会员",
                price = 168.0,
                period = "年",
                benefits = listOf("365天超级会员尊享标识", "每月享 80 条同城免费发布额度", "开通即赠 360 张曝光卡")
            )
        )
    }

    val serverPlansFiltered = remember(state.plans, isMerchant, isSuperAdmin) {
        if (state.plans.isEmpty()) emptyList()
        else if (isMerchant && !isSuperAdmin) state.plans.filter { it.tier.startsWith("merchant_") }
        else state.plans.filter { !it.tier.startsWith("merchant_") }
    }

    val currentPlans = if (serverPlansFiltered.isNotEmpty()) {
        serverPlansFiltered
    } else if (isMerchant && !isSuperAdmin) {
        fallbackMerchantPlans
    } else {
        fallbackPersonalPlans
    }

    var selectedSkuKey by remember(isMerchant) { mutableStateOf("") }
    val activePlan = remember(currentPlans, selectedSkuKey) {
        currentPlans.firstOrNull { (it.skuCode ?: it.tier) == selectedSkuKey } ?: currentPlans.first()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            "超级会员",
                            fontSize = com.qingyuan.lslife.ui.theme.Dimens.topBarTitleText,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Surface(
                shadowElevation = 0.dp,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("总计: ", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "¥${activePlan.price}",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            "开通即享全套特权",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = { viewModel.startMembershipOrder(activePlan) },
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp)
                    ) {
                        Text("微信扫码开通", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { padding ->
        if (state.loading && state.plans.isEmpty()) {
            LoadingBox(Modifier.padding(padding).fillMaxSize())
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // Header User Info
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GoogleAvatar(
                        url = user?.avatar,
                        size = 64.dp
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = user?.nickname ?: "未命名用户",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        
                        val currentTierName = when(user?.membershipTier) {
                            "vip" -> "VIP会员"
                            "premium" -> "至尊会员"
                            "merchant_vip_month", "merchant_vip_quarter" -> "金牌商家"
                            else -> "普通用户"
                        }
                        
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "当前身份: $currentTierName",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // 待核实收款订单实时提示条
            state.pendingMembershipOrder?.let { pending ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "⏳ 会员付款待运营台核实中 · ¥%.2f".format(pending.amountCents / 100.0),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "核对码：${pending.payRemarkCode ?: "-"} · 管理员核实微信到账并授权后将自动秒级为您开通会员，无需重复付款。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            // Plan Selection (2-column grid supporting 2 or 4 plans)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "选择您的会员套餐",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )

                currentPlans.chunked(2).forEach { rowPlans ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowPlans.forEach { plan ->
                            val planKey = plan.skuCode ?: plan.tier
                            val activeKey = activePlan.skuCode ?: activePlan.tier
                            val isSelected = activeKey == planKey
                            M3PlanCard(
                                modifier = Modifier.weight(1f),
                                plan = plan,
                                isSelected = isSelected,
                                onClick = { selectedSkuKey = planKey }
                            )
                        }
                        if (rowPlans.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Benefits Details
            Column {
                Text(
                    text = "尊享 ${activePlan.name} 特权",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        activePlan.benefits.forEach { benefit ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Check",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = benefit,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }

        if (state.paymentSheetVisible) {
            val activeOrder = state.activePaymentOrder
            PaymentBottomSheet(
                amount = activeOrder?.amountYuan?.takeIf { it > 0.0 } ?: activePlan.price,
                skuName = activeOrder?.skuName?.ifBlank { activePlan.name } ?: activePlan.name,
                merchantName = activeOrder?.merchantName ?: "清远同城官方收款商户",
                wechatQrUrl = activeOrder?.wechatQrUrl,
                payRemarkCode = activeOrder?.payRemarkCode,
                instructions = activeOrder?.instructions
                    ?: "请使用微信扫描上方收款码完成付款，并在微信转账备注填写核对码；点击“我已微信扫码付款”后收到款项即刻开通会员",
                isLoadingOrder = state.paymentLoadingOrder,
                isSubmittingProof = state.paymentSubmitting,
                awaitingVerify = activeOrder?.awaitingVerify == true,
                confirmedMessage = activeOrder?.confirmedMessage,
                errorMessage = activeOrder?.errorMessage,
                onRetryCreateOrder = { viewModel.startMembershipOrder(activePlan) },
                onDismissRequest = { viewModel.dismissPaymentOrder() },
                onSubmitPaymentProof = { proofUri ->
                    val oid = activeOrder?.orderId
                    if (!oid.isNullOrBlank()) {
                        viewModel.submitMembershipPaymentProof(oid, proofUri)
                    }
                }
            )
        }
    }
}

@Composable
private fun M3PlanCard(
    modifier: Modifier = Modifier,
    plan: MembershipPlan,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            if (isSelected) 2.dp else 1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = plan.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            
            Spacer(modifier = Modifier.height(12.dp))
            
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "¥",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${plan.price}",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "/${plan.period}",
                    fontSize = 12.sp,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha=0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

package com.qingyuan.lslife.ui.components

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.qingyuan.lslife.ui.theme.Dimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 统一商业版商户微信收款二维码支付弹窗（严守 M3 动态语义色彩红线，零硬编码 Color）
 * - 支持：拉单加载态 -> 微信收款码高清展示 + 一键保存相册 + 备注核对码复制 + 可选付款截图 -> 提交后待核销态 -> 后台确认后实时到账成功态
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentBottomSheet(
    amount: Double,
    skuName: String = "",
    merchantName: String = "清远同城官方收款商户",
    wechatQrUrl: String? = null,
    payRemarkCode: String? = null,
    instructions: String = "请使用微信扫描上方收款码完成付款，并在微信转账备注填写核对码；付款后点击下方按钮，运营台人工核对收款后即刻为您开通！",
    isLoadingOrder: Boolean = false,
    isSubmittingProof: Boolean = false,
    awaitingVerify: Boolean = false,
    confirmedMessage: String? = null,
    errorMessage: String? = null,
    onRetryCreateOrder: (() -> Unit)? = null,
    onDismissRequest: () -> Unit,
    onSubmitPaymentProof: (proofUri: Uri?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    var savingQr by remember { mutableStateOf(false) }
    var selectedProofUri by remember { mutableStateOf<Uri?>(null) }

    val proofPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedProofUri = uri
        }
    }

    val resolvedQrUrl = remember(wechatQrUrl) { resolveMediaUrl(wechatQrUrl) }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = scheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.lg)
                .navigationBarsPadding()
                .padding(bottom = Dimens.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top Header
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = when {
                        !confirmedMessage.isNullOrBlank() -> "收款已确认 · 开通成功"
                        awaitingVerify -> "已提交付款 · 等待核实"
                        else -> "微信扫码付款 · 人工核实开通"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.align(Alignment.Center),
                )
                IconButton(
                    onClick = onDismissRequest,
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = scheme.onSurfaceVariant)
                }
            }

            if (skuName.isNotBlank()) {
                Text(
                    text = skuName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            Text(
                text = "¥%.2f".format(amount),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
            )

            Spacer(modifier = Modifier.height(Dimens.md))

            when {
                // 状态 1：后台已确认收款并秒开权益
                !confirmedMessage.isNullOrBlank() -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Verified,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(48.dp),
                            )
                            Text(
                                text = "权益已即时开通生效",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = confirmedMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(Dimens.lg))

                    Button(
                        onClick = onDismissRequest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text("完成并返回", fontWeight = FontWeight.Bold)
                    }
                }

                // 状态 2：正在创建服务端订单与拉取商户收款码
                isLoadingOrder -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 36.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                color = scheme.primary,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(34.dp),
                            )
                            Text(
                                text = "正在生成专属订单与微信收款二维码...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 状态 3：订单创建出错
                !errorMessage.isNullOrBlank() && payRemarkCode.isNullOrBlank() -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = errorMessage,
                                color = scheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                            if (onRetryCreateOrder != null) {
                                Button(onClick = onRetryCreateOrder) {
                                    Text("重新拉取收款码")
                                }
                            }
                        }
                    }
                }

                // 状态 4：用户已提交付款，等待管理员在清远运营台人工核实开通
                awaitingVerify -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.HourglassTop,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = "已通知清远运营台核实收款",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                            )
                            if (!payRemarkCode.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = scheme.surface,
                                ) {
                                    Text(
                                        text = "核对码：$payRemarkCode",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.primary,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            Text(
                                text = "管理员核对微信收款到账后点击授权，您的会员/清远币将自动秒级到账并弹出提醒，无需重复付款。",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(Dimens.lg))

                    Button(
                        onClick = onDismissRequest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text("知道了，稍后自动到账", fontWeight = FontWeight.SemiBold)
                    }
                }

                // 状态 5：扫码付款主态（直接高清显示商户微信收款码）
                else -> {
                    if (!resolvedQrUrl.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = scheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = merchantName.ifBlank { "清远同城官方收款商户" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(resolvedQrUrl)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "商户微信收款二维码",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(220.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(scheme.surfaceVariant.copy(alpha = 0.25f)),
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                FilledTonalButton(
                                    enabled = !savingQr,
                                    onClick = {
                                        savingQr = true
                                        scope.launch {
                                            val ok = saveQrImageToGalleryAsPng(context, resolvedQrUrl, payRemarkCode ?: "qy_pay")
                                            savingQr = false
                                            Toast.makeText(
                                                context,
                                                if (ok) "收款码已保存到相册，打开微信「扫一扫 → 相册」即可扫码付款"
                                                else "保存失败，您也可以直接手机截屏后用微信相册扫码",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                ) {
                                    if (savingQr) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (savingQr) "正在保存..." else "保存收款码到相册（微信相册扫码）",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = scheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(Dimens.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCode2,
                                    contentDescription = null,
                                    tint = scheme.onErrorContainer,
                                    modifier = Modifier.size(28.dp),
                                )
                                Spacer(modifier = Modifier.width(Dimens.sm))
                                Text(
                                    text = "商户暂未上传微信收款二维码，请联系平台管理员在清远运营台上传收款码后再试。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(Dimens.sm))

                    // 专属核对码卡片（点击复制）
                    if (!payRemarkCode.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    clipboard.setText(AnnotatedString(payRemarkCode))
                                    Toast.makeText(context, "核对码 $payRemarkCode 已复制，请在微信转账备注填写", Toast.LENGTH_SHORT).show()
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Dimens.md, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(
                                        text = "微信转账备注核对码（点击复制）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = payRemarkCode,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.primary,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = "复制核对码",
                                    tint = scheme.primary,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(Dimens.sm))
                    }

                    // 可选：上传微信付款截图（方便人工更快核实）
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSubmittingProof) {
                                proofPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                if (selectedProofUri != null) {
                                    AsyncImage(
                                        model = selectedProofUri,
                                        contentDescription = "已选付款截图",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.AddPhotoAlternate,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Column {
                                    Text(
                                        text = if (selectedProofUri != null) "已附微信付款截图（点击更换）" else "附上微信付款截图（选填，加速人工核对）",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface,
                                    )
                                    Text(
                                        text = "凭证仅存私密加密区，仅平台授权财务核对可见",
                                        fontSize = 11.sp,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (selectedProofUri != null) {
                                IconButton(onClick = { selectedProofUri = null }) {
                                    Icon(Icons.Filled.Close, contentDescription = "移除截图", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(Dimens.sm))

                    Text(
                        text = instructions,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Spacer(modifier = Modifier.height(Dimens.md))

                    Button(
                        enabled = !isSubmittingProof && !resolvedQrUrl.isNullOrBlank(),
                        onClick = { onSubmitPaymentProof(selectedProofUri) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        if (isSubmittingProof) {
                            CircularProgressIndicator(
                                color = scheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("正在提交付款信息...", fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("我已微信扫码付款，通知后台开通", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun saveQrImageToGalleryAsPng(
    context: Context,
    imageUrl: String,
    codeTag: String,
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val loader = Coil.imageLoader(context)
        val req = ImageRequest.Builder(context)
            .data(imageUrl)
            .allowHardware(false)
            .build()
        val res = loader.execute(req) as? SuccessResult ?: return@runCatching false
        val bitmap = res.drawable.toBitmap()
        val filename = "QYLife_WeChat_QR_${codeTag}_${System.currentTimeMillis()}.png"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/QingyuanLife")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: return@runCatching false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val subDir = java.io.File(dir, "QingyuanLife").apply { mkdirs() }
            val file = java.io.File(subDir, filename)
            file.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DATA, file.absolutePath)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            }
            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            true
        }
    }.getOrDefault(false)
}

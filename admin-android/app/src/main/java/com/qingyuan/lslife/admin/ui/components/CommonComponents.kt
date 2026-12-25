package com.qingyuan.lslife.admin.ui.components

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.qingyuan.lslife.admin.BuildConfig
import com.qingyuan.lslife.admin.core.security.SecurityGuard

val LocalSensitiveWindowController = staticCompositionLocalOf<SensitiveWindowController> {
    SensitiveWindowController(onAcquire = {}, onRelease = {})
}

class SensitiveWindowController(
    val onAcquire: () -> Unit,
    val onRelease: () -> Unit,
)

/** 在组合生命周期内自动为当前高敏视图开启 FLAG_SECURE 防截屏/防录屏，退出时自动恢复全局策略 */
@Composable
fun EnforceSensitiveFlagSecure() {
    val controller = LocalSensitiveWindowController.current
    val activity = LocalContext.current as? Activity
    DisposableEffect(Unit) {
        controller.onAcquire()
        SecurityGuard.applyFlagSecure(activity, true)
        onDispose {
            controller.onRelease()
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                text = text,
                color = contentColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MetricProgressBar(
    ratio: Float,
    isDanger: Boolean,
    isWarn: Boolean = false,
    height: Dp = 5.dp,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val fillColor = when {
        isDanger -> scheme.error
        isWarn -> scheme.tertiary
        else -> scheme.primary
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(scheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(ratio.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(999.dp))
                .background(fillColor)
        )
    }
}

/** 统一高对比度描边卡片：白底清晰浮于浅灰画布，层次干净利落 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    verticalSpacing: Dp = 8.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(0.8.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content
        )
    }
}

/** 统一卡片头部：左侧语义小图标 + 精练主标题 + 可选右侧徽标/操作 */
@Composable
fun SectionHeader(
    title: String,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconContainer: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(iconContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(14.dp))
                }
            }
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing
            )
        }
    }
}

data class SubTabSpec(
    val label: String,
    val badgeCount: Int = 0,
    val isAlertBadge: Boolean = false,
)

/** 统一胶囊分段子标签栏：高空间利用率、视觉利落统一 */
@Composable
fun CompactSubTabBar(
    tabs: List<SubTabSpec>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = scheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    tabs.forEachIndexed { idx, spec ->
                        val active = idx == selectedIndex
                        Surface(
                            shape = RoundedCornerShape(8.5.dp),
                            color = if (active) scheme.surface else Color.Transparent,
                            border = if (active) BorderStroke(0.6.dp, scheme.outlineVariant.copy(alpha = 0.8f)) else null,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.5.dp))
                                .clickable { onSelect(idx) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = spec.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) scheme.primary else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (spec.badgeCount > 0) {
                                    Spacer(Modifier.width(4.dp))
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (spec.isAlertBadge) scheme.error else scheme.primary
                                    ) {
                                        Text(
                                            text = if (spec.badgeCount > 99) "99+" else "${spec.badgeCount}",
                                            color = if (spec.isAlertBadge) scheme.onError else scheme.onPrimary,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 0.5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.7f))
        }
    }
}

/** 均分等宽指标格：彻底消除参差不齐的小胶囊排版 */
@Composable
fun CompactMetricTile(
    label: String,
    value: String,
    containerColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                fontSize = 10.sp,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 统一反馈消息横幅 */
@Composable
fun FeedbackBanner(
    message: String?,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    if (message.isNullOrBlank()) return
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (isError) scheme.errorContainer else scheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (isError) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = if (isError) scheme.error else scheme.secondary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = message,
                color = if (isError) scheme.onErrorContainer else scheme.onSecondaryContainer,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "关闭",
                    tint = if (isError) scheme.onErrorContainer else scheme.onSecondaryContainer,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** 统一空态卡片 */
@Composable
fun EmptyStateCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector = Icons.Filled.Inbox,
) {
    val scheme = MaterialTheme.colorScheme
    SectionCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * 零落盘高敏证照/凭证双指缩放预览弹窗：
 * - 自动启用 FLAG_SECURE 防截屏/防录屏；
 * - 强制 Coil CachePolicy.DISABLED 禁止落盘缓存，退出即焚。
 */
@Composable
fun SecureImagePreviewDialog(
    imageUrl: String,
    title: String,
    isSensitivePii: Boolean = true,
    onDismiss: () -> Unit,
) {
    if (isSensitivePii) {
        EnforceSensitiveFlagSecure()
    }
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.scrim.copy(alpha = 0.92f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isSensitivePii) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = scheme.inversePrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = title,
                                color = scheme.inverseOnSurface,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            if (isSensitivePii) {
                                Text(
                                    text = "已启用防截屏与内存直读保护（零本地磁盘缓存）",
                                    color = scheme.inverseOnSurface.copy(alpha = 0.75f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭",
                            tint = scheme.inverseOnSurface
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 4f)
                                if (scale > 1f) {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(imageUrl)
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .build(),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY
                            )
                    )
                }
            }
        }
    }
}

object QrBitmapGenerator {
    fun generate(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val pixels = IntArray(sizePx * sizePx)
        val fg = android.graphics.Color.BLACK
        val bg = android.graphics.Color.WHITE
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) fg else bg
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}

fun formatDurationZh(sec: Long): String {
    val d = sec / 86400
    val h = (sec % 86400) / 3600
    val m = (sec % 3600) / 60
    return when {
        d > 0 -> "${d}天${h}时${m}分"
        h > 0 -> "${h}时${m}分"
        else -> "${m}分${sec % 60}秒"
    }
}

/** 紧凑精致可选胶囊（28dp 高，彻底替代默认 48dp 臃肿 FilterChip，主色与全局蓝色体系一致） */
@Composable
fun CompactSelectPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContainerColor: Color = MaterialTheme.colorScheme.primary,
    selectedContentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) selectedContainerColor else scheme.surfaceVariant.copy(alpha = 0.55f),
        border = if (selected) null else BorderStroke(0.6.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) selectedContentColor else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 将服务端返回的相对媒体路径（如 /assets/presets/... 或 /uploads/...）补全为完整 HTTPS 地址 */
fun resolveAdminMediaUrl(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    val origin = BuildConfig.API_BASE_URL.substringBefore("/api/")
    return if (trimmed.startsWith("/")) "$origin$trimmed" else "$origin/$trimmed"
}

/** 将 ISO 时间压缩为紧凑可读格式 MM-dd HH:mm */
fun formatIsoCompact(iso: String?): String {
    if (iso.isNullOrBlank()) return "-"
    val clean = iso.replace("T", " ")
    return if (clean.length >= 16) clean.substring(5, 16) else clean.take(16)
}

fun formatIsoShort(iso: String?): String {
    if (iso.isNullOrBlank()) return "-"
    return iso.replace("T", " ").take(19)
}

fun extractFriendlyError(t: Throwable): String {
    if (t is retrofit2.HttpException) {
        val raw = runCatching { t.response()?.errorBody()?.string() }.getOrNull()
        if (!raw.isNullOrBlank()) {
            val msg = runCatching { org.json.JSONObject(raw).optString("message") }.getOrNull()
            if (!msg.isNullOrBlank()) return msg
        }
        return "服务请求失败（HTTP ${t.code()}）"
    }
    return t.message?.takeIf { it.isNotBlank() } ?: "网络连接异常，请稍后重试"
}

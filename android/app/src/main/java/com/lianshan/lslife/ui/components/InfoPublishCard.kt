package com.qingyuan.lslife.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingyuan.lslife.core.model.Post

private fun formatShowcasePrice(post: Post): String {
    return when (post.priceType.uppercase()) {
        "FREE" -> "免费"
        "NEGOTIABLE" -> "面议"
        "RANGE" -> {
            val min = post.priceMinCents?.let { it / 100.0 }
            val max = post.priceMaxCents?.let { it / 100.0 }
            val unit = post.priceUnit.orEmpty()
            if (min != null && max != null) "¥${min.toInt()}-${max.toInt()}$unit" else "面议"
        }
        else -> {
            val amount = post.price ?: post.priceCents?.let { it / 100.0 }
            if (amount != null && amount > 0) {
                val formatted = if (amount % 1.0 == 0.0) amount.toInt().toString() else String.format(java.util.Locale.US, "%.2f", amount).trimEnd('0').trimEnd('.')
                "¥$formatted${post.priceUnit.orEmpty()}"
            } else {
                "面议"
            }
        }
    }
}

@Composable
fun InfoPublishCard(
    post: Post,
    onClick: () -> Unit = {},
    onPhoneClick: () -> Unit = onClick,
    onChatClick: () -> Unit = onClick
) {
    val scheme = MaterialTheme.colorScheme
    val cover = post.images.firstOrNull()
    val resolvedCover = remember(cover) { resolveMediaUrl(cover) }
    val isPreset = remember(cover) { isPresetCoverUrl(cover) }
    val priceText = remember(post.id, post.price, post.priceType, post.priceCents, post.priceMinCents, post.priceMaxCents, post.priceUnit) {
        formatShowcasePrice(post)
    }
    val locationTag = remember(post.id, post.town, post.district) {
        post.town?.takeIf { it.isNotBlank() }?.replace("街道", "")?.replace("镇", "")
            ?: post.district?.takeIf { it.isNotBlank() }?.replace("壮族瑶族自治", "")?.replace("瑶族自治", "")
            ?: ""
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(com.qingyuan.lslife.ui.theme.Dimens.feedCardRadius),
        color = if (post.isUrgent) scheme.errorContainer.copy(alpha = 0.25f) else scheme.surface,
        border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box {
            Column {
                if (!resolvedCover.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.5f)
                            .clip(RoundedCornerShape(topStart = com.qingyuan.lslife.ui.theme.Dimens.feedCardRadius, topEnd = com.qingyuan.lslife.ui.theme.Dimens.feedCardRadius))
                            .background(scheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = resolvedCover,
                            contentDescription = post.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                        )
                        if (isPreset) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .background(
                                        scheme.scrim.copy(alpha = 0.50f),
                                        RoundedCornerShape(5.dp)
                                    )
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                            ) {
                                Text(
                                    text = "示意图",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.inverseOnSurface
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.5f)
                            .clip(RoundedCornerShape(topStart = com.qingyuan.lslife.ui.theme.Dimens.feedCardRadius, topEnd = com.qingyuan.lslife.ui.theme.Dimens.feedCardRadius))
                            .background(scheme.surfaceVariant.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Image,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                    Text(
                        text = post.title.ifBlank { "同城信息" },
                        fontSize = com.qingyuan.lslife.ui.theme.Dimens.feedTitleText,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp,
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = priceText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (post.priceType == "FREE") scheme.primary else scheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (locationTag.isNotEmpty()) {
                            Text(
                                text = locationTag,
                                fontSize = 10.5.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        GoogleAvatar(url = post.user?.avatar, size = 24.dp)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primaryContainer)
                                    .clickable { onChatClick() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = "私聊",
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(scheme.secondaryContainer)
                                    .clickable { onPhoneClick() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Phone,
                                    contentDescription = "电话",
                                    tint = scheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Badges Overlay
            if (post.isTop || post.isUrgent) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (post.isTop) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(scheme.errorContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "置顶",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onErrorContainer
                            )
                        }
                    }
                    if (post.isUrgent) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(scheme.error)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "急推",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onError
                            )
                        }
                    }
                }
            }
        }
    }
}

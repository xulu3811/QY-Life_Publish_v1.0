package com.qingyuan.lslife.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qingyuan.lslife.core.model.AppVersionInfo

/**
 * 商业级应用内安全 OTA 更新弹窗（严格遵循 M3 动态语义色彩）：
 * - OkHttpClient HTTPS 流式下载 + 实时百分比/体积进度 + SHA-256 验真；
 * - 下载完毕自动弹出系统安装器（若首次缺少「安装未知应用」权限则引导一键授权，返回 App 自动续装）；
 * - 任何异常均展示清晰原因、支持一键重试或备用浏览器直达官方下载页。
 */
@Composable
fun UpdateDialog(
    versionInfo: AppVersionInfo,
    viewModel: UpdateViewModel,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val downloadedBytes by viewModel.downloadedBytes.collectAsStateWithLifecycle()
    val totalBytes by viewModel.totalBytes.collectAsStateWithLifecycle()
    val isDownloading by viewModel.isDownloading.collectAsStateWithLifecycle()
    val downloadedUri by viewModel.downloadedApkUri.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val pendingPermission by viewModel.pendingInstallAfterPermission.collectAsStateWithLifecycle()

    val isForced = versionInfo.isForced

    // 下载完成后自动拉起安装弹窗（或引导开启安装权限）
    LaunchedEffect(downloadedUri) {
        if (downloadedUri != null) {
            viewModel.triggerInstallOrRequestPermission(downloadedUri!!)
        }
    }

    // 从系统「允许安装未知应用」设置页返回后自动拉起安装
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.resumePendingInstallIfPermitted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Dialog(
        onDismissRequest = {
            if (!isForced && !isDownloading) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !isForced && !isDownloading,
            dismissOnClickOutside = !isForced && !isDownloading,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = scheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 顶部品牌视觉区
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(126.dp)
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(70.dp)
                                .clip(CircleShape)
                                .background(scheme.onPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SystemUpdate,
                                contentDescription = "版本更新",
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        Text(
                            text = "v${versionInfo.versionName}",
                            color = scheme.onPrimary.copy(alpha = 0.92f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = if (isForced) "需要更新才能继续使用" else "发现新版本",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            textAlign = TextAlign.Center,
                        )

                        Spacer(Modifier.height(4.dp))

                        if (versionInfo.fileSize != null && versionInfo.fileSize > 0L) {
                            Text(
                                text = "安装包大小：${formatFileSize(versionInfo.fileSize)} · SHA-256 安全校验",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.surfaceVariant,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 150.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(14.dp),
                            ) {
                                Text(
                                    text = "更新内容",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.primary,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                                versionInfo.releaseNotes
                                    .split("\n")
                                    .map { it.trim().trimStart('•', '·', '-', '*', ' ') }
                                    .filter { it.isNotBlank() }
                                    .forEach { line ->
                                        Text(
                                            text = "• $line",
                                            fontSize = 13.sp,
                                            color = scheme.onSurfaceVariant,
                                            lineHeight = 20.sp,
                                        )
                                    }
                            }
                        }

                        if (!errorMessage.isNullOrBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = scheme.errorContainer,
                            ) {
                                Text(
                                    text = errorMessage!!,
                                    fontSize = 12.sp,
                                    color = scheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        } else if (pendingPermission && downloadedUri != null) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = scheme.primaryContainer,
                            ) {
                                Text(
                                    text = "安装包已下载校验完成！请在系统设置中开启「允许安装此来源应用」，开启后点击下方「立即安装」。",
                                    fontSize = 12.sp,
                                    color = scheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        if (isDownloading) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val progress = (downloadProgress.coerceIn(0, 100)) / 100f
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = scheme.primary,
                                    trackColor = scheme.primaryContainer,
                                )
                                Spacer(Modifier.height(8.dp))
                                val sizeDetail = if (totalBytes > 0L) {
                                    "${formatFileSize(downloadedBytes)} / ${formatFileSize(totalBytes)}"
                                } else {
                                    formatFileSize(downloadedBytes)
                                }
                                Text(
                                    text = "正在安全下载 $downloadProgress%（$sizeDetail）",
                                    fontSize = 12.sp,
                                    color = scheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = {},
                                    enabled = false,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Text(
                                        text = "下载中 $downloadProgress%",
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = {
                                    if (downloadedUri != null) {
                                        viewModel.triggerInstallOrRequestPermission(downloadedUri!!)
                                    } else {
                                        viewModel.startDownload(versionInfo.downloadUrl, versionInfo.versionName)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = scheme.primary,
                                    contentColor = scheme.onPrimary,
                                ),
                            ) {
                                Text(
                                    text = when {
                                        downloadedUri != null -> "立即安装 v${versionInfo.versionName}"
                                        !errorMessage.isNullOrBlank() -> "重新下载更新"
                                        else -> "立即更新"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                )
                            }

                            Spacer(Modifier.height(4.dp))
                            TextButton(
                                onClick = { viewModel.openOfficialDownloadPageInBrowser() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp),
                            ) {
                                Text(
                                    text = "改用浏览器打开官方下载页",
                                    color = scheme.primary,
                                    fontSize = 13.sp,
                                )
                            }

                            if (!isForced) {
                                TextButton(
                                    onClick = {
                                        viewModel.dismissUpdate()
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(38.dp),
                                ) {
                                    Text(
                                        text = "稍后再说",
                                        color = scheme.onSurfaceVariant,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}

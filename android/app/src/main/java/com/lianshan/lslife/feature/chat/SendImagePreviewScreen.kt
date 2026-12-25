package com.qingyuan.lslife.feature.chat

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage

@Composable
fun SendImagePreviewScreen(
    uris: List<Uri>,
    onClose: () -> Unit,
    onCropRequest: (index: Int, uri: Uri) -> Unit,
    onSend: (List<Uri>) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { uris.size })
    val scheme = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.scrim),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                AsyncImage(
                    model = uris[page],
                    contentDescription = "预览图片",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .background(scheme.scrim.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = scheme.onPrimary)
                }
                Text(
                    text = "${pagerState.currentPage + 1} / ${uris.size}",
                    color = scheme.onPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.size(48.dp))
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(scheme.scrim.copy(alpha = 0.65f))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable { onCropRequest(pagerState.currentPage, uris[pagerState.currentPage]) }
                        .padding(8.dp),
                ) {
                    Icon(Icons.Filled.Crop, contentDescription = "裁剪", tint = scheme.onPrimary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("编辑裁剪", color = scheme.onPrimary, fontSize = 15.sp)
                }

                Button(
                    onClick = { onSend(uris) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("发送 (${uris.size})", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

package com.qingyuan.lslife.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import androidx.annotation.DrawableRes
import com.qingyuan.lslife.R
import com.qingyuan.lslife.core.utils.LocationHelper
import com.qingyuan.lslife.core.utils.LocationRegionResult
import com.qingyuan.lslife.feature.publish.PublishMomentState
import com.qingyuan.lslife.feature.publish.PublishMomentViewModel
import com.qingyuan.lslife.ui.theme.Dimens
import kotlinx.coroutines.launch

private data class PublishMenuItem(
    val id: String,
    val title: String,
    @DrawableRes val iconRes: Int,
)

private val publishMenuItems = listOf(
    PublishMenuItem("cat_2_service", "家政/护理", R.drawable.ic_category_service),
    PublishMenuItem("cat_3_repair", "便民维修", R.drawable.ic_category_repair),
    PublishMenuItem("cat_4_fresh", "同城生鲜", R.drawable.ic_category_fresh),
    PublishMenuItem("cat_5_rent", "房屋出租", R.drawable.ic_category_rent),
    PublishMenuItem("cat_6_sale", "二手房产", R.drawable.ic_category_sale),
    PublishMenuItem("cat_7_carpool", "拼车", R.drawable.ic_category_carpool),
    PublishMenuItem("cat_8_rental", "租车", R.drawable.ic_category_rental),
    PublishMenuItem("cat_10_life", "吃喝玩乐", R.drawable.ic_category_life),
    PublishMenuItem("cat_9_edu", "教育培训", R.drawable.ic_category_edu),
    PublishMenuItem("cat_1_idle", "个人闲置", R.drawable.ic_category_idle),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublishMenuBottomSheet(
    onDismiss: () -> Unit,
    onNavigateToPublish: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        val pagerState = rememberPagerState(pageCount = { 2 })
        val coroutineScope = rememberCoroutineScope()
        val tabs = listOf("分类发布", "发动态")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Dimens.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TabRow(
                selectedTabIndex = pagerState.currentPage,
                containerColor = scheme.surfaceContainerLow,
                contentColor = scheme.primary,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier
                            .tabIndicatorOffset(tabPositions[pagerState.currentPage])
                            .padding(horizontal = 48.dp)
                            .clip(RoundedCornerShape(50)),
                        height = 3.dp,
                        color = scheme.primary
                    )
                },
                divider = {}
            ) {
                tabs.forEachIndexed { index, title ->
                    val isSelected = pagerState.currentPage == index
                    Tab(
                        selected = isSelected,
                        onClick = {
                            coroutineScope.launch { pagerState.animateScrollToPage(index) }
                        },
                        text = {
                            Text(
                                text = title,
                                fontSize = if (isSelected) 16.sp else 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().height(310.dp)
            ) { page ->
                when (page) {
                    0 -> CommercePublishTab(onDismiss, onNavigateToPublish)
                    1 -> MomentPublishTab(onDismiss)
                }
            }
        }
    }
}

@Composable
private fun CommercePublishTab(
    onDismiss: () -> Unit,
    onNavigateToPublish: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.screenPadding)
    ) {
        Surface(
            shape = RoundedCornerShape(Dimens.cardRadius),
            color = scheme.surface,
            border = androidx.compose.foundation.BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp)) {
                val chunkedItems = publishMenuItems.chunked(5)
                chunkedItems.forEachIndexed { index, rowItems ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        rowItems.forEach { item ->
                            PublishMenuItemBox(item, onDismiss, onNavigateToPublish)
                        }
                        repeat((5 - rowItems.size).coerceAtLeast(0)) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                    if (index < chunkedItems.size - 1) {
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.PublishMenuItemBox(
    item: PublishMenuItem,
    onDismiss: () -> Unit,
    onNavigateToPublish: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                onDismiss()
                onNavigateToPublish(item.id)
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(Dimens.kingkongTileSize),
            shape = RoundedCornerShape(Dimens.tileRadius),
            color = scheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CrispDrawableIcon(
                    resId = item.iconRes,
                    contentDescription = item.title,
                    modifier = Modifier.size(Dimens.kingkongIconSize)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            fontSize = Dimens.gridLabelText,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MomentPublishTab(
    onDismiss: () -> Unit,
    viewModel: PublishMomentViewModel = hiltViewModel()
) {
    val scheme = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var selectedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val aiGenerating by viewModel.aiGenerating.collectAsStateWithLifecycle()

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(3)) { uris ->
        if (uris.isNotEmpty()) {
            selectedImages = (selectedImages + uris).take(3)
        }
    }

    var tempCameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success && tempCameraUri != null && selectedImages.size < 3) {
            selectedImages = selectedImages + tempCameraUri!!
        }
    }

    var showSourceMenu by remember { mutableStateOf(false) }
    var showAddressPicker by remember { mutableStateOf(false) }
    val nodes by viewModel.addressNodes.collectAsStateWithLifecycle()
    val locationRegion by viewModel.locationRegion.collectAsStateWithLifecycle()

    LaunchedEffect(nodes.isNotEmpty()) {
        if (nodes.isNotEmpty() && viewModel.locationRegion.value.isBlank() && LocationHelper.hasLocationPermission(context)) {
            val res = LocationHelper.getCurrentRegion(context, nodes)
            if (res is LocationRegionResult.Success && viewModel.locationRegion.value.isBlank()) {
                viewModel.locationRegion.value = res.region.fullRegion
            }
        }
    }

    LaunchedEffect(uiState) {
        when (uiState) {
            is PublishMomentState.Success -> {
                Toast.makeText(context, "动态发布成功", Toast.LENGTH_SHORT).show()
                viewModel.resetState()
                onDismiss()
            }
            is PublishMomentState.Error -> {
                Toast.makeText(context, (uiState as PublishMomentState.Error).message, Toast.LENGTH_SHORT).show()
                viewModel.resetState()
            }
            else -> {}
        }
    }

    if (showSourceMenu) {
        AlertDialog(
            onDismissRequest = { showSourceMenu = false },
            title = { Text("添加图片") },
            text = { Text("请选择图片来源") },
            confirmButton = {
                TextButton(onClick = {
                    showSourceMenu = false
                    val file = java.io.File(context.cacheDir, "camera_${System.currentTimeMillis()}.jpg")
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    tempCameraUri = uri
                    takePhoto.launch(uri)
                }) { Text("拍摄") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSourceMenu = false
                    pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("相册") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Dimens.lg)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = scheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("分享清远身边新鲜事...", color = scheme.onSurfaceVariant, fontSize = 15.sp) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent
                    )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = { showAddressPicker = true },
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (locationRegion.isBlank()) "添加位置" else locationRegion.split("-").lastOrNull() ?: "添加位置",
                                fontSize = 12.sp,
                                color = scheme.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            viewModel.generateAiDescription(text) { newText ->
                                text = newText
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.secondaryContainer,
                        enabled = text.isNotBlank() && !aiGenerating
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (aiGenerating) {
                                CircularProgressIndicator(modifier = Modifier.size(12.dp), color = scheme.onSecondaryContainer, strokeWidth = 2.dp)
                            } else {
                                Text("✨", fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (aiGenerating) "智能润色中..." else "智能帮你写",
                                fontSize = 12.sp,
                                color = scheme.onSecondaryContainer,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(selectedImages) { uri ->
                Box(modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))) {
                    AsyncImage(
                        model = uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(24.dp)
                            .background(scheme.scrim.copy(alpha = 0.55f), CircleShape)
                            .clickable {
                                selectedImages = selectedImages.filter { it != uri }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "删除", tint = scheme.inverseOnSurface, modifier = Modifier.size(16.dp))
                    }
                }
            }
            if (selectedImages.size < 3) {
                item {
                    Column(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
                            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp))
                            .clickable { showSourceMenu = true },
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "添加图片", tint = scheme.primary, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(4.dp))
                        Text("${selectedImages.size}/3", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = { viewModel.publishMoment(context, text, selectedImages) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            enabled = uiState !is PublishMomentState.Publishing && (text.isNotBlank() || selectedImages.isNotEmpty()),
            colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
            shape = RoundedCornerShape(24.dp)
        ) {
            if (uiState is PublishMomentState.Publishing) {
                CircularProgressIndicator(color = scheme.onPrimary, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                Text("发布", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showAddressPicker) {
        AddressPickerBottomSheet(
            addressNodes = nodes,
            initialRegion = locationRegion,
            onDismissRequest = { showAddressPicker = false },
            onAddressSelected = { selectedRegion ->
                viewModel.locationRegion.value = selectedRegion
            }
        )
    }
}

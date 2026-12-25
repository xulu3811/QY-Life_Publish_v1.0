package com.qingyuan.lslife.ui.components

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyuan.lslife.core.data.AddressNode
import com.qingyuan.lslife.core.utils.LocationHelper
import com.qingyuan.lslife.core.utils.LocationRegionResult
import com.qingyuan.lslife.core.utils.ResolvedRegion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class RegionPickerMode {
    AUTO_LOCATE, // 1. 获取手机位置信息，自动填充地区信息（默认模式）
    MANUAL       // 2. 手动选择地区（四级省-市-县-镇滚轮）
}

private sealed class AutoLocateUiState {
    data object Locating : AutoLocateUiState()
    data class Success(val resolved: ResolvedRegion) : AutoLocateUiState()
    data object PermissionDenied : AutoLocateUiState()
    data object ServiceDisabled : AutoLocateUiState()
    data class Failed(val message: String) : AutoLocateUiState()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddressPickerBottomSheet(
    addressNodes: List<AddressNode>,
    initialRegion: String = "",
    initialMode: RegionPickerMode = RegionPickerMode.AUTO_LOCATE,
    onDismissRequest: () -> Unit,
    onAddressSelected: (String) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(initialMode) }
    var autoLocateState by remember { mutableStateOf<AutoLocateUiState>(AutoLocateUiState.Locating) }
    var hasAutoRequestedPermission by remember { mutableStateOf(false) }
    var permissionDeniedCount by remember { mutableIntStateOf(0) }
    var locateJob by remember { mutableStateOf<Job?>(null) }

    var selectedProvince by remember { mutableStateOf<AddressNode?>(null) }
    var selectedCity by remember { mutableStateOf<AddressNode?>(null) }
    var selectedCounty by remember { mutableStateOf<AddressNode?>(null) }
    var selectedTown by remember { mutableStateOf<AddressNode?>(null) }
    var hasManualOrLocatedSelection by remember { mutableStateOf(false) }

    fun syncManualNodesFromResolved(resolved: ResolvedRegion) {
        if (resolved.province != null) {
            selectedProvince = resolved.province
            selectedCity = resolved.city ?: resolved.province.children?.firstOrNull()
            selectedCounty = resolved.county ?: selectedCity?.children?.firstOrNull()
            selectedTown = resolved.town ?: selectedCounty?.children?.firstOrNull()
            hasManualOrLocatedSelection = true
        }
    }

    fun confirmAndDismiss(regionText: String) {
        onAddressSelected(regionText)
        coroutineScope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() }
    }

    fun runAutoLocate() {
        locateJob?.cancel()
        locateJob = coroutineScope.launch {
            autoLocateState = AutoLocateUiState.Locating
            when (val result = LocationHelper.getCurrentRegion(context, addressNodes)) {
                is LocationRegionResult.Success -> {
                    syncManualNodesFromResolved(result.region)
                    autoLocateState = AutoLocateUiState.Success(result.region)
                }
                LocationRegionResult.PermissionDenied -> {
                    autoLocateState = AutoLocateUiState.PermissionDenied
                }
                LocationRegionResult.LocationServiceDisabled -> {
                    autoLocateState = AutoLocateUiState.ServiceDisabled
                }
                is LocationRegionResult.Failed -> {
                    autoLocateState = AutoLocateUiState.Failed(result.message)
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            permissionDeniedCount = 0
            runAutoLocate()
        } else {
            permissionDeniedCount += 1
            autoLocateState = AutoLocateUiState.PermissionDenied
        }
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (mode == RegionPickerMode.AUTO_LOCATE) {
            if (LocationHelper.hasLocationPermission(context)) {
                permissionDeniedCount = 0
                runAutoLocate()
            } else {
                autoLocateState = AutoLocateUiState.PermissionDenied
            }
        }
    }

    // 初始化手动滚轮的默认节点（优先已选地区，其次默认清远市，不再硬编码从北京市开始）
    LaunchedEffect(addressNodes, initialRegion) {
        if (addressNodes.isNotEmpty() && !hasManualOrLocatedSelection) {
            val matched = if (initialRegion.isNotBlank()) {
                val parsed = LocationHelper.findNodesByRegionString(addressNodes, initialRegion)
                if (parsed.province != null) parsed else LocationHelper.defaultQingyuanNodes(addressNodes)
            } else {
                LocationHelper.defaultQingyuanNodes(addressNodes)
            }
            selectedProvince = matched.province
            selectedCity = matched.city
            selectedCounty = matched.county
            selectedTown = matched.town
        }
    }

    // 进入默认“自动定位”模式时自动拉起权限检查与定位
    LaunchedEffect(mode, addressNodes.isNotEmpty()) {
        if (mode == RegionPickerMode.AUTO_LOCATE && addressNodes.isNotEmpty()) {
            if (autoLocateState !is AutoLocateUiState.Success) {
                if (LocationHelper.hasLocationPermission(context)) {
                    runAutoLocate()
                } else if (!hasAutoRequestedPermission) {
                    hasAutoRequestedPermission = true
                    autoLocateState = AutoLocateUiState.Locating
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                } else {
                    autoLocateState = AutoLocateUiState.PermissionDenied
                }
            }
        }
    }

    val canConfirm = when (mode) {
        RegionPickerMode.AUTO_LOCATE -> autoLocateState is AutoLocateUiState.Success
        RegionPickerMode.MANUAL -> selectedProvince != null
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = scheme.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .navigationBarsPadding()
                .padding(bottom = 20.dp)
        ) {
            // Header with Cancel, Title and Confirm
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    coroutineScope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() }
                }) {
                    Text("取消", color = scheme.onSurfaceVariant, fontSize = 16.sp)
                }

                Text(
                    text = "选择所在地区",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )

                TextButton(
                    enabled = canConfirm,
                    onClick = {
                        when (mode) {
                            RegionPickerMode.AUTO_LOCATE -> {
                                val resolved = (autoLocateState as? AutoLocateUiState.Success)?.resolved
                                if (resolved != null) {
                                    confirmAndDismiss(resolved.fullRegion)
                                }
                            }
                            RegionPickerMode.MANUAL -> {
                                val addressStr = listOfNotNull(
                                    selectedProvince?.name,
                                    selectedCity?.name,
                                    selectedCounty?.name,
                                    selectedTown?.name
                                ).joinToString("-")
                                if (addressStr.isNotBlank()) {
                                    confirmAndDismiss(addressStr)
                                }
                            }
                        }
                    }
                ) {
                    Text(
                        text = "确定",
                        color = if (canConfirm) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.4f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Mode Switcher: 1. 自动定位（默认模式） / 2. 手动选择
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                SegmentedButton(
                    selected = mode == RegionPickerMode.AUTO_LOCATE,
                    onClick = {
                        mode = RegionPickerMode.AUTO_LOCATE
                        if (autoLocateState !is AutoLocateUiState.Success && addressNodes.isNotEmpty()) {
                            if (LocationHelper.hasLocationPermission(context)) {
                                runAutoLocate()
                            } else {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("自动定位", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )

                SegmentedButton(
                    selected = mode == RegionPickerMode.MANUAL,
                    onClick = { mode = RegionPickerMode.MANUAL },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.EditLocationAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("手动选择", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (mode) {
                RegionPickerMode.AUTO_LOCATE -> {
                    AutoLocateModeContent(
                        state = autoLocateState,
                        permissionDeniedCount = permissionDeniedCount,
                        onRetryLocate = { runAutoLocate() },
                        onRequestPermission = {
                            if (permissionDeniedCount >= 2) {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                settingsLauncher.launch(intent)
                            } else {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        onOpenLocationSettings = {
                            settingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        },
                        onSwitchToManual = { mode = RegionPickerMode.MANUAL },
                        onUseLocatedRegion = { region -> confirmAndDismiss(region) }
                    )
                }

                RegionPickerMode.MANUAL -> {
                    ManualWheelModeContent(
                        addressNodes = addressNodes,
                        selectedProvince = selectedProvince,
                        selectedCity = selectedCity,
                        selectedCounty = selectedCounty,
                        selectedTown = selectedTown,
                        onProvinceSelected = { item ->
                            if (item.code != selectedProvince?.code) {
                                hasManualOrLocatedSelection = true
                                selectedProvince = item
                                selectedCity = item.children?.firstOrNull()
                                selectedCounty = selectedCity?.children?.firstOrNull()
                                selectedTown = selectedCounty?.children?.firstOrNull()
                            }
                        },
                        onCitySelected = { item ->
                            if (item.code != selectedCity?.code) {
                                hasManualOrLocatedSelection = true
                                selectedCity = item
                                selectedCounty = item.children?.firstOrNull()
                                selectedTown = selectedCounty?.children?.firstOrNull()
                            }
                        },
                        onCountySelected = { item ->
                            if (item.code != selectedCounty?.code) {
                                hasManualOrLocatedSelection = true
                                selectedCounty = item
                                selectedTown = item.children?.firstOrNull()
                            }
                        },
                        onTownSelected = { item ->
                            if (item.code != selectedTown?.code) {
                                hasManualOrLocatedSelection = true
                                selectedTown = item
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoLocateModeContent(
    state: AutoLocateUiState,
    permissionDeniedCount: Int,
    onRetryLocate: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onSwitchToManual: () -> Unit,
    onUseLocatedRegion: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .heightIn(min = 240.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when (state) {
            is AutoLocateUiState.Locating -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = scheme.primary,
                            strokeWidth = 3.dp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "正在获取手机位置信息...",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "正在自动识别并匹配省、市、县（区）、镇（街道）",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = onSwitchToManual) {
                    Text("不想等待？改为手动选择地区", color = scheme.primary, fontSize = 13.sp)
                }
            }

            is AutoLocateUiState.Success -> {
                val resolved = state.resolved
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.3f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "已自动识别当前手机位置",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = scheme.primary
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = resolved.fullRegion.replace("-", " · "),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )

                        if (resolved.detailAddress.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "定位参考：${resolved.detailAddress}",
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onRetryLocate,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("重新定位", fontSize = 13.sp)
                            }

                            FilledTonalButton(
                                onClick = onSwitchToManual,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.EditLocationAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("手动微调", fontSize = 13.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = { onUseLocatedRegion(resolved.fullRegion) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary
                    )
                ) {
                    Text("自动填充该地区", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            is AutoLocateUiState.PermissionDenied -> {
                AutoLocateFallbackCard(
                    title = "未获得手机定位权限",
                    subtitle = "授权定位权限后即可自动获取并填充当前所在地区，您也可以切换手动选择。",
                    primaryActionLabel = if (permissionDeniedCount >= 2) "前往设置开启" else "授权并定位",
                    onPrimaryAction = onRequestPermission,
                    onSwitchToManual = onSwitchToManual
                )
            }

            is AutoLocateUiState.ServiceDisabled -> {
                AutoLocateFallbackCard(
                    title = "手机定位服务未开启",
                    subtitle = "请先在系统设置中开启位置信息（GPS），或直接切换手动选择地区。",
                    primaryActionLabel = "去开启定位",
                    onPrimaryAction = onOpenLocationSettings,
                    onSwitchToManual = onSwitchToManual
                )
            }

            is AutoLocateUiState.Failed -> {
                AutoLocateFallbackCard(
                    title = "自动定位暂未成功",
                    subtitle = state.message,
                    primaryActionLabel = "重新定位",
                    onPrimaryAction = onRetryLocate,
                    onSwitchToManual = onSwitchToManual
                )
            }
        }
    }
}

@Composable
private fun AutoLocateFallbackCard(
    title: String,
    subtitle: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    onSwitchToManual: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.LocationOff,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onSwitchToManual,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("手动选择", fontSize = 14.sp)
                }
                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(primaryActionLabel, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ManualWheelModeContent(
    addressNodes: List<AddressNode>,
    selectedProvince: AddressNode?,
    selectedCity: AddressNode?,
    selectedCounty: AddressNode?,
    selectedTown: AddressNode?,
    onProvinceSelected: (AddressNode) -> Unit,
    onCitySelected: (AddressNode) -> Unit,
    onCountySelected: (AddressNode) -> Unit,
    onTownSelected: (AddressNode) -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    if (addressNodes.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = scheme.primary,
                    strokeWidth = 2.5.dp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "正在加载省市县镇地区数据...",
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val previewText = listOfNotNull(
        selectedProvince?.name,
        selectedCity?.name,
        selectedCounty?.name,
        selectedTown?.name
    ).joinToString(" · ")

    if (previewText.isNotBlank()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(12.dp),
            color = scheme.surfaceContainerLow
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.LocationOn,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = previewText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    val cityNodes = selectedProvince?.children.orEmpty()
    val countyNodes = selectedCity?.children.orEmpty()
    val townNodes = selectedCounty?.children.orEmpty()

    val provinceIndex = addressNodes.indexOfFirst { it.code == selectedProvince?.code }.coerceAtLeast(0)
    val cityIndex = cityNodes.indexOfFirst { it.code == selectedCity?.code }.coerceAtLeast(0)
    val countyIndex = countyNodes.indexOfFirst { it.code == selectedCounty?.code }.coerceAtLeast(0)
    val townIndex = townNodes.indexOfFirst { it.code == selectedTown?.code }.coerceAtLeast(0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        WheelPicker(
            modifier = Modifier.weight(1f),
            items = addressNodes,
            startIndex = provinceIndex,
            itemToString = { it.name },
            onItemSelected = { _, item -> onProvinceSelected(item) }
        )

        if (cityNodes.isNotEmpty()) {
            WheelPicker(
                modifier = Modifier.weight(1f),
                items = cityNodes,
                startIndex = cityIndex,
                itemToString = { it.name },
                onItemSelected = { _, item -> onCitySelected(item) }
            )
        }

        if (countyNodes.isNotEmpty()) {
            WheelPicker(
                modifier = Modifier.weight(1f),
                items = countyNodes,
                startIndex = countyIndex,
                itemToString = { it.name },
                onItemSelected = { _, item -> onCountySelected(item) }
            )
        }

        if (townNodes.isNotEmpty()) {
            WheelPicker(
                modifier = Modifier.weight(1f),
                items = townNodes,
                startIndex = townIndex,
                itemToString = { it.name },
                onItemSelected = { _, item -> onTownSelected(item) }
            )
        }
    }
}

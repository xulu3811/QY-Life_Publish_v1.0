package com.qingyuan.lslife.admin.feature.ops

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.admin.core.data.AdminLiveRepository
import com.qingyuan.lslife.admin.core.model.*
import com.qingyuan.lslife.admin.core.network.AdminApiService
import com.qingyuan.lslife.admin.core.security.BiometricLockManager
import com.qingyuan.lslife.admin.ui.components.CompactMetricTile
import com.qingyuan.lslife.admin.ui.components.CompactSubTabBar
import com.qingyuan.lslife.admin.ui.components.FeedbackBanner
import com.qingyuan.lslife.admin.ui.components.MetricProgressBar
import com.qingyuan.lslife.admin.ui.components.SectionCard
import com.qingyuan.lslife.admin.ui.components.SectionHeader
import com.qingyuan.lslife.admin.ui.components.StatusPill
import com.qingyuan.lslife.admin.ui.components.SubTabSpec
import com.qingyuan.lslife.admin.ui.components.extractFriendlyError
import com.qingyuan.lslife.admin.ui.components.formatDurationZh
import com.qingyuan.lslife.admin.ui.components.formatIsoShort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.Locale
import javax.inject.Inject

data class OpsUiState(
    val loading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val serverResp: ServerSecurityResponse? = null,
    val serviceResp: ServiceStatusResponse? = null,
    val alertsSummary: OpsAlertsSummary? = null,
    val rules: OpsAlertRules? = null,
    val logSource: String = "api_errors",
    val logLevel: String = "ALL",
    val logKeyword: String = "",
    val logsResp: OpsLogsResponse? = null,
)

@HiltViewModel
class OpsViewModel @Inject constructor(
    private val api: AdminApiService,
    private val liveRepo: AdminLiveRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        liveRepo.snapshot.value.let { snap ->
            OpsUiState(
                loading = false,
                serverResp = snap.serverResp,
                serviceResp = snap.serviceResp,
                alertsSummary = snap.alertsSummary,
                rules = snap.serverResp?.rules ?: snap.serviceResp?.rules,
            )
        }
    )
    val state: StateFlow<OpsUiState> = _state.asStateFlow()

    init {
        // 直接订阅全局实时快照：与驾驶舱共享同一份宿主机/服务/告警流，切换运维页 0ms 出图、15秒后台静默自刷新
        viewModelScope.launch {
            liveRepo.snapshot.collect { snap ->
                _state.value = _state.value.copy(
                    serverResp = snap.serverResp ?: _state.value.serverResp,
                    serviceResp = snap.serviceResp ?: _state.value.serviceResp,
                    alertsSummary = snap.alertsSummary ?: _state.value.alertsSummary,
                    rules = snap.serverResp?.rules ?: snap.serviceResp?.rules ?: _state.value.rules,
                )
            }
        }
        viewModelScope.launch {
            liveRepo.manualRefreshing.collect { refreshing ->
                if (!refreshing && _state.value.loading) {
                    _state.value = _state.value.copy(loading = false)
                }
            }
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, isError = false)
    }

    fun refreshAll(manual: Boolean = false) {
        if (manual) {
            _state.value = _state.value.copy(loading = true)
            liveRepo.syncCoreSilently(force = true, showManualSpinner = true)
        } else {
            liveRepo.syncCoreSilently(force = false, showManualSpinner = false)
        }
    }

    fun loadLogs(source: String = _state.value.logSource, level: String = _state.value.logLevel, keyword: String = _state.value.logKeyword) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, logSource = source, logLevel = level, logKeyword = keyword)
            runCatching {
                val data = api.getOpsLogs(source = source, lines = 120, keyword = keyword, level = level).data
                _state.value = _state.value.copy(loading = false, logsResp = data)
            }.onFailure { err ->
                _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
            }
        }
    }

    fun resetPm2(onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.resetPm2Counters() }
                .onSuccess { res ->
                    _state.value = _state.value.copy(loading = false, message = res.message.ifBlank { "PM2 重启计数器已归零" }, isError = false)
                    refreshAll()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun saveRules(rules: OpsAlertRules, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.updateOpsRules(rules) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(
                        loading = false,
                        rules = res.data ?: rules,
                        message = res.message.ifBlank { "预警阈值已保存生效" },
                        isError = false
                    )
                    refreshAll()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun ackAlert(id: String, onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { api.ackAlert(id) }
                .onSuccess {
                    _state.value = _state.value.copy(message = "告警已确认处理", isError = false)
                    refreshAll()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun ackAllAlerts(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { api.ackAllAlerts() }
                .onSuccess { res ->
                    _state.value = _state.value.copy(message = res.message.ifBlank { "已确认全部告警" }, isError = false)
                    refreshAll()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun clearHistory(scope: String, onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { api.clearAlertHistory(scope = scope) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(message = res.message.ifBlank { "历史预警已清理" }, isError = false)
                    refreshAll()
                    onDone()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(message = extractFriendlyError(err), isError = true)
                }
        }
    }
}

@Composable
fun OpsScreen(
    selectedSubTab: Int,
    onSubTabChange: (Int) -> Unit,
    onRefreshBadges: () -> Unit,
    viewModel: OpsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    LaunchedEffect(Unit) {
        // 仅静默增量保鲜，绝不显示进度条或清空已有数据
        viewModel.refreshAll(manual = false)
    }
    LaunchedEffect(selectedSubTab) {
        if (selectedSubTab == 2 && state.logsResp == null) {
            viewModel.loadLogs()
        }
    }

    val tabs = listOf(
        SubTabSpec("服务器安全", state.serverResp?.alerts?.size ?: 0, isAlertBadge = true),
        SubTabSpec("程序服务", state.serviceResp?.alerts?.size ?: 0, isAlertBadge = true),
        SubTabSpec("预警与日志", state.alertsSummary?.activeCount ?: 0, isAlertBadge = true),
    )

    Column(modifier = Modifier.fillMaxSize()) {
        CompactSubTabBar(
            tabs = tabs,
            selectedIndex = selectedSubTab.coerceIn(0, 2),
            onSelect = onSubTabChange
        )

        FeedbackBanner(
            message = state.message,
            isError = state.isError,
            onDismiss = { viewModel.clearMessage() }
        )

        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
        }

        when (selectedSubTab) {
            0 -> ServerSecurityTab(
                resp = state.serverResp,
                onRefresh = { viewModel.refreshAll(manual = true); onRefreshBadges() }
            )
            1 -> ServiceStatusTab(
                resp = state.serviceResp,
                onRefresh = { viewModel.refreshAll(manual = true); onRefreshBadges() },
                onResetPm2 = {
                    val action = { viewModel.resetPm2(onRefreshBadges) }
                    if (activity != null) {
                        BiometricLockManager.authenticate(
                            activity = activity,
                            title = "重置 PM2 重启计数",
                            subtitle = "验证身份以执行 pm2 reset qylife-api 并归零计数器",
                            onSuccess = action,
                            onError = {}
                        )
                    } else action()
                },
                onOpenPm2Logs = {
                    onSubTabChange(2)
                    viewModel.loadLogs(source = "pm2_error")
                }
            )
            2 -> AlertsAndLogsTab(
                state = state,
                onSaveRules = { r -> viewModel.saveRules(r, onRefreshBadges) },
                onAck = { id -> viewModel.ackAlert(id, onRefreshBadges) },
                onAckAll = { viewModel.ackAllAlerts(onRefreshBadges) },
                onClearHistory = { scope -> viewModel.clearHistory(scope, onRefreshBadges) },
                onQueryLogs = { src, lvl, kw -> viewModel.loadLogs(src, lvl, kw) },
                onShareLogs = { content, source ->
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "qylife-$source.log")
                        putExtra(Intent.EXTRA_TEXT, content)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "导出脱敏日志"))
                }
            )
        }
    }
}

@Composable
private fun ServerSecurityTab(
    resp: ServerSecurityResponse?,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val snap = resp?.snapshot
    var portsExpanded by remember { mutableStateOf(true) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (resp != null && resp.alerts.isNotEmpty()) {
            item { ActiveAlertsBannerCard("服务器安全预警", resp.alerts) }
        }

        // 1. 宿主机核心概览 + 3列紧凑资源卡（高信息密度）
        item {
            SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 9.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Computer, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(17.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                snap?.hostname ?: "正在采集宿主机...",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${snap?.platform ?: "-"} · 运行 ${snap?.let { formatDurationZh(it.uptimeSeconds) } ?: "-"}",
                                fontSize = 10.5.sp,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = scheme.primary, modifier = Modifier.size(18.dp))
                    }
                }

                if (snap != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        OpsResourceTile(
                            title = "CPU",
                            pctText = "${snap.cpu.usagePct}%",
                            sub = "${snap.cpu.cores}核 · 载${snap.cpu.load1m}",
                            ratio = (snap.cpu.usagePct / 100.0).toFloat(),
                            isDanger = snap.cpu.loadPerCore >= 2.5,
                            isWarn = snap.cpu.loadPerCore >= 1.5,
                            modifier = Modifier.weight(1f)
                        )
                        OpsResourceTile(
                            title = "内存",
                            pctText = "${snap.memory.usagePct}%",
                            sub = "${snap.memory.usedMb}/${snap.memory.totalMb}M",
                            ratio = (snap.memory.usagePct / 100.0).toFloat(),
                            isDanger = snap.memory.usagePct >= 92,
                            isWarn = snap.memory.usagePct >= 80,
                            modifier = Modifier.weight(1f)
                        )
                        OpsResourceTile(
                            title = "磁盘",
                            pctText = "${snap.disk.usagePct}%",
                            sub = "剩 ${snap.disk.freeGb}GB",
                            ratio = (snap.disk.usagePct / 100.0).toFloat(),
                            isDanger = snap.disk.usagePct >= 90,
                            isWarn = snap.disk.usagePct >= 80,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // 网络吞吐精简底条
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = scheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("入站 ${snap.network.rxMb} MB", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                            Text("出站 ${snap.network.txMb} MB", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                            Text(
                                "TCP 活跃 ${snap.network.establishedTcp}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (snap != null) {
            // 2. 守护进程 3×2 紧凑矩阵（节省 50% 垂直空间）
            item {
                val activeCount = snap.daemons.count { it.active }
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                    SectionHeader(
                        title = "系统守护进程探活",
                        icon = Icons.Filled.Dns,
                        iconTint = scheme.secondary,
                        iconContainer = scheme.secondaryContainer.copy(alpha = 0.7f),
                        trailing = {
                            StatusPill(
                                text = "$activeCount/${snap.daemons.size} 在线",
                                containerColor = if (activeCount == snap.daemons.size) scheme.secondaryContainer else scheme.errorContainer,
                                contentColor = if (activeCount == snap.daemons.size) scheme.onSecondaryContainer else scheme.onErrorContainer
                            )
                        }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        snap.daemons.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowItems.forEach { d ->
                                    val shortName = d.name.removeSuffix("-server")
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (d.active) scheme.secondaryContainer.copy(alpha = 0.55f) else scheme.errorContainer,
                                        border = BorderStroke(
                                            0.6.dp,
                                            (if (d.active) scheme.secondary else scheme.error).copy(alpha = 0.25f)
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.5.dp)
                                                    .clip(CircleShape)
                                                    .background(if (d.active) scheme.secondary else scheme.error)
                                            )
                                            Text(
                                                text = shortName,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.5.sp,
                                                color = if (d.active) scheme.onSecondaryContainer else scheme.onErrorContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 3. 端口暴露风险审计（紧凑对齐表 + 可折叠）
            item {
                val highRisk = snap.listeningPorts.count { it.risk == "HIGH" }
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 6.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { portsExpanded = !portsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader(
                            title = "端口暴露审计 (${snap.listeningPorts.size})",
                            icon = Icons.Filled.Lan,
                            trailing = {
                                StatusPill(
                                    text = if (highRisk > 0) "高危 $highRisk" else "零公网泄漏",
                                    containerColor = if (highRisk > 0) scheme.errorContainer else scheme.secondaryContainer,
                                    contentColor = if (highRisk > 0) scheme.onErrorContainer else scheme.onSecondaryContainer
                                )
                                Icon(
                                    if (portsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }

                    if (portsExpanded) {
                        Column {
                            snap.listeningPorts.forEachIndexed { idx, p ->
                                if (idx > 0) {
                                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.65f))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (p.risk == "HIGH") scheme.errorContainer else scheme.primaryContainer.copy(alpha = 0.55f),
                                        modifier = Modifier.width(52.dp)
                                    ) {
                                        Text(
                                            text = ":${p.port}",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp,
                                            color = if (p.risk == "HIGH") scheme.onErrorContainer else scheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp),
                                            maxLines = 1
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = p.serviceHint,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = p.address,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    StatusPill(
                                        text = if (p.risk == "HIGH") "高危暴露" else if (p.exposure == "LOCAL") "本地回环" else "标准公网",
                                        containerColor = if (p.risk == "HIGH") scheme.errorContainer else if (p.exposure == "LOCAL") scheme.surfaceVariant else scheme.primaryContainer.copy(alpha = 0.45f),
                                        contentColor = if (p.risk == "HIGH") scheme.onErrorContainer else if (p.exposure == "LOCAL") scheme.onSurfaceVariant else scheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. SSH 入侵拦截与 Fail2Ban（3列均分指标 + 攻击条形图）
            item {
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                    SectionHeader(
                        title = "SSH 入侵拦截与 Fail2Ban",
                        icon = Icons.Filled.Security,
                        iconTint = scheme.error,
                        iconContainer = scheme.errorContainer.copy(alpha = 0.65f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        CompactMetricTile(
                            label = "24h 失败尝试",
                            value = "${snap.intrusion.sshFailed24h}",
                            containerColor = scheme.tertiaryContainer.copy(alpha = 0.65f),
                            valueColor = scheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "1h 爆破告警",
                            value = "${snap.intrusion.sshFailed1h}",
                            containerColor = scheme.errorContainer.copy(alpha = 0.7f),
                            valueColor = scheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "24h 自动封禁",
                            value = "${snap.intrusion.fail2banBans24h}",
                            containerColor = scheme.primaryContainer.copy(alpha = 0.65f),
                            valueColor = scheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (snap.intrusion.topAttackIps.isNotEmpty()) {
                        val maxHits = snap.intrusion.topAttackIps.maxOf { it.count }.coerceAtLeast(1)
                        Text("高频攻击源 IP Top 5", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            snap.intrusion.topAttackIps.take(5).forEach { ip ->
                                val ratio = (ip.count.toFloat() / maxHits).coerceIn(0.06f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(scheme.surfaceVariant.copy(alpha = 0.35f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(ratio)
                                            .matchParentSize()
                                            .background(scheme.errorContainer.copy(alpha = 0.55f))
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 9.dp, vertical = 5.5.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(ip.ip, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                        Text("${ip.count} 次拦截", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = scheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceStatusTab(
    resp: ServiceStatusResponse?,
    onRefresh: () -> Unit,
    onResetPm2: () -> Unit,
    onOpenPm2Logs: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val snap = resp?.snapshot

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (resp != null && resp.alerts.isNotEmpty()) {
            item { ActiveAlertsBannerCard("程序服务故障预警", resp.alerts) }
        }

        if (snap != null) {
            // 1. qylife-api 核心进程英雄卡
            item {
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                    SectionHeader(
                        title = "qylife-api (${snap.api.nodeVersion})",
                        icon = Icons.Filled.Memory,
                        trailing = {
                            StatusPill(
                                text = "PID ${snap.api.pid}",
                                containerColor = scheme.secondaryContainer,
                                contentColor = scheme.onSecondaryContainer,
                                dotColor = scheme.secondary
                            )
                            IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = scheme.primary, modifier = Modifier.size(17.dp))
                            }
                        }
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("V8 堆内存 ${snap.api.heapUsedMb} / ${snap.api.heapLimitMb} MB", fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
                            Text("${snap.api.heapUsagePct}%", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        MetricProgressBar(
                            ratio = (snap.api.heapUsagePct / 100.0).toFloat(),
                            isDanger = snap.api.heapUsagePct >= 85,
                            isWarn = snap.api.heapUsagePct >= 70,
                            height = 5.dp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactMetricTile(
                            label = "RSS 驻留",
                            value = "${snap.api.rssMb}MB",
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            valueColor = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "事件循环延迟",
                            value = "${snap.api.eventLoopLagMs}ms",
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            valueColor = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "PM2 崩溃/重启",
                            value = "${snap.api.pm2.unstableRestarts}/${snap.api.pm2.restarts}",
                            containerColor = if (snap.api.pm2.unstableRestarts > 0) scheme.errorContainer else scheme.secondaryContainer.copy(alpha = 0.55f),
                            valueColor = if (snap.api.pm2.unstableRestarts > 0) scheme.error else scheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        "运行 ${formatDurationZh(snap.api.uptimeSeconds)} · 入口 ${snap.api.pm2.execPath}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenPm2Logs,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(35.dp)
                        ) {
                            Text("PM2 错误日志", fontSize = 12.sp)
                        }
                        FilledTonalButton(
                            onClick = onResetPm2,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(35.dp)
                        ) {
                            Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("重置 PM2 计数", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2. 并排 2 列中间件状态卡（PostgreSQL | Redis）
            item {
                val totalOps = snap.redis.keyspaceHits + snap.redis.keyspaceMisses
                val hitPct = if (totalOps > 0) String.format(Locale.US, "%.1f%%", snap.redis.keyspaceHits * 100.0 / totalOps) else "100%"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SectionCard(
                        contentPadding = PaddingValues(11.dp),
                        verticalSpacing = 6.dp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Storage, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(15.dp))
                                Text("PostgreSQL", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            StatusPill(
                                text = if (snap.postgres.available) "${snap.postgres.latencyMs}ms" else "离线",
                                containerColor = if (snap.postgres.available) scheme.secondaryContainer else scheme.errorContainer,
                                contentColor = if (snap.postgres.available) scheme.onSecondaryContainer else scheme.onErrorContainer,
                                dotColor = if (snap.postgres.available) scheme.secondary else scheme.error
                            )
                        }
                        KvMiniLine("体积 / 连接", "${snap.postgres.databaseSizeMb ?: "-"}M · ${snap.postgres.activeConnections ?: "-"}")
                        KvMiniLine("用户 / 帖子", "${snap.postgres.counts.users} / ${snap.postgres.counts.posts}")
                        KvMiniLine("订单 / 消息", "${snap.postgres.counts.orders} / ${snap.postgres.counts.messages}")
                    }

                    SectionCard(
                        contentPadding = PaddingValues(11.dp),
                        verticalSpacing = 6.dp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Dns, contentDescription = null, tint = scheme.tertiary, modifier = Modifier.size(15.dp))
                                Text("Redis", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            StatusPill(
                                text = if (snap.redis.available) "${snap.redis.latencyMs}ms" else "降级",
                                containerColor = if (snap.redis.available) scheme.secondaryContainer else scheme.tertiaryContainer,
                                contentColor = if (snap.redis.available) scheme.onSecondaryContainer else scheme.onTertiaryContainer,
                                dotColor = if (snap.redis.available) scheme.secondary else scheme.tertiary
                            )
                        }
                        KvMiniLine("内存 / 连接", "${snap.redis.usedMemoryHuman} · ${snap.redis.connectedClients}")
                        KvMiniLine("缓存 Keys", "${snap.redis.dbSize}")
                        KvMiniLine("命中率", hitPct)
                    }
                }
            }

            // 3. Nginx HTTPS / TLS 与近 15 分钟 HTTP 指标卡
            item {
                SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                    SectionHeader(
                        title = "Nginx HTTPS 与 15m 流量",
                        icon = Icons.Filled.Lock,
                        iconTint = scheme.secondary,
                        iconContainer = scheme.secondaryContainer.copy(alpha = 0.7f),
                        trailing = {
                            StatusPill(
                                text = "TLS 剩 ${snap.nginx.tls.daysRemaining ?: "-"} 天",
                                containerColor = if ((snap.nginx.tls.daysRemaining ?: 999) <= 30) scheme.errorContainer else scheme.secondaryContainer,
                                contentColor = if ((snap.nginx.tls.daysRemaining ?: 999) <= 30) scheme.onErrorContainer else scheme.onSecondaryContainer
                            )
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactMetricTile(
                            label = "15m 总请求",
                            value = "${snap.http.window15mRequests}",
                            containerColor = scheme.primaryContainer.copy(alpha = 0.55f),
                            valueColor = scheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "2xx 成功",
                            value = "${snap.http.window15m2xx}",
                            containerColor = scheme.secondaryContainer.copy(alpha = 0.55f),
                            valueColor = scheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "4xx/5xx",
                            value = "${snap.http.window15m4xx}/${snap.http.window15m5xx}",
                            containerColor = if (snap.http.window15m5xx > 0) scheme.errorContainer else scheme.surfaceVariant.copy(alpha = 0.55f),
                            valueColor = if (snap.http.window15m5xx > 0) scheme.error else scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "P95 延迟",
                            value = "${snap.http.p95LatencyMs}ms",
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            valueColor = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        "Nginx ${snap.nginx.status} · 5xx 率 ${snap.http.error5xxRatePct}% · 证书到期 ${snap.nginx.tls.validTo}",
                        fontSize = 10.5.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AlertsAndLogsTab(
    state: OpsUiState,
    onSaveRules: (OpsAlertRules) -> Unit,
    onAck: (String) -> Unit,
    onAckAll: () -> Unit,
    onClearHistory: (String) -> Unit,
    onQueryLogs: (String, String, String) -> Unit,
    onShareLogs: (String, String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var editRules by remember(state.rules) { mutableStateOf(state.rules ?: OpsAlertRules()) }
    var rulesExpanded by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf(state.logKeyword) }
    val logSources = listOf(
        "api_errors" to "API 异常",
        "pm2_error" to "PM2 错误",
        "pm2_out" to "PM2 运行",
        "auth" to "SSH 鉴权",
        "fail2ban" to "Fail2Ban",
        "nginx_error" to "Nginx 错误",
        "admin_audit" to "审计日志",
    )

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 可折叠预警阈值策略卡（默认折叠不抢占日志视野）
        item {
            SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { rulesExpanded = !rulesExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = "故障预警阈值策略",
                        icon = Icons.Filled.Tune,
                        trailing = {
                            Text(
                                if (rulesExpanded) "收起" else "调整",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary
                            )
                            Icon(
                                if (rulesExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
                if (!rulesExpanded) {
                    Text(
                        "内存≥${editRules.memUsageWarnPct.toInt()}% · 磁盘≥${editRules.diskUsageWarnPct.toInt()}% · V8堆≥${editRules.heapUsageWarnPct.toInt()}% · DB≥${editRules.dbLatencyWarnMs}ms · SSH≥${editRules.sshFail1hWarn}/h",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        NumField("内存%", editRules.memUsageWarnPct.toInt().toString(), Modifier.weight(1f)) { v ->
                            v.toDoubleOrNull()?.let { editRules = editRules.copy(memUsageWarnPct = it) }
                        }
                        NumField("磁盘%", editRules.diskUsageWarnPct.toInt().toString(), Modifier.weight(1f)) { v ->
                            v.toDoubleOrNull()?.let { editRules = editRules.copy(diskUsageWarnPct = it) }
                        }
                        NumField("V8堆%", editRules.heapUsageWarnPct.toInt().toString(), Modifier.weight(1f)) { v ->
                            v.toDoubleOrNull()?.let { editRules = editRules.copy(heapUsageWarnPct = it) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        NumField("DB ms", editRules.dbLatencyWarnMs.toString(), Modifier.weight(1f)) { v ->
                            v.toIntOrNull()?.let { editRules = editRules.copy(dbLatencyWarnMs = it) }
                        }
                        NumField("PM2次", editRules.pm2RestartsWarn.toString(), Modifier.weight(1f)) { v ->
                            v.toIntOrNull()?.let { editRules = editRules.copy(pm2RestartsWarn = it) }
                        }
                        NumField("SSH/h", editRules.sshFail1hWarn.toString(), Modifier.weight(1f)) { v ->
                            v.toIntOrNull()?.let { editRules = editRules.copy(sshFail1hWarn = it) }
                        }
                    }
                    Button(
                        onClick = {
                            onSaveRules(editRules)
                            rulesExpanded = false
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) { Text("保存预警阈值配置", fontSize = 12.sp) }
                }
            }
        }

        // 2. 历史预警流水
        item {
            val history = state.alertsSummary?.history ?: emptyList()
            SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 7.dp) {
                SectionHeader(
                    title = "历史预警流水 (${history.size})",
                    icon = Icons.Filled.Warning,
                    iconTint = scheme.tertiary,
                    iconContainer = scheme.tertiaryContainer.copy(alpha = 0.7f),
                    trailing = {
                        if (history.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = scheme.secondaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable(onClick = onAckAll)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = scheme.secondary, modifier = Modifier.size(12.dp))
                                    Text("全确认", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSecondaryContainer)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = scheme.surfaceVariant,
                                modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable { onClearHistory("acknowledged") }
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                                    Text("清已确认", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                )
                if (history.isEmpty()) {
                    Text("当前无历史故障预警记录", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                } else {
                    Column {
                        history.take(15).forEachIndexed { idx, h ->
                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(h.title, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${formatIsoShort(h.triggeredAt)} · ${h.metricValue} / ${h.threshold}", fontSize = 10.5.sp, color = scheme.onSurfaceVariant)
                                }
                                if (h.acknowledged) {
                                    StatusPill("已确认", scheme.secondaryContainer, scheme.onSecondaryContainer)
                                } else {
                                    FilledTonalButton(
                                        onClick = { onAck(h.id) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) { Text("确认", fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. 脱敏实时日志终端（单行横滑源芯片，拒绝锯齿换行）
        item {
            SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                SectionHeader(
                    title = "安全脱敏日志终端",
                    icon = Icons.Filled.Terminal,
                    trailing = {
                        IconButton(
                            onClick = {
                                val lines = state.logsResp?.lines ?: emptyList()
                                if (lines.isNotEmpty()) onShareLogs(lines.joinToString("\n"), state.logSource)
                            },
                            modifier = Modifier.size(28.dp)
                        ) { Icon(Icons.Filled.Share, contentDescription = "导出分享", tint = scheme.primary, modifier = Modifier.size(17.dp)) }
                    }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(logSources) { (key, label) ->
                        FilterChip(
                            selected = state.logSource == key,
                            onClick = { onQueryLogs(key, state.logLevel, keyword) },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = { Text("按关键词过滤脱敏日志...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onQueryLogs(state.logSource, state.logLevel, keyword) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("查询", fontSize = 12.sp)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = scheme.inverseSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val lines = state.logsResp?.lines ?: listOf("点击上方日志源拉取实时脱敏日志...")
                        lines.take(45).forEach { line ->
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = scheme.inverseOnSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveAlertsBannerCard(title: String, alerts: List<OpsAlertItem>) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.errorContainer,
        border = BorderStroke(0.8.dp, scheme.error.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = scheme.error, modifier = Modifier.size(16.dp))
                Text("$title（${alerts.size} 条）", fontWeight = FontWeight.Bold, color = scheme.onErrorContainer, fontSize = 13.sp)
            }
            alerts.forEach { a ->
                Text("• ${a.title}：${a.detail}", fontSize = 11.5.sp, color = scheme.onErrorContainer)
            }
        }
    }
}

@Composable
private fun OpsResourceTile(
    title: String,
    pctText: String,
    sub: String,
    ratio: Float,
    isDanger: Boolean,
    isWarn: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val pctColor = when {
        isDanger -> scheme.error
        isWarn -> scheme.tertiary
        else -> scheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = scheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant)
                Text(pctText, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = pctColor)
            }
            MetricProgressBar(ratio = ratio, isDanger = isDanger, isWarn = isWarn, height = 4.5.dp)
            Text(sub, fontSize = 9.5.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun KvMiniLine(label: String, value: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 10.5.sp, color = scheme.onSurfaceVariant)
        Text(value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1)
    }
}

@Composable
private fun NumField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 10.5.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier
    )
}

package com.qingyuan.lslife.admin.feature.security

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.qingyuan.lslife.admin.core.security.DeviceSecurityReport
import com.qingyuan.lslife.admin.ui.components.CompactMetricTile
import com.qingyuan.lslife.admin.ui.components.CompactSubTabBar
import com.qingyuan.lslife.admin.ui.components.FeedbackBanner
import com.qingyuan.lslife.admin.ui.components.SectionCard
import com.qingyuan.lslife.admin.ui.components.SectionHeader
import com.qingyuan.lslife.admin.ui.components.StatusPill
import com.qingyuan.lslife.admin.ui.components.SubTabSpec
import com.qingyuan.lslife.admin.ui.components.extractFriendlyError
import com.qingyuan.lslife.admin.ui.components.formatIsoShort
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SecurityGuardUiState(
    val loading: Boolean = false,
    val scanning: Boolean = false,
    val cleaning: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val latestScan: SecurityScanReportDto? = null,
    val scanHistory: List<SecurityScanReportDto> = emptyList(),
    val optimizePreview: SystemOptimizationPreviewDto? = null,
    val lastCleanupResult: CleanupExecutionResultDto? = null,
    val selectedCleanupIds: Set<String> = setOf("npm_cache", "tmp_files", "db_vacuum_cleanup"),
    val logSource: String = "web_threats",
    val logKeyword: String = "",
    val logsResp: ServerSecurityLogsDto? = null,
)

@HiltViewModel
class SecurityGuardViewModel @Inject constructor(
    private val api: AdminApiService,
    private val liveRepo: AdminLiveRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        liveRepo.snapshot.value.securityOverview.let { d ->
            if (d != null) {
                val rec = d.optimizePreview.targets
                    .filter { it.recommended }
                    .map { it.id }
                    .toSet()
                    .ifEmpty { setOf("npm_cache", "db_vacuum_cleanup") }
                SecurityGuardUiState(
                    latestScan = d.latestScan,
                    scanHistory = d.scanHistory,
                    optimizePreview = d.optimizePreview,
                    selectedCleanupIds = rec,
                )
            } else {
                SecurityGuardUiState()
            }
        }
    )
    val state: StateFlow<SecurityGuardUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            liveRepo.snapshot.collect { snap ->
                val d = snap.securityOverview ?: return@collect
                _state.value = _state.value.copy(
                    latestScan = d.latestScan ?: _state.value.latestScan,
                    scanHistory = d.scanHistory.ifEmpty { _state.value.scanHistory },
                    optimizePreview = d.optimizePreview,
                )
            }
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, isError = false)
    }

    fun loadOverview(silent: Boolean = false) {
        val hasCache = _state.value.latestScan != null || _state.value.optimizePreview != null
        viewModelScope.launch {
            if (!silent || !hasCache) {
                _state.value = _state.value.copy(loading = true)
            }
            runCatching { api.getSecurityCenterOverview().data }
                .onSuccess { d ->
                    if (d != null) {
                        liveRepo.updateSecurityOverviewCache(d)
                        val recommended = d.optimizePreview.targets
                            .filter { it.recommended }
                            .map { it.id }
                            .toSet()
                            .ifEmpty { setOf("npm_cache", "db_vacuum_cleanup") }
                        _state.value = _state.value.copy(
                            loading = false,
                            latestScan = d.latestScan,
                            scanHistory = d.scanHistory,
                            optimizePreview = d.optimizePreview,
                            selectedCleanupIds = recommended
                        )
                    } else {
                        _state.value = _state.value.copy(loading = false)
                    }
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(
                        loading = false,
                        message = if (silent && hasCache) _state.value.message else extractFriendlyError(err),
                        isError = !(silent && hasCache)
                    )
                }
        }
    }

    fun triggerScan(onBadgesChanged: () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(scanning = true, message = null)
            runCatching { api.runSecurityScan() }
                .onSuccess { res ->
                    val report = res.data
                    if (report != null) liveRepo.updateLatestScanCache(report)
                    val updatedHistory = if (report != null) {
                        listOf(report) + _state.value.scanHistory.filterNot { it.id == report.id }
                    } else _state.value.scanHistory
                    _state.value = _state.value.copy(
                        scanning = false,
                        latestScan = report ?: _state.value.latestScan,
                        scanHistory = updatedHistory.take(10),
                        message = res.message.ifBlank { report?.summary ?: "安全查杀完成" },
                        isError = report?.status == "DANGER"
                    )
                    onBadgesChanged()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(scanning = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun refreshBaseline() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.refreshIntegrityBaseline() }
                .onSuccess { res ->
                    _state.value = _state.value.copy(
                        loading = false,
                        message = res.message.ifBlank { "核心代码防篡改基线已重新锁定" },
                        isError = false
                    )
                    loadOverview()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun toggleCleanupTarget(id: String) {
        val current = _state.value.selectedCleanupIds
        val next = if (id in current) current - id else current + id
        _state.value = _state.value.copy(selectedCleanupIds = next)
    }

    fun refreshOptimizePreview() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            runCatching { api.getOptimizePreview().data }
                .onSuccess { preview ->
                    if (preview != null) liveRepo.updateOptimizePreviewCache(preview)
                    _state.value = _state.value.copy(loading = false, optimizePreview = preview)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun runCleanup(onBadgesChanged: () -> Unit) {
        val targets = _state.value.selectedCleanupIds.toList()
        if (targets.isEmpty()) {
            _state.value = _state.value.copy(message = "请至少勾选一项清理优化目标", isError = true)
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(cleaning = true, message = null)
            runCatching { api.executeSystemCleanup(CleanupRequestDto(targets)) }
                .onSuccess { res ->
                    _state.value = _state.value.copy(
                        cleaning = false,
                        lastCleanupResult = res.data,
                        message = res.message.ifBlank { "系统优化清理已完成" },
                        isError = false
                    )
                    refreshOptimizePreview()
                    onBadgesChanged()
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(cleaning = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }

    fun loadLogs(source: String = _state.value.logSource, keyword: String = _state.value.logKeyword) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, logSource = source, logKeyword = keyword)
            runCatching { api.getServerSecurityLogs(source = source, lines = 120, keyword = keyword).data }
                .onSuccess { resp ->
                    _state.value = _state.value.copy(loading = false, logsResp = resp)
                }
                .onFailure { err ->
                    _state.value = _state.value.copy(loading = false, message = extractFriendlyError(err), isError = true)
                }
        }
    }
}

@Composable
fun SecurityGuardScreen(
    deviceReport: DeviceSecurityReport,
    selectedSubTab: Int,
    onSubTabChange: (Int) -> Unit,
    onRefreshBadges: () -> Unit,
    viewModel: SecurityGuardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    LaunchedEffect(Unit) {
        viewModel.loadOverview(silent = true)
    }
    LaunchedEffect(selectedSubTab) {
        if (selectedSubTab == 2 && state.logsResp == null) {
            viewModel.loadLogs()
        }
    }

    val tabs = listOf(
        SubTabSpec("木马查杀", state.latestScan?.threats?.size ?: 0, isAlertBadge = true),
        SubTabSpec("系统优化"),
        SubTabSpec("安全日志"),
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

        if (state.loading || state.scanning || state.cleaning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.5.dp))
        }

        when (selectedSubTab) {
            0 -> MalwareScanTab(
                state = state,
                deviceReport = deviceReport,
                onScan = { viewModel.triggerScan(onRefreshBadges) },
                onRefreshBaseline = { viewModel.refreshBaseline() }
            )
            1 -> SystemOptimizeTab(
                state = state,
                onToggleTarget = { viewModel.toggleCleanupTarget(it) },
                onRefresh = { viewModel.refreshOptimizePreview() },
                onExecuteCleanup = {
                    val run = { viewModel.runCleanup(onRefreshBadges) }
                    if (activity != null) {
                        BiometricLockManager.authenticate(
                            activity = activity,
                            title = "服务器垃圾清理与优化核验",
                            subtitle = "验证身份以安全执行所选缓存清理与 PostgreSQL 在线优化",
                            onSuccess = run,
                            onError = {}
                        )
                    } else run()
                }
            )
            2 -> ServerSecurityLogsTab(
                state = state,
                onQuery = { src, kw -> viewModel.loadLogs(src, kw) },
                onShare = { text, source ->
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "qylife-security-$source.log")
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "导出服务器安全日志"))
                }
            )
        }
    }
}

@Composable
private fun MalwareScanTab(
    state: SecurityGuardUiState,
    deviceReport: DeviceSecurityReport,
    onScan: () -> Unit,
    onRefreshBaseline: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scan = state.latestScan
    val score = scan?.score ?: 100
    val ringColor = when {
        score >= 90 -> scheme.secondary
        score >= 70 -> scheme.tertiary
        else -> scheme.error
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 顶部安全评分与一键扫描英雄卡
        item {
            SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 9.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(68.dp)) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawArc(
                                color = scheme.surfaceVariant,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = 360f * (score / 100f),
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$score", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = ringColor)
                            Text("安全分", fontSize = 9.5.sp, color = scheme.onSurfaceVariant)
                        }
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (score >= 90) Icons.Filled.GppGood else Icons.Filled.GppMaybe,
                                contentDescription = null,
                                tint = ringColor,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = when {
                                    scan == null -> "尚未执行全盘查杀"
                                    scan.status == "SAFE" -> "服务器木马查杀纯净"
                                    scan.status == "WARNING" -> "发现基线或低危提醒"
                                    else -> "检测到高危木马威胁"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp
                            )
                        }
                        Text(
                            text = if (scan != null) {
                                "上次查杀 ${formatIsoShort(scan.scannedAt)}"
                            } else {
                                "覆盖上传区木马、挖矿进程、SSH公钥及代码防篡改"
                            },
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusPill(
                            text = if (deviceReport.isClean) "终端纯净 · 证书双钉扎" else "终端风险告警",
                            containerColor = if (deviceReport.isClean) scheme.secondaryContainer else scheme.errorContainer,
                            contentColor = if (deviceReport.isClean) scheme.onSecondaryContainer else scheme.onErrorContainer,
                            dotColor = if (deviceReport.isClean) scheme.secondary else scheme.error
                        )
                    }
                }

                if (scan != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompactMetricTile(
                            label = "扫描文件",
                            value = "${scan.scannedFiles}",
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            valueColor = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "巡检进程",
                            value = "${scan.scannedProcesses}",
                            containerColor = scheme.surfaceVariant.copy(alpha = 0.55f),
                            valueColor = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        CompactMetricTile(
                            label = "查杀耗时",
                            value = "${scan.durationMs}ms",
                            containerColor = scheme.primaryContainer.copy(alpha = 0.55f),
                            valueColor = scheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Button(
                    onClick = onScan,
                    enabled = !state.scanning,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                ) {
                    if (state.scanning) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = scheme.onPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在深度查杀文件、进程与基线...", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    } else {
                        Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("立即执行全盘木马与后门查杀", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }

        // 威胁清单或安全证明
        if (scan != null) {
            item {
                if (scan.threats.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = scheme.secondary, modifier = Modifier.size(24.dp))
                            Column {
                                Text("0 威胁检出 · 服务器防线稳固", fontWeight = FontWeight.Bold, color = scheme.onSecondaryContainer, fontSize = 14.sp)
                                Text(
                                    "已核验上传目录、私有存储、/tmp、/dev/shm、活跃进程及 SSH 公钥（${scan.sshAuthorizedKeysCount} 把），未见 Webshell、ELF 伪装木马或挖矿进程。",
                                    fontSize = 12.sp,
                                    color = scheme.onSecondaryContainer.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }
                } else {
                    SectionCard {
                        Text("检出安全风险（${scan.threats.size} 项）", fontWeight = FontWeight.Bold, color = scheme.error, fontSize = 15.sp)
                        scan.threats.forEach { th ->
                            val isHigh = th.severity == "CRITICAL" || th.severity == "HIGH"
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isHigh) scheme.errorContainer else scheme.tertiaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(th.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        StatusPill(
                                            th.severity,
                                            if (isHigh) scheme.error else scheme.tertiary,
                                            if (isHigh) scheme.onError else scheme.onTertiary
                                        )
                                    }
                                    Text("目标：${th.target}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                    Text(th.detail, fontSize = 12.sp)
                                    Text("建议：${th.suggestion}", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }

            // 核心代码 SHA-256 防篡改完整性基线
            if (scan.integrityChecks.isNotEmpty()) {
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("核心代码 SHA-256 防篡改基线", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            OutlinedButton(
                                onClick = onRefreshBaseline,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("刷新基线", fontSize = 11.sp) }
                        }
                        scan.integrityChecks.forEach { chk ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(chk.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        chk.sha256.take(20).ifBlank { "-" } + "...",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    text = when (chk.status) {
                                        "MATCHED" -> "指纹一致"
                                        "BASELINE_INIT" -> "已建基线"
                                        "MODIFIED" -> "指纹变更"
                                        else -> "文件缺失"
                                    },
                                    containerColor = if (chk.status == "MODIFIED" || chk.status == "MISSING") scheme.errorContainer else scheme.secondaryContainer,
                                    contentColor = if (chk.status == "MODIFIED" || chk.status == "MISSING") scheme.onErrorContainer else scheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // 历史扫描留痕
        if (state.scanHistory.isNotEmpty()) {
            item {
                SectionCard {
                    Text("最近查杀记录", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    state.scanHistory.take(5).forEach { h ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(formatIsoShort(h.scannedAt), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                Text("扫描 ${h.scannedFiles} 文件 / ${h.scannedProcesses} 进程 · 耗时 ${h.durationMs}ms", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                            }
                            StatusPill(
                                text = "${h.score}分 · ${h.threats.size}风险",
                                containerColor = if (h.threats.isEmpty()) scheme.secondaryContainer else scheme.errorContainer,
                                contentColor = if (h.threats.isEmpty()) scheme.onSecondaryContainer else scheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemOptimizeTab(
    state: SecurityGuardUiState,
    onToggleTarget: (String) -> Unit,
    onRefresh: () -> Unit,
    onExecuteCleanup: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val preview = state.optimizePreview

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("预计可安全释放空间", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                        Text(
                            text = "${preview?.totalReclaimableMb ?: 0.0} MB",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = scheme.primary
                        )
                        Text(
                            text = "磁盘剩余 ${preview?.hostDiskFreeGb ?: "-"} GB (${preview?.hostDiskUsagePct ?: "-"}%) · PG 死元组 ${preview?.pgDeadTuples ?: 0}",
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重新扫描垃圾")
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = scheme.primaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Security, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(16.dp))
                        Text(
                            "零误删安全边界：严格白名单清理，严禁触碰 PostgreSQL 业务数据、在用图片及实名/营业执照私密目录。",
                            fontSize = 11.sp,
                            color = scheme.onPrimaryContainer
                        )
                    }
                }

                Button(
                    onClick = onExecuteCleanup,
                    enabled = !state.cleaning && state.selectedCleanupIds.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    if (state.cleaning) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = scheme.onPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在执行安全清理与数据库优化...", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("生物识别确认 · 一键优化清理 (${state.selectedCleanupIds.size} 项)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 上次清理战报
        state.lastCleanupResult?.let { res ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = scheme.secondary, modifier = Modifier.size(18.dp))
                            Text("本次清理完成 · 共释放 ${res.totalFreedMb} MB", fontWeight = FontWeight.Bold, color = scheme.onSecondaryContainer)
                        }
                        res.results.forEach { item ->
                            Text("• ${item.label}：${item.detail}", fontSize = 12.sp, color = scheme.onSecondaryContainer)
                        }
                    }
                }
            }
        }

        // 5 项白名单清理目标勾选列表
        preview?.targets?.forEach { t ->
            item(key = t.id) {
                val checked = t.id in state.selectedCleanupIds
                SectionCard(
                    modifier = Modifier.clickable { onToggleTarget(t.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { onToggleTarget(t.id) })
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(t.label, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                StatusPill(
                                    text = "${t.reclaimableMb} MB (${t.itemCount}项)",
                                    containerColor = if (t.reclaimableMb > 0) scheme.primaryContainer else scheme.surfaceVariant,
                                    contentColor = if (t.reclaimableMb > 0) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                                )
                            }
                            Text(t.description, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                            Text("安全保障：${t.safeNote}", fontSize = 11.sp, color = scheme.secondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerSecurityLogsTab(
    state: SecurityGuardUiState,
    onQuery: (String, String) -> Unit,
    onShare: (String, String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var keyword by remember { mutableStateOf(state.logKeyword) }
    val logs = state.logsResp
    val sources = listOf(
        "web_threats" to "Web攻击探测",
        "auth" to "SSH鉴权",
        "fail2ban" to "Fail2Ban",
        "nginx_error" to "Nginx错误",
        "admin_audit" to "管理审计",
    )

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 攻防态势统计总览（均分3列 + 单行横滑日志源芯片）
        item {
            SectionCard(contentPadding = PaddingValues(11.dp), verticalSpacing = 8.dp) {
                SectionHeader(
                    title = "服务器实时攻防拦截态势",
                    icon = Icons.Filled.Security,
                    iconTint = scheme.error,
                    iconContainer = scheme.errorContainer.copy(alpha = 0.65f),
                    trailing = {
                        IconButton(
                            onClick = {
                                val lines = logs?.lines ?: emptyList()
                                if (lines.isNotEmpty()) onShare(lines.joinToString("\n"), state.logSource)
                            },
                            modifier = Modifier.size(28.dp)
                        ) { Icon(Icons.Filled.Share, contentDescription = "导出日志", tint = scheme.primary, modifier = Modifier.size(17.dp)) }
                    }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                    CompactMetricTile(
                        label = "24h Web攻击",
                        value = "${logs?.webThreatSummary?.total24h ?: 0}",
                        containerColor = scheme.errorContainer.copy(alpha = 0.7f),
                        valueColor = scheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    CompactMetricTile(
                        label = "24h SSH失败",
                        value = "${logs?.sshSummary?.sshFailed24h ?: 0}",
                        containerColor = scheme.tertiaryContainer.copy(alpha = 0.7f),
                        valueColor = scheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    CompactMetricTile(
                        label = "Fail2Ban 封禁",
                        value = "${logs?.sshSummary?.fail2banBans24h ?: 0}",
                        containerColor = scheme.primaryContainer.copy(alpha = 0.7f),
                        valueColor = scheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(sources) { (key, label) ->
                        FilterChip(
                            selected = state.logSource == key,
                            onClick = { onQuery(key, keyword) },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = { Text("按 IP、路径、攻击类型过滤...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onQuery(state.logSource, keyword) },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("检索", fontSize = 12.sp)
                    }
                }
            }
        }

        // Web 攻击结构化威胁事件卡片时间线
        if (state.logSource == "web_threats" && (logs?.webThreatSummary?.recentEvents?.isNotEmpty() == true)) {
            item {
                SectionCard {
                    Text("近期公网恶意扫描/攻击时间线", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    logs.webThreatSummary.recentEvents.take(15).forEach { ev ->
                        val isCrit = ev.severity == "CRITICAL" || ev.severity == "HIGH"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = scheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    StatusPill(
                                        ev.threatType,
                                        if (isCrit) scheme.errorContainer else scheme.tertiaryContainer,
                                        if (isCrit) scheme.onErrorContainer else scheme.onTertiaryContainer
                                    )
                                    Text("HTTP ${ev.status}", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                                }
                                Text("${ev.ip} · ${ev.method} ${ev.path}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                Text(ev.time, fontSize = 10.sp, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // 脱敏终端日志流
        item {
            SectionCard {
                Text(logs?.label?.ifBlank { "实时安全日志终端" } ?: "实时安全日志终端", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = scheme.inverseSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val lines = logs?.lines?.takeIf { it.isNotEmpty() } ?: listOf("暂无匹配的服务器安全日志记录")
                        lines.take(50).forEach { line ->
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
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

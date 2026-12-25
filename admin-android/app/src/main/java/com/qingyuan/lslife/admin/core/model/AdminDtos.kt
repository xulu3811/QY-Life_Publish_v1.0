package com.qingyuan.lslife.admin.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ApiEnvelope<T>(
    val code: Int = 0,
    val message: String = "",
    val data: T? = null,
)

@Serializable
data class AdminProfile(
    val id: String = "",
    val username: String = "",
    val role: String = "admin",
    val totpEnabled: Boolean = false,
    val lastLoginAt: String? = null,
    val lastLoginIp: String? = null,
)

@Serializable
data class AdminLoginRequest(
    val username: String,
    val password: String,
    val totp: String? = null,
)

@Serializable
data class AdminLoginData(
    val requireTotp: Boolean = false,
    val tempToken: String? = null,
    val token: String? = null,
    val admin: AdminProfile? = null,
)

@Serializable
data class WsTicketData(
    val ticket: String = "",
    val expiresIn: Int = 30,
)

@Serializable
data class PendingCounts(
    val payments: Int = 0,
    val posts: Int = 0,
    val kyc: Int = 0,
    val merchants: Int = 0,
    val reports: Int = 0,
    val total: Int = 0,
)

@Serializable
data class AdminRealtimeEvent(
    val seq: Long = 0,
    val id: String = "",
    val type: String = "",
    val channel: String = "AUDIT_PENDING",
    val severity: String = "INFO",
    val title: String = "",
    val body: String = "",
    val route: String = "dashboard",
    val targetId: String? = null,
    val createdAt: String = "",
)

@Serializable
data class UnreadEventsResponse(
    val latestSeq: Long = 0,
    val events: List<AdminRealtimeEvent> = emptyList(),
    val pendingCounts: PendingCounts = PendingCounts(),
)

// ==================== Dashboard ====================

@Serializable
data class OnlineStats(
    val onlineUsers: Int = 0,
    val onlineAdmins: Int = 0,
    val totalSockets: Int = 0,
)

@Serializable
data class TrendPoint(
    val date: String = "",
    val newUsers: Int = 0,
    val posts: Int = 0,
    val revenueYuan: Double = 0.0,
)

@Serializable
data class DashboardDetails(
    val posts: Int = 0,
    val kyc: Int = 0,
    val merchants: Int = 0,
    val payments: Int = 0,
    val reports: Int = 0,
)

@Serializable
data class DashboardData(
    val totalUsers: Int = 0,
    val newUsers: Int = 0,
    val totalMembers: Int = 0,
    val kycPercentage: Double = 0.0,
    val verifiedMerchants: Int = 0,
    val todayPosts: Int = 0,
    val revenueCents: Long = 0,
    val revenue: Double = 0.0,
    val pendingReviews: Int = 0,
    val online: OnlineStats = OnlineStats(),
    val details: DashboardDetails = DashboardDetails(),
    val trendData: List<TrendPoint> = emptyList(),
)

// ==================== Payments ====================

@Serializable
data class WechatQrConfig(
    val qrImageUrl: String = "",
    val merchantName: String = "",
    val instructions: String = "",
)

@Serializable
data class UpdateWechatQrRequest(
    val qrImageUrl: String,
    val merchantName: String? = null,
    val instructions: String? = null,
)

@Serializable
data class UploadImageData(
    val url: String = "",
    val mediaHash: String = "",
)

@Serializable
data class OrderUserBrief(
    val id: String = "",
    val nickname: String = "",
    val phone: String? = null,
    val membershipTier: String? = null,
)

@Serializable
data class PaymentOrderItem(
    val id: String = "",
    val outTradeNo: String = "",
    val payRemarkCode: String = "",
    val skuCode: String = "",
    val skuName: String = "",
    val type: String = "",
    val orderType: String = "",
    val amountCents: Long = 0,
    val amountYuan: String = "0.00",
    val status: String = "",
    val paymentProofPreviewUrl: String? = null,
    val rejectReason: String? = null,
    val createdAt: String = "",
    val user: OrderUserBrief? = null,
)

@Serializable
data class PaymentOrdersPage(
    val items: List<PaymentOrderItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class RejectReasonRequest(val reason: String)

// ==================== Posts Audit ====================

@Serializable
data class PostUserBrief(
    val id: String = "",
    val nickname: String = "",
    val phone: String? = null,
    val realNameStatus: String? = null,
)

@Serializable
data class AdminPostItem(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val category: String = "",
    val status: String = "",
    val price: Double? = null,
    val district: String? = null,
    val town: String? = null,
    val reviewNote: String? = null,
    val images: List<String> = emptyList(),
    val createdAt: String = "",
    val user: PostUserBrief? = null,
)

@Serializable
data class AdminPostsPage(
    val items: List<AdminPostItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class AuditActionRequest(
    val action: String,
    val reason: String? = null,
)

// ==================== KYC Audit ====================

@Serializable
data class AdminKycItem(
    val id: String = "",
    val userId: String = "",
    val realName: String = "",
    val idCardMasked: String = "",
    val status: String = "",
    val reviewNote: String? = null,
    val createdAt: String = "",
    val frontPreviewUrl: String? = null,
    val backPreviewUrl: String? = null,
    val handheldPreviewUrl: String? = null,
    val user: PostUserBrief? = null,
)

@Serializable
data class AdminKycPage(
    val items: List<AdminKycItem> = emptyList(),
    val total: Int = 0,
)

// ==================== Merchant Certify ====================

@Serializable
data class MerchantCertItem(
    val id: String = "",
    val userId: String = "",
    val status: String = "",
    val certType: String = "",
    val storeName: String = "",
    val categoryId: String = "",
    val contactName: String = "",
    val contactPhone: String = "",
    val rejectReason: String? = null,
    val storePhotos: List<String> = emptyList(),
    val licensePreviewUrl: String? = null,
    val createdAt: String = "",
    val user: PostUserBrief? = null,
)

// ==================== Reports ====================

@Serializable
data class ReportItem(
    val id: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val reason: String = "",
    val status: String = "",
    val handleNote: String? = null,
    val createdAt: String = "",
    val reporter: PostUserBrief? = null,
)

@Serializable
data class ResolveReportRequest(
    val status: String,
    val note: String? = null,
    val takeDownTarget: Boolean = false,
)

// ==================== Ops Monitoring & Alerts ====================

@Serializable
data class OpsAlertItem(
    val id: String = "",
    val key: String = "",
    val category: String = "SERVICE",
    val severity: String = "WARNING",
    val title: String = "",
    val detail: String = "",
    val metricValue: String = "",
    val threshold: String = "",
    val triggeredAt: String = "",
    val acknowledged: Boolean = false,
    val acknowledgedBy: String? = null,
)

@Serializable
data class OpsAlertRules(
    val cpuLoadPerCoreWarn: Double = 1.5,
    val cpuLoadPerCoreCrit: Double = 2.5,
    val memUsageWarnPct: Double = 80.0,
    val memUsageCritPct: Double = 92.0,
    val diskUsageWarnPct: Double = 80.0,
    val diskUsageCritPct: Double = 90.0,
    val sshFail1hWarn: Int = 30,
    val sshFail1hCrit: Int = 100,
    val tlsCertDaysWarn: Int = 30,
    val dbLatencyWarnMs: Int = 200,
    val api5xxRateWarnPct: Double = 5.0,
    val heapUsageWarnPct: Double = 85.0,
    val eventLoopLagWarnMs: Int = 150,
    val pm2RestartsWarn: Int = 5,
    val alertOnRedisDown: Boolean = true,
)

@Serializable
data class OpsAlertsSummary(
    val active: List<OpsAlertItem> = emptyList(),
    val history: List<OpsAlertItem> = emptyList(),
    val activeCount: Int = 0,
    val criticalCount: Int = 0,
    val serverAlertCount: Int = 0,
    val serviceAlertCount: Int = 0,
)

@Serializable
data class CpuStats(
    val cores: Int = 1,
    val model: String = "",
    val usagePct: Double = 0.0,
    val load1m: Double = 0.0,
    val load5m: Double = 0.0,
    val load15m: Double = 0.0,
    val loadPerCore: Double = 0.0,
)

@Serializable
data class MemoryStats(
    val totalMb: Int = 0,
    val usedMb: Int = 0,
    val availableMb: Int = 0,
    val usagePct: Double = 0.0,
    val swapTotalMb: Int = 0,
    val swapUsedMb: Int = 0,
)

@Serializable
data class DiskStats(
    val mount: String = "/",
    val totalGb: Double = 0.0,
    val usedGb: Double = 0.0,
    val freeGb: Double = 0.0,
    val usagePct: Double = 0.0,
)

@Serializable
data class NetworkStats(
    val rxMb: Double = 0.0,
    val txMb: Double = 0.0,
    val establishedTcp: Int = 0,
)

@Serializable
data class DaemonStatusItem(
    val name: String = "",
    val label: String = "",
    val status: String = "",
    val active: Boolean = false,
    val required: Boolean = false,
)

@Serializable
data class ListeningPortAudit(
    val address: String = "",
    val port: Int = 0,
    val exposure: String = "LOCAL",
    val serviceHint: String = "",
    val risk: String = "SAFE",
    val note: String = "",
)

@Serializable
data class AttackIpStat(
    val ip: String = "",
    val count: Int = 0,
)

@Serializable
data class BannedIpItem(
    val ip: String = "",
    val jail: String = "",
    val time: String = "",
)

@Serializable
data class SshLoginRecord(
    val time: String = "",
    val user: String = "",
    val ip: String = "",
    val method: String = "",
)

@Serializable
data class IntrusionSummary(
    val authLogReadable: Boolean = false,
    val fail2banLogReadable: Boolean = false,
    val sshFailed24h: Int = 0,
    val sshFailed1h: Int = 0,
    val fail2banBans24h: Int = 0,
    val recentBannedIps: List<BannedIpItem> = emptyList(),
    val topAttackIps: List<AttackIpStat> = emptyList(),
    val recentLogins: List<SshLoginRecord> = emptyList(),
)

@Serializable
data class ServerSecuritySnapshot(
    val collectedAt: String = "",
    val hostname: String = "",
    val platform: String = "",
    val kernel: String = "",
    val uptimeSeconds: Long = 0,
    val cpu: CpuStats = CpuStats(),
    val memory: MemoryStats = MemoryStats(),
    val disk: DiskStats = DiskStats(),
    val network: NetworkStats = NetworkStats(),
    val daemons: List<DaemonStatusItem> = emptyList(),
    val listeningPorts: List<ListeningPortAudit> = emptyList(),
    val intrusion: IntrusionSummary = IntrusionSummary(),
)

@Serializable
data class ServerSecurityResponse(
    val snapshot: ServerSecuritySnapshot = ServerSecuritySnapshot(),
    val alerts: List<OpsAlertItem> = emptyList(),
    val history: List<OpsAlertItem> = emptyList(),
    val rules: OpsAlertRules = OpsAlertRules(),
)

@Serializable
data class Pm2Status(
    val available: Boolean = false,
    val name: String = "qylife-api",
    val status: String = "",
    val restarts: Int = 0,
    val unstableRestarts: Int = 0,
    val exitCode: Int? = null,
    val execPath: String = "",
)

@Serializable
data class ApiProcessStatus(
    val status: String = "UP",
    val pid: Int = 0,
    val nodeVersion: String = "",
    val uptimeSeconds: Long = 0,
    val rssMb: Int = 0,
    val heapUsedMb: Int = 0,
    val heapTotalMb: Int = 0,
    val heapLimitMb: Int = 512,
    val heapUsagePct: Double = 0.0,
    val eventLoopLagMs: Double = 0.0,
    val pm2: Pm2Status = Pm2Status(),
)

@Serializable
data class PgCounts(
    val users: Int = 0,
    val posts: Int = 0,
    val orders: Int = 0,
    val messages: Int = 0,
)

@Serializable
data class PostgresStatus(
    val available: Boolean = false,
    val latencyMs: Int? = null,
    val databaseSizeMb: Double? = null,
    val activeConnections: Int? = null,
    val counts: PgCounts = PgCounts(),
    val error: String? = null,
)

@Serializable
data class RedisStatus(
    val available: Boolean = false,
    val latencyMs: Int? = null,
    val usedMemoryHuman: String = "-",
    val connectedClients: Int = 0,
    val dbSize: Int = 0,
    val keyspaceHits: Long = 0,
    val keyspaceMisses: Long = 0,
    val version: String = "-",
)

@Serializable
data class TlsCertStatus(
    val available: Boolean = false,
    val subject: String = "",
    val issuer: String = "",
    val san: String = "",
    val validFrom: String = "",
    val validTo: String = "",
    val daysRemaining: Int? = null,
)

@Serializable
data class NginxStatus(
    val active: Boolean = false,
    val status: String = "",
    val tls: TlsCertStatus = TlsCertStatus(),
)

@Serializable
data class HttpApiMetrics(
    val totalRequests: Long = 0,
    val window15mRequests: Int = 0,
    val window15m2xx: Int = 0,
    val window15m4xx: Int = 0,
    val window15m5xx: Int = 0,
    val error5xxRatePct: Double = 0.0,
    val avgLatencyMs: Int = 0,
    val p95LatencyMs: Int = 0,
    val recentSlowCount: Int = 0,
)

@Serializable
data class RuntimeConfigInfo(
    val paymentMode: String = "",
    val aiModerationEnabled: Boolean = false,
    val nodeEnv: String = "",
)

@Serializable
data class ServiceStatusSnapshot(
    val collectedAt: String = "",
    val api: ApiProcessStatus = ApiProcessStatus(),
    val postgres: PostgresStatus = PostgresStatus(),
    val redis: RedisStatus = RedisStatus(),
    val nginx: NginxStatus = NginxStatus(),
    val realtime: OnlineStats = OnlineStats(),
    val http: HttpApiMetrics = HttpApiMetrics(),
    val runtimeConfig: RuntimeConfigInfo = RuntimeConfigInfo(),
)

@Serializable
data class ServiceStatusResponse(
    val snapshot: ServiceStatusSnapshot = ServiceStatusSnapshot(),
    val alerts: List<OpsAlertItem> = emptyList(),
    val history: List<OpsAlertItem> = emptyList(),
    val rules: OpsAlertRules = OpsAlertRules(),
)

@Serializable
data class OpsLogsResponse(
    val source: String = "",
    val label: String = "",
    val readable: Boolean = false,
    val totalMatched: Int = 0,
    val lines: List<String> = emptyList(),
    val updatedAt: String = "",
)

@Serializable
data class Pm2ResetResult(
    val ok: Boolean = false,
    val restartsAfter: Int = 0,
    val unstableRestartsAfter: Int = 0,
    val detail: String = "",
)

// ==================== Management (Users, Categories, Words, Audit, OTA, Security) ====================

@Serializable
data class UserWalletBrief(
    val coinBalance: Int = 0,
    val totalRechargedCents: Long = 0,
)

@Serializable
data class AdminUserItem(
    val id: String = "",
    val phone: String? = null,
    val nickname: String = "",
    val role: String = "",
    val status: String = "active",
    val membershipTier: String = "free",
    val realNameStatus: String = "unverified",
    val idCardMasked: String? = null,
    val freeQuota: Int = 0,
    val paidQuota: Int = 0,
    val createdAt: String = "",
    val wallet: UserWalletBrief? = null,
)

@Serializable
data class AdminUsersPage(
    val items: List<AdminUserItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class UpdateUserStatusRequest(
    val status: String,
    val reason: String? = null,
)

@Serializable
data class UpdateUserQuotaRequest(
    val freeQuota: Int? = null,
    val paidQuota: Int? = null,
)

@Serializable
data class AdjustCoinsRequest(
    val deltaCoins: Int,
    val reason: String,
)

@Serializable
data class AdminCategoryItem(
    val id: String = "",
    val name: String = "",
    val parentId: String? = null,
    val sortOrder: Int = 0,
    val isLeaf: Boolean = false,
    val isActive: Boolean = true,
    val isHot: Boolean = false,
)

@Serializable
data class UpdateCategoryRequest(
    val isActive: Boolean? = null,
    val isHot: Boolean? = null,
)

@Serializable
data class SensitiveWordItem(
    val id: String = "",
    val word: String = "",
    val category: String = "GENERAL",
    val level: Int = 2,
)

@Serializable
data class AddSensitiveWordRequest(
    val word: String,
    val category: String = "GENERAL",
    val level: Int = 2,
)

@Serializable
data class ModerationTestRequest(
    val title: String = "",
    val content: String,
)

@Serializable
data class ModerationTestResult(
    val pass: Boolean = true,
    val status: String = "PUBLISHED",
    val note: String? = null,
    val matchedWords: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val categoryLabels: List<String> = emptyList(),
    val level: Int = 0,
)

@Serializable
data class AuditAdminBrief(
    val id: String = "",
    val username: String = "",
    val role: String = "",
)

@Serializable
data class AdminAuditLogItem(
    val id: String = "",
    val targetType: String = "",
    val targetId: String = "",
    val actionType: String = "",
    val reason: String? = null,
    val ip: String? = null,
    val createdAt: String = "",
    val admin: AuditAdminBrief? = null,
)

@Serializable
data class AdminAuditLogsPage(
    val items: List<AdminAuditLogItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class ChainVerifyReport(
    val sessionId: String = "",
    val valid: Boolean = false,
    val totalMessages: Int = 0,
    val brokenSeq: Int? = null,
    val detail: String? = null,
)

@Serializable
data class AppVersionItem(
    val id: String = "",
    val versionName: String = "",
    val versionCode: Int = 0,
    val downloadUrl: String = "",
    val releaseNotes: String = "",
    val isForced: Boolean = false,
    val isActive: Boolean = true,
    val sha256: String = "",
    val createdAt: String = "",
)

@Serializable
data class AppVersionsPage(
    val versions: List<AppVersionItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class PublishAppVersionRequest(
    val versionName: String,
    val versionCode: Int,
    val downloadUrl: String,
    val releaseNotes: String,
    val isForced: Boolean = false,
    val isActive: Boolean = true,
    val sha256: String,
)

@Serializable
data class TotpSetupRequest(val accountName: String? = null)

@Serializable
data class TotpSetupData(
    val secret: String = "",
    val otpauthUri: String = "",
    val accountName: String = "",
)

@Serializable
data class TotpVerifyRequest(val code: String)

@Serializable
data class TotpVerifyData(
    val token: String = "",
    val totpEnabled: Boolean = true,
)

@Serializable
data class ChangePasswordRequest(
    val oldPassword: String,
    val newPassword: String,
)

@Serializable
data class TokenData(val token: String = "")

@Serializable
data class ForceLogoutRequest(val reason: String)

@Serializable
data class GenericJsonData(val raw: JsonElement? = null)

// ==================== Security Center (Malware Scan, Optimizer, Security Logs) ====================

@Serializable
data class ThreatFindingDto(
    val id: String = "",
    val category: String = "",
    val severity: String = "MEDIUM",
    val title: String = "",
    val target: String = "",
    val rule: String = "",
    val detail: String = "",
    val suggestion: String = "",
)

@Serializable
data class IntegrityCheckDto(
    val path: String = "",
    val label: String = "",
    val sha256: String = "",
    val status: String = "MATCHED",
)

@Serializable
data class SecurityScanReportDto(
    val id: String = "",
    val scannedAt: String = "",
    val durationMs: Long = 0,
    val score: Int = 100,
    val status: String = "SAFE",
    val scannedFiles: Int = 0,
    val scannedProcesses: Int = 0,
    val sshAuthorizedKeysCount: Int = 0,
    val threats: List<ThreatFindingDto> = emptyList(),
    val integrityChecks: List<IntegrityCheckDto> = emptyList(),
    val summary: String = "",
)

@Serializable
data class CleanupTargetDto(
    val id: String = "",
    val label: String = "",
    val description: String = "",
    val reclaimableBytes: Long = 0,
    val reclaimableMb: Double = 0.0,
    val itemCount: Int = 0,
    val safeNote: String = "",
    val recommended: Boolean = false,
)

@Serializable
data class SystemOptimizationPreviewDto(
    val analyzedAt: String = "",
    val totalReclaimableBytes: Long = 0,
    val totalReclaimableMb: Double = 0.0,
    val hostDiskFreeGb: Double = 0.0,
    val hostDiskUsagePct: Double = 0.0,
    val hostMemUsagePct: Double = 0.0,
    val pgDeadTuples: Int = 0,
    val targets: List<CleanupTargetDto> = emptyList(),
)

@Serializable
data class CleanupRequestDto(
    val targets: List<String>,
)

@Serializable
data class CleanupItemResultDto(
    val id: String = "",
    val label: String = "",
    val freedBytes: Long = 0,
    val freedMb: Double = 0.0,
    val removedItems: Int = 0,
    val detail: String = "",
)

@Serializable
data class CleanupExecutionResultDto(
    val executedAt: String = "",
    val totalFreedBytes: Long = 0,
    val totalFreedMb: Double = 0.0,
    val results: List<CleanupItemResultDto> = emptyList(),
)

@Serializable
data class WebThreatEventDto(
    val time: String = "",
    val ip: String = "",
    val method: String = "",
    val path: String = "",
    val status: Int = 0,
    val threatType: String = "",
    val severity: String = "MEDIUM",
)

@Serializable
data class WebThreatSummaryDto(
    val total24h: Int = 0,
    val categoryCounts: Map<String, Int> = emptyMap(),
    val topAttackIps: List<AttackIpStat> = emptyList(),
    val recentEvents: List<WebThreatEventDto> = emptyList(),
)

@Serializable
data class SshLogSummaryDto(
    val sshFailed24h: Int = 0,
    val sshFailed1h: Int = 0,
    val fail2banBans24h: Int = 0,
    val topAttackIps: List<AttackIpStat> = emptyList(),
)

@Serializable
data class SecurityCenterOverviewDto(
    val latestScan: SecurityScanReportDto? = null,
    val scanHistory: List<SecurityScanReportDto> = emptyList(),
    val optimizePreview: SystemOptimizationPreviewDto = SystemOptimizationPreviewDto(),
    val webThreatSummary: WebThreatSummaryDto = WebThreatSummaryDto(),
    val sshSummary: SshLogSummaryDto = SshLogSummaryDto(),
)

@Serializable
data class RefreshBaselineResponseDto(
    val integrityChecks: List<IntegrityCheckDto> = emptyList(),
)

@Serializable
data class ServerSecurityLogsDto(
    val source: String = "web_threats",
    val label: String = "",
    val readable: Boolean = false,
    val totalMatched: Int = 0,
    val lines: List<String> = emptyList(),
    val webThreatSummary: WebThreatSummaryDto = WebThreatSummaryDto(),
    val sshSummary: SshLogSummaryDto = SshLogSummaryDto(),
    val updatedAt: String = "",
)

@Serializable
data class PublishPolicyDto(
    val requireRealNameForServicePublish: Boolean = true,
    val updatedAt: String? = null,
)

@Serializable
data class UpdatePublishPolicyRequest(
    val requireRealNameForServicePublish: Boolean,
)

// ==================== Published Goods/Services Management ====================

@Serializable
data class AdminDistrictMeta(
    val code: String = "",
    val name: String = "",
    val towns: List<String> = emptyList(),
)

@Serializable
data class PublishedPostsMetaDto(
    val categories: List<AdminCategoryItem> = emptyList(),
    val districts: List<AdminDistrictMeta> = emptyList(),
)

@Serializable
data class PublishedPostUserBrief(
    val id: String = "",
    val nickname: String = "",
    val phone: String? = null,
    val realNameStatus: String? = null,
    val role: String? = null,
)

@Serializable
data class PublishedPostMerchantBrief(
    val id: String = "",
    val name: String = "",
)

@Serializable
data class PublishedPostStatsDto(
    val totalPublished: Int = 0,
    val goodsCount: Int = 0,
    val serviceCount: Int = 0,
    val topCount: Int = 0,
    val featuredCount: Int = 0,
    val shadowBannedCount: Int = 0,
    val byParentCategory: Map<String, Int> = emptyMap(),
    val byCategory: Map<String, Int> = emptyMap(),
)

@Serializable
data class PublishedPostItem(
    val id: String = "",
    val userId: String = "",
    val publisherType: String = "INDIVIDUAL",
    val merchantId: String? = null,
    val listingType: String = "GOODS",
    val postType: String = "CLASSIFIED",
    val status: String = "PUBLISHED",
    val title: String = "",
    val description: String = "",
    val category: String = "",
    val categoryId: String = "",
    val categoryName: String = "",
    val parentCategoryId: String = "",
    val parentCategoryName: String = "",
    val priceType: String = "EXACT",
    val priceCents: Int? = null,
    val price: Double? = null,
    val priceMinCents: Int? = null,
    val priceMin: Double? = null,
    val priceMaxCents: Int? = null,
    val priceMax: Double? = null,
    val priceUnit: String? = null,
    val district: String? = null,
    val town: String? = null,
    val streetAddress: String? = null,
    val contactPhone: String? = null,
    val contactWechat: String? = null,
    val images: List<String> = emptyList(),
    val marketingHook: String? = null,
    val reviewNote: String? = null,
    val isTop: Boolean = false,
    val topScope: String? = null,
    val topExpireAt: String? = null,
    val isFeatured: Boolean = false,
    val isUrgent: Boolean = false,
    val isShadowBanned: Boolean = false,
    val viewCount: Int = 0,
    val likeCount: Int = 0,
    val contactRevealCount: Int = 0,
    val refreshedAt: String = "",
    val expireAt: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
    val user: PublishedPostUserBrief? = null,
    val merchant: PublishedPostMerchantBrief? = null,
)

@Serializable
data class PublishedPostsPageDto(
    val items: List<PublishedPostItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val hasMore: Boolean = false,
    val stats: PublishedPostStatsDto = PublishedPostStatsDto(),
)

@Serializable
data class UpdatePublishedPostRequest(
    val title: String? = null,
    val description: String? = null,
    val category: String? = null,
    val listingType: String? = null,
    val priceType: String? = null,
    val price: Double? = null,
    val priceMin: Double? = null,
    val priceMax: Double? = null,
    val priceUnit: String? = null,
    val district: String? = null,
    val town: String? = null,
    val streetAddress: String? = null,
    val contactPhone: String? = null,
    val contactWechat: String? = null,
    val images: List<String>? = null,
    val marketingHook: String? = null,
    val reviewNote: String? = null,
    val isTop: Boolean? = null,
    val topScope: String? = null,
    val isFeatured: Boolean? = null,
    val isUrgent: Boolean? = null,
    val isShadowBanned: Boolean? = null,
    val status: String? = null,
    val refreshTimestamp: Boolean? = null,
    val notifyUser: Boolean = false,
    val reason: String? = null,
)

@Serializable
data class BatchPublishedPostsRequest(
    val ids: List<String>,
    val action: String,
    val reason: String? = null,
    val category: String? = null,
    val listingType: String? = null,
)

@Serializable
data class BatchPublishedPostsResultDto(
    val affectedCount: Int = 0,
    val action: String = "",
)

package com.qingyuan.lslife.admin.core.network

import com.qingyuan.lslife.admin.core.model.*
import kotlinx.serialization.json.JsonElement
import okhttp3.MultipartBody
import retrofit2.http.*

interface AdminApiService {

    // Auth & Realtime
    @POST("admin/login")
    suspend fun login(@Body req: AdminLoginRequest): ApiEnvelope<AdminLoginData>

    @GET("admin/me")
    suspend fun getMe(): ApiEnvelope<AdminProfile>

    @POST("admin/ws-ticket")
    suspend fun createWsTicket(): ApiEnvelope<WsTicketData>

    @GET("admin/events/unread")
    suspend fun getUnreadEvents(
        @Query("sinceSeq") sinceSeq: Long = 0,
        @Query("limit") limit: Int = 50,
    ): ApiEnvelope<UnreadEventsResponse>

    // Dashboard
    @GET("admin/dashboard")
    suspend fun getDashboard(): ApiEnvelope<DashboardData>

    // Payments
    @GET("admin/payments/wechat-qr")
    suspend fun getWechatQr(): ApiEnvelope<WechatQrConfig>

    @PUT("admin/payments/wechat-qr")
    suspend fun updateWechatQr(@Body req: UpdateWechatQrRequest): ApiEnvelope<WechatQrConfig>

    @Multipart
    @POST("upload/admin")
    suspend fun uploadAdminImage(@Part image: MultipartBody.Part): ApiEnvelope<UploadImageData>

    @GET("admin/payments/orders")
    suspend fun getPaymentOrders(
        @Query("status") status: String = "AWAITING_VERIFY",
        @Query("q") q: String = "",
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 30,
    ): ApiEnvelope<PaymentOrdersPage>

    @POST("admin/payments/orders/{id}/confirm")
    suspend fun confirmPaymentOrder(@Path("id") id: String): ApiEnvelope<JsonElement>

    @POST("admin/payments/orders/{id}/reject")
    suspend fun rejectPaymentOrder(
        @Path("id") id: String,
        @Body req: RejectReasonRequest,
    ): ApiEnvelope<JsonElement>

    // Posts Audit
    @GET("admin/posts")
    suspend fun getPosts(
        @Query("status") status: String = "PENDING_MANUAL",
        @Query("q") q: String = "",
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 30,
    ): ApiEnvelope<AdminPostsPage>

    @POST("admin/posts/{id}/audit")
    suspend fun auditPost(
        @Path("id") id: String,
        @Body req: AuditActionRequest,
    ): ApiEnvelope<JsonElement>

    // KYC Audit
    @GET("admin/kyc")
    suspend fun getKycRecords(
        @Query("status") status: String = "PENDING",
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 30,
    ): ApiEnvelope<AdminKycPage>

    @POST("admin/kyc/{id}/audit")
    suspend fun auditKyc(
        @Path("id") id: String,
        @Body req: AuditActionRequest,
    ): ApiEnvelope<JsonElement>

    // Merchant Blue-V Audit
    @GET("admin/merchants/certify")
    suspend fun getMerchantCerts(
        @Query("status") status: String = "PENDING_REVIEW",
    ): ApiEnvelope<List<MerchantCertItem>>

    @POST("admin/merchants/certify/{id}/audit")
    suspend fun auditMerchantCert(
        @Path("id") id: String,
        @Body req: AuditActionRequest,
    ): ApiEnvelope<JsonElement>

    // Reports
    @GET("admin/reports")
    suspend fun getReports(
        @Query("status") status: String = "PENDING",
    ): ApiEnvelope<List<ReportItem>>

    @POST("admin/reports/{id}/resolve")
    suspend fun resolveReport(
        @Path("id") id: String,
        @Body req: ResolveReportRequest,
    ): ApiEnvelope<JsonElement>

    // Ops & Security Monitoring
    @GET("admin/ops/server-security")
    suspend fun getServerSecurity(): ApiEnvelope<ServerSecurityResponse>

    @GET("admin/ops/service-status")
    suspend fun getServiceStatus(): ApiEnvelope<ServiceStatusResponse>

    @GET("admin/ops/alerts")
    suspend fun getOpsAlerts(): ApiEnvelope<OpsAlertsSummary>

    @PUT("admin/ops/rules")
    suspend fun updateOpsRules(@Body rules: OpsAlertRules): ApiEnvelope<OpsAlertRules>

    @POST("admin/ops/alerts/{id}/ack")
    suspend fun ackAlert(@Path("id") id: String): ApiEnvelope<JsonElement>

    @POST("admin/ops/alerts/ack-all")
    suspend fun ackAllAlerts(): ApiEnvelope<JsonElement>

    @DELETE("admin/ops/alerts/history")
    suspend fun clearAlertHistory(
        @Query("scope") scope: String = "acknowledged",
        @Query("category") category: String? = null,
    ): ApiEnvelope<JsonElement>

    @POST("admin/ops/pm2/reset")
    suspend fun resetPm2Counters(): ApiEnvelope<Pm2ResetResult>

    @GET("admin/ops/logs")
    suspend fun getOpsLogs(
        @Query("source") source: String = "api_errors",
        @Query("lines") lines: Int = 120,
        @Query("keyword") keyword: String = "",
        @Query("level") level: String = "ALL",
    ): ApiEnvelope<OpsLogsResponse>

    // Management
    @GET("admin/users")
    suspend fun getUsers(
        @Query("q") q: String = "",
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 30,
    ): ApiEnvelope<AdminUsersPage>

    @PUT("admin/users/{id}/status")
    suspend fun updateUserStatus(
        @Path("id") id: String,
        @Body req: UpdateUserStatusRequest,
    ): ApiEnvelope<JsonElement>

    @PUT("admin/users/{id}/quota")
    suspend fun updateUserQuota(
        @Path("id") id: String,
        @Body req: UpdateUserQuotaRequest,
    ): ApiEnvelope<JsonElement>

    @PUT("admin/users/{id}/coins")
    suspend fun adjustUserCoins(
        @Path("id") id: String,
        @Body req: AdjustCoinsRequest,
    ): ApiEnvelope<JsonElement>

    @GET("admin/categories")
    suspend fun getCategories(): ApiEnvelope<List<AdminCategoryItem>>

    @PUT("admin/categories/{id}")
    suspend fun updateCategory(
        @Path("id") id: String,
        @Body req: UpdateCategoryRequest,
    ): ApiEnvelope<AdminCategoryItem>

    @GET("admin/sensitive-words")
    suspend fun getSensitiveWords(
        @Query("category") category: String? = null,
        @Query("q") q: String? = null,
    ): ApiEnvelope<List<SensitiveWordItem>>

    @POST("admin/sensitive-words")
    suspend fun addSensitiveWord(@Body req: AddSensitiveWordRequest): ApiEnvelope<SensitiveWordItem>

    @POST("admin/sensitive-words/test")
    suspend fun testSensitiveWord(@Body req: ModerationTestRequest): ApiEnvelope<ModerationTestResult>

    @DELETE("admin/sensitive-words/{id}")
    suspend fun deleteSensitiveWord(@Path("id") id: String): ApiEnvelope<JsonElement>

    @GET("admin/audit-logs")
    suspend fun getAuditLogs(
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 40,
    ): ApiEnvelope<AdminAuditLogsPage>

    @GET("admin/chat/{sessionId}/verify-chain")
    suspend fun verifyChatChain(@Path("sessionId") sessionId: String): ApiEnvelope<ChainVerifyReport>

    @GET("admin/versions")
    suspend fun getAppVersions(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
    ): ApiEnvelope<AppVersionsPage>

    @POST("admin/version")
    suspend fun publishAppVersion(@Body req: PublishAppVersionRequest): ApiEnvelope<AppVersionItem>

    // Platform Publish Governance Policy
    @GET("admin/config/publish-policy")
    suspend fun getPublishPolicy(): ApiEnvelope<PublishPolicyDto>

    @PUT("admin/config/publish-policy")
    suspend fun updatePublishPolicy(@Body req: UpdatePublishPolicyRequest): ApiEnvelope<PublishPolicyDto>

    // Published Goods/Services Full Management
    @GET("admin/published-posts/meta")
    suspend fun getPublishedPostsMeta(): ApiEnvelope<PublishedPostsMetaDto>

    @GET("admin/published-posts")
    suspend fun getPublishedPosts(
        @Query("status") status: String = "PUBLISHED",
        @Query("parentCategory") parentCategory: String? = null,
        @Query("category") category: String? = null,
        @Query("listingType") listingType: String? = null,
        @Query("publisherType") publisherType: String? = null,
        @Query("district") district: String? = null,
        @Query("town") town: String? = null,
        @Query("tag") tag: String? = null,
        @Query("q") q: String? = null,
        @Query("minPrice") minPrice: Double? = null,
        @Query("maxPrice") maxPrice: Double? = null,
        @Query("sortBy") sortBy: String = "latest",
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
    ): ApiEnvelope<PublishedPostsPageDto>

    @PUT("admin/published-posts/{id}")
    suspend fun updatePublishedPost(
        @Path("id") id: String,
        @Body req: UpdatePublishedPostRequest,
    ): ApiEnvelope<PublishedPostItem>

    @DELETE("admin/published-posts/{id}")
    suspend fun deletePublishedPost(
        @Path("id") id: String,
        @Query("reason") reason: String? = null,
    ): ApiEnvelope<JsonElement>

    @POST("admin/published-posts/batch")
    suspend fun batchPublishedPosts(
        @Body req: BatchPublishedPostsRequest,
    ): ApiEnvelope<BatchPublishedPostsResultDto>

    // Security & TOTP
    @POST("admin/security/totp/setup")
    suspend fun setupTotp(@Body req: TotpSetupRequest): ApiEnvelope<TotpSetupData>

    @POST("admin/security/totp/verify")
    suspend fun verifyTotp(@Body req: TotpVerifyRequest): ApiEnvelope<TotpVerifyData>

    @POST("admin/security/password")
    suspend fun changePassword(@Body req: ChangePasswordRequest): ApiEnvelope<TokenData>

    @POST("admin/security/force-logout-all")
    suspend fun forceLogoutAll(@Body req: ForceLogoutRequest): ApiEnvelope<JsonElement>

    // Security Center (Malware Scan, System Optimizer, Server Security Logs)
    @GET("admin/security-center/overview")
    suspend fun getSecurityCenterOverview(): ApiEnvelope<SecurityCenterOverviewDto>

    @POST("admin/security-center/scan")
    suspend fun runSecurityScan(): ApiEnvelope<SecurityScanReportDto>

    @POST("admin/security-center/baseline/refresh")
    suspend fun refreshIntegrityBaseline(): ApiEnvelope<RefreshBaselineResponseDto>

    @GET("admin/security-center/optimize/preview")
    suspend fun getOptimizePreview(): ApiEnvelope<SystemOptimizationPreviewDto>

    @POST("admin/security-center/optimize/clean")
    suspend fun executeSystemCleanup(@Body req: CleanupRequestDto): ApiEnvelope<CleanupExecutionResultDto>

    @GET("admin/security-center/logs")
    suspend fun getServerSecurityLogs(
        @Query("source") source: String = "web_threats",
        @Query("lines") lines: Int = 100,
        @Query("keyword") keyword: String = "",
        @Query("level") level: String = "ALL",
    ): ApiEnvelope<ServerSecurityLogsDto>
}

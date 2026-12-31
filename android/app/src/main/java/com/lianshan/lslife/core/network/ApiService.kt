package com.qingyuan.lslife.core.network

import com.qingyuan.lslife.core.model.*
import retrofit2.http.*

/** 后端 REST 接口, 对应 backend/src/modules。统一响应包裹在 ApiEnvelope。 */
interface ApiService {

    @GET("health")
    suspend fun health(): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    // 分类树与动态 Schema
    @GET("categories/tree")
    suspend fun getCategoryTree(): ApiEnvelope<List<CategoryNode>>

    @GET("home/banners")
    suspend fun getBanners(): ApiEnvelope<List<Banner>>

    @GET("home/matrix")
    suspend fun getHomeMatrix(): ApiEnvelope<HomeMatrixData>

    @GET("categories/{id}/schema")
    suspend fun getCategorySchema(@Path("id") id: String): ApiEnvelope<CategorySchemaResponse>

    // 鉴权（默认手机号+短信验证码二合一免密一键注册登录，保留密码登录兼容）
    @POST("auth/send-code")
    suspend fun sendSmsCode(@Body body: SendSmsCodeRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("auth/sms-login")
    suspend fun smsLogin(@Body body: SmsLoginRequest): ApiEnvelope<LoginResult>

    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): ApiEnvelope<LoginResult>

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): ApiEnvelope<LoginResult>

    @POST("auth/change-password")
    suspend fun changePassword(@Body body: ChangePasswordRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("auth/forgot-password/code")
    suspend fun sendEmailCode(@Body body: SendEmailCodeRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("auth/forgot-password/reset")
    suspend fun resetPassword(@Body body: ResetPasswordRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @GET("auth/me")
    suspend fun me(): ApiEnvelope<User>

    @POST("auth/realname/ocr")
    suspend fun performOcr(@Body body: OcrRequest): ApiEnvelope<OcrResponse>

    @POST("auth/realname")
    suspend fun realName(@Body body: RealNameRequest): ApiEnvelope<User>

    @PATCH("auth/profile")
    suspend fun updateProfile(@Body body: ProfileUpdateRequest): ApiEnvelope<User>

    // 商家
    @GET("merchants")
    suspend fun merchants(
        @Query("category") category: String? = null,
        @Query("q") q: String? = null,
        @Query("sort") sort: String = "default",
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
    ): ApiEnvelope<MerchantPage>

    @GET("merchants/recommended")
    suspend fun recommended(): ApiEnvelope<List<Merchant>>

    @GET("merchants/{id}")
    suspend fun merchant(@Path("id") id: String): ApiEnvelope<Merchant>



    // 钱包
    @GET("wallet/info")
    suspend fun getWalletInfo(): ApiEnvelope<UserWalletResponse>

    @GET("wallet/logs")
    suspend fun getWalletLogs(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
    ): ApiEnvelope<WalletLogPage>

    @GET("wallet/packages")
    suspend fun getRechargePackages(): ApiEnvelope<List<RechargePackage>>

    @POST("wallet/consume")
    suspend fun consumeCoins(@Body body: ConsumeRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("wallet/recharge")
    suspend fun rechargeWallet(@Body body: RechargeWalletRequest): ApiEnvelope<QrPaymentOrderDto>

    // 收货地址
    @GET("addresses")
    suspend fun addresses(): ApiEnvelope<List<Address>>

    @POST("addresses")
    suspend fun addAddress(@Body body: AddressBody): ApiEnvelope<Address>

    @PUT("addresses/{id}")
    suspend fun updateAddress(@Path("id") id: String, @Body body: AddressBody): ApiEnvelope<Address>

    @DELETE("addresses/{id}")
    suspend fun deleteAddress(@Path("id") id: String): ApiEnvelope<Map<String, Boolean>>

    // 同城发布
    @POST("posts")
    suspend fun createPost(@Body body: CreatePostRequest): ApiEnvelope<Post>

    @GET("posts")
    suspend fun posts(
        @Query("category") category: String? = null,
        @Query("publisherType") publisherType: String? = null,
        @Query("listingType") listingType: String? = null,
        @Query("publisherId") publisherId: String? = null,
        @Query("mine") mine: Boolean? = null,
        @Query("q") q: String? = null,
        @Query("minPrice") minPrice: Double? = null,
        @Query("maxPrice") maxPrice: Double? = null,
        @Query("sortBy") sortBy: String? = null,
        @Query("attrFilter") attrFilter: String? = null,
        @Query("postType") postType: String? = null,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
    ): ApiEnvelope<PostPage>

    @GET("dynamics")
    suspend fun getDynamics(
        @Query("category") category: String? = null,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null
    ): ApiEnvelope<PostPage>

    @GET("posts/discover")
    suspend fun getDiscoverPosts(@Query("categoryId") categoryId: String? = null): ApiEnvelope<List<DiscoverSection>>

    @GET("posts/publish-policy")
    suspend fun getPublishPolicy(): ApiEnvelope<PublishPolicyDto>

    @GET("posts/presets")
    suspend fun getPublishPresets(@Query("category") category: String? = null): ApiEnvelope<PublishPresetsResponse>

    @GET("posts/drafts")
    suspend fun getPostDrafts(): ApiEnvelope<PostPage>

    @GET("posts/quota")
    suspend fun quota(): ApiEnvelope<Quota>

    @GET("posts/{id}")
    suspend fun post(@Path("id") id: String): ApiEnvelope<Post>

    @POST("posts/{id}/refresh")
    suspend fun refreshPost(@Path("id") id: String): ApiEnvelope<Post>

    @POST("posts/{id}/favorite")
    suspend fun toggleFavorite(@Path("id") id: String): ApiEnvelope<FavoriteToggleResponse>

    @GET("posts/favorites")
    suspend fun getFavorites(
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 50,
    ): ApiEnvelope<PostPage>

    // ================= Promotion (推广中心) =================
    @POST("promotions/buy")
    suspend fun buyPromotion(@Body request: PromotionBuyRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @GET("promotions/my")
    suspend fun getMyPromotions(): ApiEnvelope<List<PromotionTask>>

    @GET("promotions/stats")
    suspend fun getPromotionStats(): ApiEnvelope<PromotionStatsResponse>

    @POST("promotions/recharge_cards")
    suspend fun rechargeCards(@Body req: RechargeCardsRequest): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @GET("posts/footprints")
    suspend fun getFootprints(
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 50,
    ): ApiEnvelope<PostPage>

    @DELETE("posts/footprints")
    suspend fun clearFootprints(): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    // ================= V2 商业版新增：微信收款二维码、WS 一次性票据、防爬虫看号、账号注销 =================
    @POST("billing/orders")
    suspend fun createWechatQrOrder(@Body body: Map<String, String>): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("billing/orders/{id}/submit-proof")
    suspend fun submitWechatPaymentProof(
        @Path("id") orderId: String,
        @Body body: SubmitPaymentProofRequest = SubmitPaymentProofRequest(),
    ): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @GET("billing/orders/my")
    suspend fun getMyBillingOrders(): ApiEnvelope<List<MyBillingOrderDto>>

    @GET("billing/wechat-qr")
    suspend fun getMerchantWechatQr(): ApiEnvelope<WechatQrDto>

    @Multipart
    @POST("upload/private")
    suspend fun uploadPrivateProof(
        @Part image: okhttp3.MultipartBody.Part,
        @Part("bucket") bucket: okhttp3.RequestBody,
    ): ApiEnvelope<PrivateUploadDto>

    @POST("chat/ws-ticket")
    suspend fun createWsTicket(): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("posts/{id}/contact-reveal")
    suspend fun revealPostContact(
        @Path("id") postId: String,
        @Body body: Map<String, String> = mapOf("channel" to "PHONE"),
    ): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("auth/account/delete-request")
    suspend fun requestAccountDeletion(@Body body: Map<String, String>): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("users/{id}/follow")
    suspend fun toggleFollow(@Path("id") userId: String): ApiEnvelope<Map<String, Boolean>>

    @GET("users/{id}/followers")
    suspend fun getFollowers(
        @Path("id") userId: String,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 50,
    ): ApiEnvelope<FollowListResponse>

    @GET("users/{id}/following")
    suspend fun getFollowing(
        @Path("id") userId: String,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 50,
    ): ApiEnvelope<FollowListResponse>

    @PUT("posts/{id}")
    suspend fun updatePost(@Path("id") id: String, @Body body: CreatePostRequest): ApiEnvelope<Post>

    @PUT("posts/{id}/status")
    suspend fun updatePostStatus(@Path("id") id: String, @Body body: Map<String, String>): ApiEnvelope<Post>

    @DELETE("posts/{id}")
    suspend fun deletePost(@Path("id") id: String): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    // 会员
    @GET("membership/plans")
    suspend fun plans(): ApiEnvelope<List<MembershipPlan>>

    @POST("membership/subscribe")
    suspend fun subscribe(@Body body: SubscribeRequest): ApiEnvelope<QrPaymentOrderDto>

    // 通知
    @GET("notifications")
    suspend fun notifications(): ApiEnvelope<NotificationResult>

    @POST("notifications/read-all")
    suspend fun readAllNotifications(): ApiEnvelope<Map<String, Boolean>>

    // AI 助手
    @POST("ai/recommend")
    suspend fun aiRecommend(@Body body: AiRequest): ApiEnvelope<AiReply>

    @POST("ai/generate-description")
    suspend fun aiGenerateDescription(@Body body: AiGenerateDescRequest): ApiEnvelope<AiGenerateDescResponse>

    // 上传
    @Multipart
    @POST("upload")
    suspend fun uploadImage(@Part image: okhttp3.MultipartBody.Part): ApiEnvelope<UploadResult>

    @Multipart
    @POST("upload/upload-image")
    suspend fun uploadChatImage(@Part image: okhttp3.MultipartBody.Part): ApiEnvelope<ChatImageUploadResult>

    @Multipart
    @POST("upload/batch")
    suspend fun uploadImagesBatch(@Part images: List<okhttp3.MultipartBody.Part>): ApiEnvelope<BatchUploadResult>

    @Multipart
    @POST("upload/audio")
    suspend fun uploadAudio(@Part audio: okhttp3.MultipartBody.Part): ApiEnvelope<ChatImageUploadResult>

    // 聊天
    @GET("chat/sessions")
    suspend fun chatSessions(): ApiEnvelope<List<ChatSession>>

    @POST("chat/messages")
    suspend fun sendChatMessageHttp(@Body body: SendChatMessageRequest): ApiEnvelope<ChatMessage>

    @GET("chat/sessions/{id}/messages")
    suspend fun chatMessages(@Path("id") id: String): ApiEnvelope<List<ChatMessage>>

    @DELETE("chat/sessions/{id}")
    suspend fun deleteChatSession(@Path("id") id: String): ApiEnvelope<kotlinx.serialization.json.JsonElement?>

    @POST("chat/sessions/{id}/messages/{msgId}/recall")
    suspend fun recallMessage(@Path("id") sessionId: String, @Path("msgId") msgId: String): ApiEnvelope<kotlinx.serialization.json.JsonObject>

    // 好友
    @POST("friend/request")
    suspend fun sendFriendRequest(@Body body: FriendRequestPayload): ApiEnvelope<kotlinx.serialization.json.JsonObject>

    @POST("friend/handle")
    suspend fun handleFriendRequest(@Body body: FriendHandleRequest): ApiEnvelope<kotlinx.serialization.json.JsonObject>

    @GET("friend/list")
    suspend fun getFriendList(): ApiEnvelope<FriendListResponse>

    @GET("friend/requests")
    suspend fun getFriendRequests(): ApiEnvelope<FriendRequestsResponse>

    // 商家认证
    @GET("merchants/certify/status")
    suspend fun merchantCertifyStatus(): ApiEnvelope<MerchantCertification?>

    @POST("merchants/certify")
    suspend fun submitMerchantCertification(@Body body: MerchantCertifyRequest): ApiEnvelope<MerchantCertification>
    
    @POST("merchants/certify/confirm-active")
    suspend fun confirmActive(): ApiEnvelope<MerchantCertification>
    
    @POST("merchants/certify/ocr")
    suspend fun performBusinessOcr(@Body body: OcrRequest): ApiEnvelope<BusinessOcrResponse>

    @GET("users/{userId}/public")
    suspend fun getUserPublicProfile(@Path("userId") userId: String): ApiEnvelope<PublicUserResponse>

    @GET("users/search")
    suspend fun searchUsers(@Query("q") query: String): ApiEnvelope<List<PublicUserResponse>>

    // 签到相关
    @GET("user/signin/status")
    suspend fun getSignInStatus(): ApiEnvelope<SignInStatusResponse>

    @POST("user/signin/execute")
    suspend fun executeSignIn(): ApiEnvelope<SignInExecuteResponse>

    // OTA 版本检查（公开接口，无需鉴权；后台治理接口已物理剥离至独立管理端 QY_Admin）
    @GET("app/version")
    suspend fun getLatestAppVersion(): ApiEnvelope<AppVersionInfo>
}

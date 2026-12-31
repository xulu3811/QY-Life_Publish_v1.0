package com.qingyuan.lslife.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
enum class TradeMode {
    INFO_PUBLISH,
    INFO
}

@Serializable
enum class PostType {
    CLASSIFIED,
    MOMENT
}

@Serializable
data class ApiEnvelope<T>(
    val code: Int,
    val message: String,
    val data: T? = null,
)

@Serializable
data class Banner(
    val id: String,
    val title: String,
    val imageUrl: String,
    val linkUrl: String? = null,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
)

@Serializable
data class HomeMatrixData(
    val featuredMerchants: List<Post> = emptyList(),
    val specialOffers: List<Post> = emptyList(),
)

@Serializable
data class User(
    val id: String,
    val phone: String = "",
    val email: String? = null,
    val nickname: String = "",
    val role: String = "USER",
    val avatar: String? = null,
    val membershipTier: String = "free",
    val realNameStatus: String = "none",
    val realName: String? = null,
    val idCardMasked: String? = null,
    val walletBalance: Double = 0.0,
    val points: Int = 0,
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val favoritesCount: Int = 0,
    val footprintsCount: Int = 0,
    val identityType: String = "NORMAL",
    val creditScore: Int = 100,
    val status: String = "active",
    val profileReviewStatus: String = "APPROVED",
    val pendingNickname: String? = null,
    val pendingAvatar: String? = null,
    val privileges: JsonElement? = null
) {
    val isMerchant: Boolean
        get() = role == "MERCHANT_VERIFIED" || identityType == "MERCHANT_VERIFIED" || identityType == "MERCHANT"
}

@Serializable
data class AdminUserListItem(
    val id: String,
    val phone: String,
    val email: String? = null,
    val nickname: String,
    val avatar: String? = null,
    val status: String = "active",
    val createdAt: String
)

@Serializable
data class AdminUserListResponse(
    val items: List<AdminUserListItem>,
    val total: Int,
    val page: Int,
    val limit: Int
)

@Serializable
data class Reporter(
    val id: String,
    val nickname: String,
    val avatar: String? = null,
    val phone: String
)

@Serializable
data class Report(
    val id: String,
    val reporterId: String,
    val targetType: String,
    val targetId: String,
    val reason: String,
    val status: String,
    val createdAt: String,
    val updatedAt: String,
    val reporter: Reporter? = null,
    val targetTitle: String? = null
)

@Serializable
data class LoginResult(
    val token: String,
    val user: User,
    val refreshToken: String? = null,
    val isNewUser: Boolean? = null,
)



@Serializable
data class Merchant(
    val id: String,
    val name: String = "",
    val rating: Double = 5.0,
    val distance: Double = 0.0,
    val sales: Int = 0,
    val avgPrice: Double = 0.0,
    val tags: List<String> = emptyList(),
    val deliveryFee: Double = 0.0,
    val deliveryTime: Int = 0,
    val logo: String = "",
    val banner: String = "",
    val isFood: Boolean = false,
    val category: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val town: String? = null,
    val description: String = "",
    val address: String = "",
    val phone: String = "",
    val email: String? = null,
    val ownerId: String? = null,
)

@Serializable
data class MerchantPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val list: List<Merchant> = emptyList(),
)



@Serializable
data class Address(
    val id: String,
    val name: String,
    val phone: String,
    val email: String? = null,
    val tag: String,
    val address: String,
    val isDefault: Boolean,
)

@Serializable
data class Post(
    val id: String,
    val publisherType: String = "INDIVIDUAL",
    val merchantId: String? = null,
    val listingType: String = "GOODS",
    val category: String = "",
    val categoryId: String? = null,
    val title: String = "",
    val description: String = "",
    val priceType: String = "EXACT",
    val priceCents: Int? = null,
    val price: Double? = null,
    val priceMinCents: Int? = null,
    val priceMaxCents: Int? = null,
    val priceUnit: String? = null,
    val contactPhone: String? = null,
    val contactWechat: String? = null,
    val hasContactPhone: Boolean = false,
    val hasContactWechat: Boolean = false,
    @kotlinx.serialization.SerialName("tradeMode")
    val _tradeMode: TradeMode = TradeMode.INFO_PUBLISH,
    val postType: PostType = PostType.CLASSIFIED,
    val likeCount: Int = 0,
    val isSponsored: Boolean = false,
    val isFavorite: Boolean = false,
    val isFollowing: Boolean = false,
    val images: List<String> = emptyList(),
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val status: String = "PUBLISHED",
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val town: String? = null,
    val streetAddress: String? = null,
    val attributes: @Serializable(with = FlexibleJsonObjectSerializer::class) JsonObject = JsonObject(emptyMap()),
    val reviewNote: String? = null,
    val createdAt: String = "",
    val topic: String? = null,
    val linkedCommerceId: String? = null,
    val sellerType: String = "INDIVIDUAL",
    val marketingHook: String? = null,
    val isFeatured: Boolean = false,
    val isUrgent: Boolean = false,
    val isTop: Boolean = false,
    val distanceText: String? = null,
    val activeTimeText: String? = null,
    val badgeText: String? = null,
    val user: PostUser? = null,
    val merchant: PostMerchant? = null,
) {
    val tradeMode: TradeMode
        get() = com.qingyuan.lslife.feature.publish.getEffectiveTradeMode(_tradeMode, category)
}


@Serializable
data class PostMerchant(
    val name: String,
    val logo: String,
    val status: String? = null,
)

@Serializable
data class PostUser(
    val id: String? = null,
    val nickname: String? = null,
    val avatar: String? = null,
    val isMerchant: Boolean = false,
    val authLabel: String = "认证个人用户",
    val merchantId: String? = null,
    val identityType: String? = null
)

@Serializable
data class PostPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val list: List<Post> = emptyList(),
    val aggregations: Map<String, Map<String, Int>> = emptyMap(),
)

@Serializable
data class FavoriteToggleResponse(
    val isFavorite: Boolean = false,
    val likeCount: Int = 0
)

@Serializable
data class Quota(val used: Int = 0, val limit: Int = 10, val tier: String = "free", val remaining: Int? = null)

@Serializable
data class MembershipPlan(
    val tier: String = "vip",
    val name: String = "",
    val price: Double = 0.0,
    val period: String = "月",
    val benefits: List<String> = emptyList(),
    val skuCode: String? = null,
)

@Serializable
data class NotificationItem(
    val id: String,
    val type: String = "system",
    val title: String = "",
    val content: String = "",
    val orderId: String? = null,
    val read: Boolean = false,
    val createdAt: String = "",
)

@Serializable
data class NotificationResult(val list: List<NotificationItem> = emptyList(), val unread: Int = 0)

@Serializable
data class AiRecommendation(
    val merchantId: String,
    val itemId: String,
    val name: String,
    val price: Double,
)

@Serializable
data class AiReply(val reply: String, val recommendations: List<AiRecommendation> = emptyList())

@Serializable
data class ProfileUpdateRequest(
    val nickname: String? = null,
    val avatar: String? = null,
)

@Serializable
data class ChatUser(
    val id: String,
    val nickname: String,
    val avatar: String? = null,
    val realNameStatus: String? = null,
    val role: String? = null,
)

@Serializable
data class ChatSession(
    val id: String,
    val targetUser: ChatUser? = null,
    val lastMessage: String? = null,
    val unread: Int = 0,
    val updatedAt: String,
)

@Serializable
data class WalletTransaction(
    val id: String,
    val type: String, // points | cash
    val amount: Double,
    val balanceBefore: Double,
    val balanceAfter: Double,
    val bizType: String,
    val description: String? = null,
    val createdAt: String,
)

@Serializable
data class Pagination(
    val page: Int = 1,
    val limit: Int = 20,
    val total: Int = 0,
    val totalPages: Int = 1,
)

@Serializable
data class UserWalletResponse(
    val coinBalance: Int = 0,
    val totalRecharged: Double = 0.0,
    val exchangeRate: Int = 10,
    val balanceYuan: Double? = null,
)

@Serializable
data class WalletLog(
    val id: String,
    val userId: String = "",
    val amount: Int = 0,
    val balanceAfter: Int = 0,
    val tradeType: String = "",
    val relatedBizId: String? = null,
    val remark: String? = null,
    val createdAt: String = ""
)

@Serializable
data class WalletLogPage(
    val items: List<WalletLog> = emptyList(),
    val pagination: Pagination = Pagination()
)

@Serializable
data class RechargePackage(
    val id: Int = 0,
    val price: Double = 0.0,
    val coinsAmount: Int = 0,
    val bonusCoins: Int = 0,
    val totalCoins: Int? = null,
    val saveYuan: Double? = null,
    val exchangeRate: Int = 10,
    val isActive: Boolean = true,
    val skuCode: String? = null,
    val name: String? = null,
)

@Serializable
data class WechatQrDto(
    val qrImageUrl: String = "",
    val merchantName: String = "",
    val instructions: String = "",
    val paymentMode: String = "",
)

@Serializable
data class QrPaymentOrderDto(
    val orderId: String = "",
    val outTradeNo: String = "",
    val skuCode: String = "",
    val skuName: String = "",
    val amountCents: Long = 0,
    val amountYuan: String = "0.00",
    val payRemarkCode: String = "",
    val status: String = "PENDING",
    val expiresAt: String? = null,
    val wechatQr: WechatQrDto? = null,
)

@Serializable
data class MyBillingOrderDto(
    val id: String = "",
    val outTradeNo: String = "",
    val type: String = "",
    val skuCode: String? = null,
    val amountCents: Long = 0,
    val status: String = "",
    val payChannel: String = "",
    val payRemarkCode: String? = null,
    val verifiedAt: String? = null,
    val rejectReason: String? = null,
    val expiresAt: String? = null,
    val createdAt: String = "",
)

@Serializable
data class PrivateUploadDto(
    val privateKey: String = "",
    val mediaHash: String = "",
)

@Serializable
data class ConsumeRequest(
    val amount: Int,
    val tradeType: String,
    val relatedBizId: String? = null
)

@Serializable
data class DynamicField(
    val key: String,
    val label: String,
    val fieldType: String, // SELECT | MULTI_SELECT | SINGLE_CHOICE | MULTI_CHOICE | TEXT | NUMBER | BOOLEAN
    val required: Boolean = false,
    val placeholder: String? = null,
    val unit: String? = null,
    val options: List<String> = emptyList(),
)

@Serializable
enum class CategoryType {
    PRODUCT, SERVICE
}

@Serializable
data class CategoryNode(
    val id: String,
    val name: String,
    val icon: String? = null,
    val iconUrl: String? = null,
    val parentId: String? = null,
    val sortOrder: Int = 0,
    val isLeaf: Boolean = false,
    val isActive: Boolean = true,
    val isHot: Boolean = false,
    val tradeMode: TradeMode = TradeMode.INFO_PUBLISH,
    val type: CategoryType = CategoryType.PRODUCT,
    val attributeSchema: List<DynamicField> = emptyList(),
    val children: List<CategoryNode> = emptyList(),
)

@Serializable
data class CategorySchemaResponse(
    val categoryId: String,
    val name: String,
    val isLeaf: Boolean = false,
    val attributeSchema: List<DynamicField> = emptyList(),
)

@Serializable
data class ChatMessage(
    val id: String,
    val sessionId: String,
    val seq: Int = 0,
    val clientMsgId: String? = null,
    val senderId: String,
    val senderName: String? = null,
    val senderAvatar: String? = null,
    val type: String = "text",
    val content: String,
    val isRecalled: Boolean = false,
    val isEncrypted: Boolean = false,
    val evidenceHash: String? = null,
    val mediaHash: String? = null,
    val createdAt: String,
    @kotlinx.serialization.Transient val isOfflineSync: Boolean = false,
)

@Serializable
data class SendChatMessageRequest(
    val toUserId: String,
    val content: String,
    val type: String = "text",
    val clientMsgId: String,
    val mediaHash: String? = null,
)

@Serializable
data class ChatImageUploadResult(
    val url: String,
    val mediaHash: String
)

object FlexibleJsonObjectSerializer : KSerializer<JsonObject> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("FlexibleJsonObject")

    override fun serialize(encoder: Encoder, value: JsonObject) {
        JsonObject.serializer().serialize(encoder, value)
    }

    override fun deserialize(decoder: Decoder): JsonObject {
        val input = decoder as? JsonDecoder ?: return JsonObject(emptyMap())
        return try {
            val element = input.decodeJsonElement()
            when {
                element is JsonObject -> element
                element is JsonPrimitive && element.isString -> {
                    val str = element.content.trim()
                    if (str.startsWith("{") && str.endsWith("}")) {
                        Json.parseToJsonElement(str).jsonObject
                    } else {
                        JsonObject(emptyMap())
                    }
                }
                else -> JsonObject(emptyMap())
            }
        } catch (e: Exception) {
            JsonObject(emptyMap())
        }
    }
}


@Serializable
data class SignInStatusResponse(
    @SerialName("is_signed_today") val isSignedToday: Boolean = false,
    @SerialName("continuous_days") val continuousDays: Int = 0
)

@Serializable
data class SignInExecuteResponse(
    val success: Boolean = false,
    @SerialName("reward_coins") val rewardCoins: Int = 0,
    @SerialName("current_continuous_days") val currentContinuousDays: Int = 0,
    @SerialName("balance_after") val balanceAfter: Int? = null
)

// ============ OTA 版本升级 ============
@Serializable
data class AppVersionInfo(
    val id: String,
    val versionName: String,
    val versionCode: Int,
    val downloadUrl: String,
    val releaseNotes: String,
    val isForced: Boolean,
    val isActive: Boolean = true,
    val fileSize: Long? = null,
    val sha256: String? = null,
    val md5: String? = null,
    val createdAt: String? = null,
)

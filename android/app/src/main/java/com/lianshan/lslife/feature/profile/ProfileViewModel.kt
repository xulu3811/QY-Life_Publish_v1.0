package com.qingyuan.lslife.feature.profile

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.AuthRepository
import com.qingyuan.lslife.core.data.ImRepository
import com.qingyuan.lslife.core.data.LsRepository
import com.qingyuan.lslife.core.model.MembershipPlan
import com.qingyuan.lslife.core.model.MyBillingOrderDto
import com.qingyuan.lslife.core.model.SignInStatusResponse
import com.qingyuan.lslife.core.model.User
import com.qingyuan.lslife.core.network.ApiService
import com.qingyuan.lslife.core.network.SubmitPaymentProofRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

data class ActivePaymentOrder(
    val orderId: String = "",
    val skuName: String = "",
    val amountYuan: Double = 0.0,
    val payRemarkCode: String? = null,
    val merchantName: String = "清远同城官方收款商户",
    val wechatQrUrl: String? = null,
    val instructions: String = "请使用微信扫描上方收款码完成付款，并在转账备注中填写核对码；点击“我已微信扫码付款”后收到款项即刻开通会员",
    val awaitingVerify: Boolean = false,
    val confirmedMessage: String? = null,
    val errorMessage: String? = null,
)

data class ProfileUiState(
    val loading: Boolean = true,
    val user: User? = null,
    val plans: List<MembershipPlan> = emptyList(),
    val unread: Int = 0,
    val pendingReviews: Int = 0,
    val message: String? = null,
    val loggedOut: Boolean = false,
    val realNameSubmitting: Boolean = false,
    val merchantCertStatus: String? = null,
    val signInStatus: SignInStatusResponse? = null,
    val isSigningIn: Boolean = false,
    val paymentSheetVisible: Boolean = false,
    val paymentLoadingOrder: Boolean = false,
    val activePaymentOrder: ActivePaymentOrder? = null,
    val paymentSubmitting: Boolean = false,
    val pendingMembershipOrder: MyBillingOrderDto? = null,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val repo: LsRepository,
    private val signInRepository: SignInRepository,
    private val api: ApiService,
    private val imRepository: ImRepository,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state

    init {
        viewModelScope.launch {
            authRepository.currentUser.collect { user ->
                _state.update { it.copy(user = user) }
            }
        }
        viewModelScope.launch {
            imRepository.paymentEvents.collect { ev ->
                load(isSilent = true)
                _state.update { s ->
                    if (ev.confirmed) {
                        val updatedActive = s.activePaymentOrder?.copy(
                            awaitingVerify = false,
                            confirmedMessage = ev.summary,
                            errorMessage = null,
                        )
                        s.copy(
                            activePaymentOrder = updatedActive,
                            pendingMembershipOrder = null,
                            message = ev.summary,
                        )
                    } else {
                        s.copy(
                            activePaymentOrder = s.activePaymentOrder?.copy(
                                awaitingVerify = false,
                                errorMessage = ev.summary,
                            ),
                            message = "${ev.title}：${ev.summary}",
                        )
                    }
                }
            }
        }
    }

    fun load(isSilent: Boolean = false) {
        viewModelScope.launch {
            if (!isSilent || _state.value.user == null) {
                _state.update { it.copy(loading = true) }
            }
            authRepository.me()
                .onSuccess {
                    _state.update { it.copy(loading = false) }
                }
                .onFailure { e -> _state.update { it.copy(loading = false, message = "获取用户信息失败") } }
            repo.plans().onSuccess { p -> _state.update { it.copy(plans = p) } }
            repo.notifications().onSuccess { n -> _state.update { it.copy(unread = n.unread) } }
            repo.getMerchantCertifyStatus().onSuccess { cert -> 
                _state.update { it.copy(merchantCertStatus = cert?.status) }
            }
            try {
                val status = signInRepository.getStatus()
                _state.update { it.copy(signInStatus = status) }
            } catch (e: Exception) {
                // Ignore error
            }
            runCatching { api.getMyBillingOrders().data.orEmpty() }
                .onSuccess { list ->
                    val pending = list.firstOrNull {
                        it.status == "AWAITING_VERIFY" && it.type.startsWith("MEMBERSHIP")
                    }
                    _state.update { it.copy(pendingMembershipOrder = pending) }
                }
        }
    }

    fun confirmMerchantActive() {
        viewModelScope.launch {
            val res = repo.confirmActive()
            if (res.isSuccess) {
                _state.update { it.copy(message = "打卡成功，店铺状态已恢复") }
                load(isSilent = true)
            } else {
                _state.update { it.copy(message = res.exceptionOrNull()?.message ?: "打卡失败") }
            }
        }
    }

    fun startMembershipOrder(plan: MembershipPlan) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    paymentSheetVisible = true,
                    paymentLoadingOrder = true,
                    paymentSubmitting = false,
                    activePaymentOrder = ActivePaymentOrder(
                        skuName = plan.name,
                        amountYuan = plan.price,
                    ),
                )
            }
            repo.subscribe(tier = plan.tier, skuCode = plan.skuCode)
                .onSuccess { dto ->
                    val amountYuan = dto.amountYuan.toDoubleOrNull()
                        ?: (dto.amountCents / 100.0).takeIf { it > 0.0 }
                        ?: plan.price
                    val qrUrl = dto.wechatQr?.qrImageUrl?.takeIf { it.isNotBlank() }
                    val merchantName = dto.wechatQr?.merchantName?.takeIf { it.isNotBlank() }
                        ?: "清远同城官方收款商户"
                    val instructions = dto.wechatQr?.instructions?.takeIf { it.isNotBlank() }
                        ?: "请使用微信扫描上方收款码完成付款，并在微信转账备注中填写核对码；点击“我已微信扫码付款”后收到款项即刻开通会员"

                    _state.update {
                        it.copy(
                            paymentLoadingOrder = false,
                            activePaymentOrder = ActivePaymentOrder(
                                orderId = dto.orderId,
                                skuName = dto.skuName.ifBlank { plan.name },
                                amountYuan = amountYuan,
                                payRemarkCode = dto.payRemarkCode.takeIf { c -> c.isNotBlank() },
                                merchantName = merchantName,
                                wechatQrUrl = qrUrl,
                                instructions = instructions,
                                awaitingVerify = dto.status == "AWAITING_VERIFY",
                            ),
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            paymentLoadingOrder = false,
                            activePaymentOrder = it.activePaymentOrder?.copy(
                                errorMessage = e.message ?: "创建会员订单失败，请重试",
                            ),
                        )
                    }
                }
        }
    }

    fun submitMembershipPaymentProof(orderId: String, proofUri: Uri? = null) {
        if (orderId.isBlank()) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    paymentSubmitting = true,
                    activePaymentOrder = it.activePaymentOrder?.copy(errorMessage = null),
                )
            }
            runCatching {
                var privateProofKey: String? = null
                if (proofUri != null) {
                    val part = withContext(Dispatchers.IO) {
                        createSingleImageMultipart(proofUri, appContext, "payment_proof.jpg", "image")
                    } ?: throw IllegalStateException("付款截图读取失败，请重选图片")
                    val bucketBody = "payment".toRequestBody("text/plain".toMediaTypeOrNull())
                    val up = api.uploadPrivateProof(part, bucketBody)
                    if (up.code != 0 || up.data?.privateKey.isNullOrBlank()) {
                        throw IllegalStateException(up.message.ifBlank { "付款截图上传失败" })
                    }
                    privateProofKey = up.data!!.privateKey
                }
                api.submitWechatPaymentProof(orderId, SubmitPaymentProofRequest(paymentProofUrl = privateProofKey))
            }.onSuccess { env ->
                if (env.code == 0) {
                    _state.update {
                        it.copy(
                            paymentSubmitting = false,
                            activePaymentOrder = it.activePaymentOrder?.copy(
                                awaitingVerify = true,
                                errorMessage = null,
                            ),
                            message = env.message.ifBlank { "已通知清远运营台核对微信收款，核实到账后即刻为您开通会员！" },
                        )
                    }
                    load(isSilent = true)
                } else {
                    _state.update {
                        it.copy(
                            paymentSubmitting = false,
                            activePaymentOrder = it.activePaymentOrder?.copy(errorMessage = env.message),
                        )
                    }
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        paymentSubmitting = false,
                        activePaymentOrder = it.activePaymentOrder?.copy(
                            errorMessage = e.message ?: "提交付款提醒失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun dismissPaymentOrder() = _state.update {
        it.copy(
            paymentSheetVisible = false,
            paymentLoadingOrder = false,
            paymentSubmitting = false,
            activePaymentOrder = null,
        )
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun logout() {
        viewModelScope.launch {
            authRepository.logout()
            _state.update { it.copy(loggedOut = true) }
        }
    }

    fun submitRealName(
        name: String, 
        idCard: String, 
        frontUri: android.net.Uri, 
        backUri: android.net.Uri, 
        context: android.content.Context
    ) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _state.update { it.copy(realNameSubmitting = true, message = "正在上传照片...") }
            try {
                val parts = listOf(
                    createMultipart(frontUri, context, "front.jpg"),
                    createMultipart(backUri, context, "back.jpg")
                )
                
                val res = repo.uploadImagesBatch(parts.filterNotNull())
                if (res.isFailure || res.getOrNull()?.urls?.size != 2) {
                    _state.update { it.copy(realNameSubmitting = false, message = "图片上传失败，请重试") }
                    return@launch
                }
                val urls = res.getOrNull()!!.urls

                _state.update { it.copy(message = "正在提交认证资料...") }
                authRepository.realName(name, idCard, urls[0], urls[1])
                    .onSuccess { 
                        _state.update { it.copy(realNameSubmitting = false, message = "认证资料已提交，请等待审核") }
                        load()
                    }
                    .onFailure { e ->
                        _state.update { it.copy(realNameSubmitting = false, message = e.message ?: "提交失败") }
                    }
            } catch (e: Exception) {
                _state.update { it.copy(realNameSubmitting = false, message = "处理失败: ${e.message}") }
            }
        }
    }
    
    fun performOcr(frontUri: android.net.Uri, context: android.content.Context, onResult: (String, String) -> Unit) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _state.update { it.copy(message = "正在识别身份信息...") }
            try {
                val part = createMultipart(frontUri, context, "front_ocr.jpg") ?: return@launch
                val uploadRes = repo.uploadImagesBatch(listOf(part))
                if (uploadRes.isSuccess && uploadRes.getOrNull()?.urls?.isNotEmpty() == true) {
                    val url = uploadRes.getOrNull()!!.urls[0]
                    authRepository.performOcr(url).onSuccess {
                        onResult(it.realName, it.idCard)
                        _state.update { s -> s.copy(message = "识别成功") }
                    }.onFailure { e ->
                        _state.update { s -> s.copy(message = "识别失败: ${e.message}") }
                    }
                } else {
                    _state.update { it.copy(message = "图片上传失败") }
                }
            } catch (e: Exception) {
                _state.update { it.copy(message = "识别出错: ${e.message}") }
            }
        }
    }
    
    private fun createMultipart(uri: android.net.Uri, context: android.content.Context, filename: String): okhttp3.MultipartBody.Part? =
        createSingleImageMultipart(uri, context, filename, "images")

    private fun createSingleImageMultipart(
        uri: android.net.Uri,
        context: android.content.Context,
        filename: String,
        fieldName: String,
    ): okhttp3.MultipartBody.Part? {
        val inputStream = context.contentResolver.openInputStream(uri) ?: return null
        val tempFile = java.io.File(context.cacheDir, filename)
        tempFile.outputStream().use { out -> inputStream.use { it.copyTo(out) } }

        // 压缩图片至2MB以内，避免超过服务端5MB限制
        val compressedBytes = com.qingyuan.lslife.feature.publish.ImageCompressor.compress(context, tempFile.absolutePath, 2 * 1024 * 1024, 1920)

        val reqFile = okhttp3.RequestBody.create(
            "image/jpeg".toMediaTypeOrNull(), compressedBytes
        )
        return okhttp3.MultipartBody.Part.createFormData(fieldName, filename, reqFile)
    }

    fun executeSignIn() {
        viewModelScope.launch {
            _state.update { it.copy(isSigningIn = true) }
            try {
                val res = signInRepository.executeSignIn()
                if (res.success) {
                    _state.update { 
                        it.copy(
                            isSigningIn = false, 
                            message = "签到成功！获得 ${res.rewardCoins} PC（清远币）",
                            signInStatus = SignInStatusResponse(true, res.currentContinuousDays),
                            user = it.user?.copy(walletBalance = res.balanceAfter?.toDouble() ?: it.user.walletBalance)
                        ) 
                    }
                } else {
                    _state.update { it.copy(isSigningIn = false, message = "签到失败") }
                }
            } catch (e: Exception) {
                _state.update { it.copy(isSigningIn = false, message = e.message ?: "签到失败") }
            }
        }
    }
}

package com.qingyuan.lslife.feature.wallet

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qingyuan.lslife.core.data.ImRepository
import com.qingyuan.lslife.core.model.MyBillingOrderDto
import com.qingyuan.lslife.core.model.RechargePackage
import com.qingyuan.lslife.core.model.WalletLog
import com.qingyuan.lslife.feature.profile.ActivePaymentOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

data class WalletUiState(
    val isLoading: Boolean = false,
    val coinBalance: Int = 0,
    val packages: List<RechargePackage> = emptyList(),
    val selectedPackageId: Int? = null,
    val logs: List<WalletLog> = emptyList(),
    val isLoadingLogs: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val paymentSheetVisible: Boolean = false,
    val paymentLoadingOrder: Boolean = false,
    val paymentSubmitting: Boolean = false,
    val activePaymentOrder: ActivePaymentOrder? = null,
    val pendingCoinOrder: MyBillingOrderDto? = null,
)

@HiltViewModel
class WalletViewModel @Inject constructor(
    private val walletRepository: WalletRepository,
    private val imRepository: ImRepository,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val defaultPackages = listOf(
        RechargePackage(id = 1, skuCode = "coin_10", name = "100 清远币 (PC)", price = 10.0, coinsAmount = 100, bonusCoins = 0, totalCoins = 100, saveYuan = 0.0, exchangeRate = 10),
        RechargePackage(id = 2, skuCode = "coin_50", name = "550 清远币 (PC)", price = 50.0, coinsAmount = 500, bonusCoins = 50, totalCoins = 550, saveYuan = 5.0, exchangeRate = 10),
        RechargePackage(id = 3, skuCode = "coin_100", name = "1200 清远币 (PC)", price = 100.0, coinsAmount = 1000, bonusCoins = 200, totalCoins = 1200, saveYuan = 20.0, exchangeRate = 10),
    )

    private val _uiState = MutableStateFlow(WalletUiState())
    val uiState: StateFlow<WalletUiState> = _uiState.asStateFlow()

    init {
        loadWalletData()
        viewModelScope.launch {
            imRepository.paymentEvents.collect { ev ->
                loadWalletData()
                loadLogs()
                _uiState.update { s ->
                    if (ev.confirmed) {
                        s.copy(
                            activePaymentOrder = s.activePaymentOrder?.copy(
                                awaitingVerify = false,
                                confirmedMessage = ev.summary,
                                errorMessage = null,
                            ),
                            pendingCoinOrder = null,
                            message = ev.summary,
                        )
                    } else {
                        s.copy(
                            activePaymentOrder = s.activePaymentOrder?.copy(
                                awaitingVerify = false,
                                errorMessage = ev.summary,
                            ),
                            error = "${ev.title}：${ev.summary}",
                        )
                    }
                }
            }
        }
    }

    fun loadWalletData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val walletInfo = runCatching { walletRepository.getWalletInfo() }.getOrNull()
                val pkgList = runCatching { walletRepository.getPackages() }.getOrNull()
                val myOrders = runCatching { walletRepository.getMyBillingOrders() }.getOrDefault(emptyList())
                val pendingCoin = myOrders.firstOrNull {
                    it.status == "AWAITING_VERIFY" && it.type == "COIN_RECHARGE"
                }

                val finalPackages = if (!pkgList.isNullOrEmpty()) pkgList else defaultPackages
                val prevSelected = _uiState.value.selectedPackageId
                val nextSelected = finalPackages.firstOrNull { it.id == prevSelected }?.id
                    ?: finalPackages.getOrNull(1)?.id
                    ?: finalPackages.firstOrNull()?.id

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        coinBalance = walletInfo?.coinBalance ?: it.coinBalance,
                        packages = finalPackages,
                        selectedPackageId = nextSelected,
                        pendingCoinOrder = pendingCoin,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        packages = defaultPackages,
                        selectedPackageId = defaultPackages.first().id,
                        error = e.message ?: "加载失败"
                    )
                }
            }
        }
    }

    fun loadLogs() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLogs = true) }
            try {
                val logPage = walletRepository.getLogs(page = 1, limit = 50)
                _uiState.update { it.copy(isLoadingLogs = false, logs = logPage.items) }
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingLogs = false) }
            }
        }
    }

    fun selectPackage(packageId: Int) {
        _uiState.update { it.copy(selectedPackageId = packageId) }
    }

    fun startRechargeOrder() {
        val pkg = _uiState.value.packages.find { it.id == _uiState.value.selectedPackageId } ?: return
        val pkgLabel = pkg.name?.takeIf { it.isNotBlank() }
            ?: "${pkg.coinsAmount + pkg.bonusCoins} 清远币 (PC)"

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    paymentSheetVisible = true,
                    paymentLoadingOrder = true,
                    paymentSubmitting = false,
                    activePaymentOrder = ActivePaymentOrder(
                        skuName = pkgLabel,
                        amountYuan = pkg.price,
                    ),
                )
            }
            runCatching {
                walletRepository.createRechargeOrder(skuCode = pkg.skuCode, packageId = pkg.id)
            }.onSuccess { dto ->
                val amountYuan = dto.amountYuan.toDoubleOrNull()
                    ?: (dto.amountCents / 100.0).takeIf { it > 0.0 }
                    ?: pkg.price
                _uiState.update {
                    it.copy(
                        paymentLoadingOrder = false,
                        activePaymentOrder = ActivePaymentOrder(
                            orderId = dto.orderId,
                            skuName = dto.skuName.ifBlank { pkgLabel },
                            amountYuan = amountYuan,
                            payRemarkCode = dto.payRemarkCode.takeIf { c -> c.isNotBlank() },
                            merchantName = dto.wechatQr?.merchantName?.takeIf { m -> m.isNotBlank() } ?: "清远同城官方收款商户",
                            wechatQrUrl = dto.wechatQr?.qrImageUrl?.takeIf { u -> u.isNotBlank() },
                            instructions = dto.wechatQr?.instructions?.takeIf { n -> n.isNotBlank() }
                                ?: "请使用微信扫描上方收款码完成付款，并在微信转账备注填写核对码；点击“我已微信扫码付款”后收到款项即刻发放清远币",
                            awaitingVerify = dto.status == "AWAITING_VERIFY",
                        ),
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        paymentLoadingOrder = false,
                        activePaymentOrder = it.activePaymentOrder?.copy(
                            errorMessage = e.message ?: "创建充值订单失败，请稍后重试",
                        ),
                    )
                }
            }
        }
    }

    fun submitRechargePaymentProof(orderId: String, proofUri: Uri? = null) {
        if (orderId.isBlank()) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    paymentSubmitting = true,
                    activePaymentOrder = it.activePaymentOrder?.copy(errorMessage = null),
                )
            }
            runCatching {
                var proofKey: String? = null
                if (proofUri != null) {
                    val part = withContext(Dispatchers.IO) {
                        val inputStream = appContext.contentResolver.openInputStream(proofUri) ?: return@withContext null
                        val tempFile = java.io.File(appContext.cacheDir, "wallet_proof.jpg")
                        tempFile.outputStream().use { out -> inputStream.use { it.copyTo(out) } }
                        val compressed = com.qingyuan.lslife.feature.publish.ImageCompressor.compress(
                            appContext,
                            tempFile.absolutePath,
                            2 * 1024 * 1024,
                            1920
                        )
                        val reqFile = compressed.toRequestBody("image/jpeg".toMediaTypeOrNull())
                        MultipartBody.Part.createFormData("image", "wallet_proof.jpg", reqFile)
                    } ?: throw IllegalStateException("付款截图读取失败，请重选")
                    val bucket = "payment".toRequestBody("text/plain".toMediaTypeOrNull())
                    proofKey = walletRepository.uploadPrivateProof(part, bucket).privateKey
                }
                walletRepository.submitPaymentProof(orderId, proofKey)
            }.onSuccess { msg ->
                _uiState.update {
                    it.copy(
                        paymentSubmitting = false,
                        activePaymentOrder = it.activePaymentOrder?.copy(
                            awaitingVerify = true,
                            errorMessage = null,
                        ),
                        message = msg,
                    )
                }
                loadWalletData()
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        paymentSubmitting = false,
                        activePaymentOrder = it.activePaymentOrder?.copy(
                            errorMessage = e.message ?: "提交付款提醒失败，请重试",
                        ),
                    )
                }
            }
        }
    }

    fun dismissPaymentOrder() {
        _uiState.update {
            it.copy(
                paymentSheetVisible = false,
                paymentLoadingOrder = false,
                paymentSubmitting = false,
                activePaymentOrder = null,
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }
}

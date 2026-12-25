package com.qingyuan.lslife.feature.wallet

import com.qingyuan.lslife.core.model.ConsumeRequest
import com.qingyuan.lslife.core.model.MyBillingOrderDto
import com.qingyuan.lslife.core.model.PrivateUploadDto
import com.qingyuan.lslife.core.model.QrPaymentOrderDto
import com.qingyuan.lslife.core.model.RechargePackage
import com.qingyuan.lslife.core.model.UserWalletResponse
import com.qingyuan.lslife.core.model.WalletLogPage
import com.qingyuan.lslife.core.network.ApiService
import com.qingyuan.lslife.core.network.RechargeWalletRequest
import com.qingyuan.lslife.core.network.SubmitPaymentProofRequest
import okhttp3.MultipartBody
import okhttp3.RequestBody
import javax.inject.Inject

class WalletRepository @Inject constructor(
    private val apiService: ApiService
) {
    suspend fun getWalletInfo(): UserWalletResponse {
        val response = apiService.getWalletInfo()
        if (response.code != 0) {
            throw Exception(response.message.ifBlank { "获取钱包信息失败" })
        }
        return response.data!!
    }

    suspend fun getPackages(): List<RechargePackage> {
        val response = apiService.getRechargePackages()
        if (response.code != 0) {
            throw Exception(response.message.ifBlank { "获取套餐失败" })
        }
        return response.data ?: emptyList()
    }

    suspend fun getLogs(page: Int, limit: Int): WalletLogPage {
        val response = apiService.getWalletLogs(page, limit)
        if (response.code != 0) {
            throw Exception(response.message.ifBlank { "获取账单明细失败" })
        }
        return response.data!!
    }

    suspend fun consumeCoins(amount: Int, tradeType: String, relatedBizId: String? = null) {
        val response = apiService.consumeCoins(ConsumeRequest(amount, tradeType, relatedBizId))
        if (response.code != 0) {
            throw Exception(response.message.ifBlank { "扣费失败" })
        }
    }

    suspend fun createRechargeOrder(skuCode: String?, packageId: Int?): QrPaymentOrderDto {
        val response = apiService.rechargeWallet(
            RechargeWalletRequest(skuCode = skuCode, packageId = packageId)
        )
        if (response.code != 0 || response.data == null) {
            throw Exception(response.message.ifBlank { "创建充值订单失败" })
        }
        return response.data
    }

    suspend fun uploadPrivateProof(part: MultipartBody.Part, bucket: RequestBody): PrivateUploadDto {
        val response = apiService.uploadPrivateProof(part, bucket)
        if (response.code != 0 || response.data == null) {
            throw Exception(response.message.ifBlank { "上传付款截图失败" })
        }
        return response.data
    }

    suspend fun submitPaymentProof(orderId: String, paymentProofUrl: String?): String {
        val response = apiService.submitWechatPaymentProof(
            orderId = orderId,
            body = SubmitPaymentProofRequest(paymentProofUrl = paymentProofUrl),
        )
        if (response.code != 0) {
            throw Exception(response.message.ifBlank { "提交付款提醒失败" })
        }
        return response.message.ifBlank { "已通知清远运营台核实微信收款，核实到账后即刻发放清远币！" }
    }

    suspend fun getMyBillingOrders(): List<MyBillingOrderDto> {
        val response = apiService.getMyBillingOrders()
        return if (response.code == 0) response.data.orEmpty() else emptyList()
    }
}

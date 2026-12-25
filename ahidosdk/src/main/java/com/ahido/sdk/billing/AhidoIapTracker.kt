package com.ahido.sdk.billing

import android.os.Bundle
import android.util.Log
import com.ahido.sdk.AhidoSdk
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase

object AhidoIapTracker {
    private const val TAG = "AhidoIapTracker"

    const val EVENT_PAYWALL_VIEW = "paywall_view"
    const val EVENT_IAP_CLICK = "iap_click"
    const val EVENT_START_TRIAL = "start_trial"
    const val EVENT_PURCHASE = "purchase"
    const val EVENT_SUBSCRIBE = "subscribe"
    const val EVENT_IAP_CANCEL = "iap_cancel"
    const val EVENT_IAP_FAILED = "iap_failed"

    fun trackPaywallView(placement: String, extras: Bundle? = null) {
        val params = Bundle().apply {
            extras?.let { putAll(it) }
            putString("placement", placement)
        }
        Log.d(TAG, "Paywall view: placement=$placement")
        AhidoSdk.tracker.logEvent(EVENT_PAYWALL_VIEW, params)
    }

    fun trackIapClick(
        productDetails: ProductDetails,
        placement: String = "default",
        offerToken: String? = null
    ) {
        val info = productDetails.toAhidoProductInfo(offerToken)
        val params = Bundle().apply {
            putString("product_id", info.productId)
            putString("product_type", info.productType)
            putString("placement", placement)
            putDouble("price", info.priceAmount)
            putString("currency", info.currencyCode)
            putBoolean("is_trial", info.hasFreeTrial)
            info.trialPeriod?.let { putString("trial_period", it) }
            info.billingPeriod?.let { putString("billing_period", it) }
            info.basePlanId?.let { putString("base_plan_id", it) }
            info.offerId?.let { putString("offer_id", it) }
        }
        Log.d(TAG, "IAP click: product=${info.productId}, placement=$placement, isTrial=${info.hasFreeTrial}")
        AhidoSdk.tracker.logEvent(EVENT_IAP_CLICK, params)
    }

    fun trackIapClick(
        productId: String,
        placement: String = "default",
        isTrial: Boolean = false,
        price: Double? = null,
        currency: String? = null
    ) {
        val params = Bundle().apply {
            putString("product_id", productId)
            putString("placement", placement)
            putBoolean("is_trial", isTrial)
            price?.let { putDouble("price", it) }
            currency?.let { putString("currency", it) }
        }
        Log.d(TAG, "IAP click: product=$productId, placement=$placement, isTrial=$isTrial")
        AhidoSdk.tracker.logEvent(EVENT_IAP_CLICK, params)
    }

    fun trackPurchaseSuccess(
        purchase: Purchase,
        productInfo: AhidoProductInfo? = null,
        placement: String? = null
    ) {
        val productId = productInfo?.productId ?: purchase.productIds.firstOrNull() ?: "unknown"
        val orderId = purchase.orderId ?: ""

        if (productInfo?.hasFreeTrial == true) {
            val params = Bundle().apply {
                putString("product_id", productId)
                putString("product_type", productInfo.productType)
                putString("order_id", orderId)
                putDouble("trial_price", productInfo.priceAmount)
                putString("currency", productInfo.currencyCode)
                putBoolean("is_trial", true)
                productInfo.trialPeriod?.let { putString("trial_period", it) }
                productInfo.billingPeriod?.let { putString("billing_period", it) }
                placement?.let { putString("placement", it) }
            }
            Log.d(TAG, "Start Trial: product=$productId, trialPeriod=${productInfo.trialPeriod}, placement=$placement")
            AhidoSdk.tracker.logEvent(EVENT_START_TRIAL, params)
            return
        }

        val isSub = productInfo?.productType == BillingClient.ProductType.SUBS
        val eventName = if (isSub) EVENT_SUBSCRIBE else EVENT_PURCHASE
        val paidAmount = when {
            productInfo == null -> null
            productInfo.hasIntroOffer && productInfo.introPriceAmount != null -> productInfo.introPriceAmount
            else -> productInfo.priceAmount
        }
        val currency = productInfo?.currencyCode ?: "USD"

        val params = Bundle().apply {
            putString("product_id", productId)
            putString("order_id", orderId)
            putString("currency", currency)
            putBoolean("is_trial", false)
            paidAmount?.let { putDouble("value", it) }
            productInfo?.productType?.let { putString("product_type", it) }
            productInfo?.billingPeriod?.let { putString("billing_period", it) }
            placement?.let { putString("placement", it) }
        }
        Log.d(TAG, "Purchase Success ($eventName): product=$productId, value=$paidAmount $currency, placement=$placement")
        AhidoSdk.tracker.logEvent(eventName, params)
    }

    fun trackIapCancel(productId: String? = null, placement: String? = null) {
        val params = Bundle().apply {
            productId?.let { putString("product_id", it) }
            placement?.let { putString("placement", it) }
        }
        Log.d(TAG, "IAP cancelled: product=$productId, placement=$placement")
        AhidoSdk.tracker.logEvent(EVENT_IAP_CANCEL, params)
    }

    fun trackIapFailed(
        productId: String? = null,
        responseCode: Int,
        debugMessage: String,
        placement: String? = null
    ) {
        val params = Bundle().apply {
            productId?.let { putString("product_id", it) }
            putInt("response_code", responseCode)
            putString("error_message", debugMessage)
            placement?.let { putString("placement", it) }
        }
        Log.d(TAG, "IAP failed: product=$productId, code=$responseCode, placement=$placement")
        AhidoSdk.tracker.logEvent(EVENT_IAP_FAILED, params)
    }
}

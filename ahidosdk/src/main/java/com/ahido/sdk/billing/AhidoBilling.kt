package com.ahido.sdk.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.coroutines.resume
import com.ahido.sdk.AhidoSdk

class AhidoBilling(context: Context, val config: Config) : PurchasesUpdatedListener {

    private var billingClient: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val _purchaseEvents = MutableSharedFlow<PurchaseResult>(
        replay = 1,
        extraBufferCapacity = 64,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    
    /**
     * Flow that emits purchase results (Success, Cancelled, Error).
     */
    val purchaseEvents: SharedFlow<PurchaseResult> = _purchaseEvents.asSharedFlow()

    private var isConnected = false
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 5

    init {
        if (config.enableBilling) {
            connectToBilling()
        }
    }

    private fun connectToBilling() {
        if (!config.enableBilling) return
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    isConnected = true
                    reconnectAttempts = 0 // Reset reconnect counter on successful connection
                    Log.d("AhidoBilling", "Billing Service connected successfully.")
                    // Automatically restore purchases to verify "Remove Ads" status
                    restorePurchases()
                } else {
                    Log.e("AhidoBilling", "Billing setup failed: ${billingResult.debugMessage}")
                }
            }

            override fun onBillingServiceDisconnected() {
                isConnected = false
                Log.w("AhidoBilling", "Billing Service disconnected. Attempting to reconnect...")
                retryConnectionWithBackoff()
            }
        })
    }

    private fun retryConnectionWithBackoff() {
        if (!config.enableBilling) return
        if (reconnectAttempts < maxReconnectAttempts) {
            val delayMs = java.lang.Math.pow(2.0, reconnectAttempts.toDouble()).toLong() * 1000L
            reconnectAttempts++
            scope.launch {
                delay(delayMs)
                Log.d("AhidoBilling", "Retrying billing service connection (Attempt $reconnectAttempts)...")
                connectToBilling()
            }
        } else {
            Log.e("AhidoBilling", "Max billing service reconnection attempts reached.")
        }
    }

    /**
     * Queries Google Play for all active purchases and subscriptions.
     * Automatically syncs the Ads-Disabled state based on whether any active purchase/subscription
     * matches the configured [Config.removeAdsProductIds].
     *
     * Only updates the persisted state when both INAPP and SUBS queries succeed so transient
     * billing errors never accidentally re-enable ads for paying users.
     */
    fun restorePurchases() {
        if (!isConnected) return

        val removeAdsIds = config.removeAdsProductIds
        if (removeAdsIds.isEmpty()) return

        scope.launch {
            val inAppPurchases = queryPurchasesByType(BillingClient.ProductType.INAPP)
            val subsPurchases = queryPurchasesByType(BillingClient.ProductType.SUBS)

            // Only sync state if both queries succeeded to avoid false resets on transient errors.
            if (inAppPurchases == null || subsPurchases == null) {
                Log.w("AhidoBilling", "Skipping ads state sync: failed to query active purchases.")
                return@launch
            }

            val allActive = (inAppPurchases + subsPurchases).filter {
                it.purchaseState == Purchase.PurchaseState.PURCHASED
            }
            val hasRemoveAds = allActive.any { purchase ->
                purchase.products.any { productId -> removeAdsIds.contains(productId) }
            }

            if (hasRemoveAds) {
                Log.d("AhidoBilling", "Active 'Remove Ads' entitlement found. Disabling ads.")
                AhidoSdk.setAdsDisabled(true)
            } else if (AhidoSdk.isAdsDisabled) {
                Log.d("AhidoBilling", "No active 'Remove Ads' entitlement found (expired/refunded). Re-enabling ads.")
                AhidoSdk.setAdsDisabled(false)
            }
        }
    }

    private suspend fun queryPurchasesByType(productType: String): List<Purchase>? =
        suspendCancellableCoroutine { continuation ->
            val params = QueryPurchasesParams.newBuilder()
                .setProductType(productType)
                .build()
            billingClient.queryPurchasesAsync(params) { billingResult, purchasesList ->
                if (!continuation.isActive) return@queryPurchasesAsync
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    continuation.resume(purchasesList)
                } else {
                    Log.e("AhidoBilling", "Failed to query $productType purchases: ${billingResult.debugMessage}")
                    continuation.resume(null)
                }
            }
        }

    /**
     * Queries product details (Subscriptions or In-app Products).
     */
    suspend fun queryProductDetails(
        productIds: List<String>,
        productType: String = BillingClient.ProductType.INAPP
    ): List<ProductDetails>? = suspendCancellableCoroutine { continuation ->
        if (!isConnected) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }

        val productList = productIds.map { productId ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(productType)
                .build()
        }

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, productDetailsResult ->
            if (!continuation.isActive) return@queryProductDetailsAsync
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                continuation.resume(productDetailsResult.productDetailsList)
            } else {
                Log.e("AhidoBilling", "Failed to query products: ${billingResult.debugMessage}")
                continuation.resume(null)
            }
        }
    }

    /**
     * Launches the Google Play billing purchase flow for both INAPP products and SUBS.
     *
     * @param activity The current Activity.
     * @param productDetails ProductDetails returned by [queryProductDetails].
     * @param offerToken Optional offer token for [BillingClient.ProductType.SUBS].
     *   If null for a subscription, the SDK automatically uses the first available offer token.
     */
    fun launchPurchaseFlow(
        activity: Activity,
        productDetails: ProductDetails,
        offerToken: String? = null
    ): BillingResult {
        if (!isConnected) {
            return BillingResult.newBuilder()
                .setResponseCode(BillingClient.BillingResponseCode.SERVICE_DISCONNECTED)
                .setDebugMessage("Billing client is not connected.")
                .build()
        }

        val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)

        if (productDetails.productType == BillingClient.ProductType.SUBS) {
            val resolvedOfferToken = offerToken
                ?: productDetails.subscriptionOfferDetails?.firstOrNull()?.offerToken
            if (resolvedOfferToken.isNullOrEmpty()) {
                return BillingResult.newBuilder()
                    .setResponseCode(BillingClient.BillingResponseCode.DEVELOPER_ERROR)
                    .setDebugMessage("Subscription product '${productDetails.productId}' has no available offerToken.")
                    .build()
            }
            productParamsBuilder.setOfferToken(resolvedOfferToken)
        }

        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParamsBuilder.build()))
            .build()

        return billingClient.launchBillingFlow(activity, billingFlowParams)
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: List<Purchase>?) {
        scope.launch {
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
                for (purchase in purchases) {
                    handlePurchase(purchase)
                }
            } else if (billingResult.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
                _purchaseEvents.emit(PurchaseResult.Cancelled)
            } else {
                _purchaseEvents.emit(PurchaseResult.Error(billingResult.responseCode, billingResult.debugMessage))
            }
        }
    }

    private suspend fun handlePurchase(purchase: Purchase) {
        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
            // Must acknowledge the purchase within 3 days, otherwise Google will refund the transaction.
            if (!purchase.isAcknowledged) {
                val acknowledgePurchaseParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()

                val result = acknowledgePurchaseAsync(acknowledgePurchaseParams)
                
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    Log.d("AhidoBilling", "Purchase acknowledged successfully: ${purchase.orderId}")
                    checkAndDisableAdsForPurchase(purchase)
                    _purchaseEvents.emit(PurchaseResult.Success(purchase))
                } else {
                    Log.e("AhidoBilling", "Failed to acknowledge purchase: ${result.debugMessage}")
                    _purchaseEvents.emit(PurchaseResult.Error(result.responseCode, result.debugMessage))
                }
            } else {
                checkAndDisableAdsForPurchase(purchase)
                _purchaseEvents.emit(PurchaseResult.Success(purchase))
            }
        }
    }

    private fun checkAndDisableAdsForPurchase(purchase: Purchase) {
        val removeAdsIds = config.removeAdsProductIds
        if (removeAdsIds.isNotEmpty() && purchase.products.any { removeAdsIds.contains(it) }) {
            Log.d("AhidoBilling", "Purchased 'Remove Ads' product. Disabling ads automatically.")
            AhidoSdk.setAdsDisabled(true)
        }
    }

    private suspend fun acknowledgePurchaseAsync(params: AcknowledgePurchaseParams): BillingResult =
        suspendCancellableCoroutine { continuation ->
            billingClient.acknowledgePurchase(params) { billingResult ->
                if (continuation.isActive) {
                    continuation.resume(billingResult)
                }
            }
        }

    /**
     * Queries Google Play for all currently active purchases and subscriptions.
     * Returns a list of active Purchase objects, or null if both queries fail or client is disconnected.
     */
    suspend fun queryActivePurchases(): List<Purchase>? {
        if (!isConnected) return null

        val inAppResult = queryPurchasesByType(BillingClient.ProductType.INAPP)
        val subsResult = queryPurchasesByType(BillingClient.ProductType.SUBS)

        if (inAppResult == null && subsResult == null) return null

        val activePurchases = mutableListOf<Purchase>()
        if (inAppResult != null) {
            activePurchases.addAll(inAppResult.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED })
        }
        if (subsResult != null) {
            activePurchases.addAll(subsResult.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED })
        }

        return activePurchases
    }

    /**
     * Releases billing resources.
     */
    fun release() {
        if (billingClient.isReady) {
            billingClient.endConnection()
        }
        scope.cancel()
    }

    sealed interface PurchaseResult {
        data class Success(val purchase: Purchase) : PurchaseResult
        object Cancelled : PurchaseResult
        data class Error(val code: Int, val message: String) : PurchaseResult
    }

    data class Config(
        val enableBilling: Boolean = true,
        val removeAdsProductIds: List<String> = emptyList()
    )
}

package com.ahido.sdk.billing

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ahido.sdk.AhidoSdk
import com.android.billingclient.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.*
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal val Purchase.productIds: List<String>
    get() = productsList.map { it.productId }

class AhidoBilling(context: Context, val config: Config) : PurchasesUpdatedListener, DefaultLifecycleObserver {

    val tracker: AhidoIapTracker = AhidoIapTracker

    private var billingClient: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _purchaseEvents = MutableSharedFlow<PurchaseResult>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val purchaseEvents: SharedFlow<PurchaseResult> = _purchaseEvents.asSharedFlow()

    private val _isConnectedFlow = MutableStateFlow(false)
    val isConnectedFlow: StateFlow<Boolean> = _isConnectedFlow.asStateFlow()

    private val _activeProductIds = MutableStateFlow<Set<String>>(emptySet())
    val activeProductIds: StateFlow<Set<String>> = _activeProductIds.asStateFlow()

    private val isConnecting = AtomicBoolean(false)
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 5

    private val productDetailsCache = ConcurrentHashMap<String, ProductDetails>()
    private val trackedPurchaseTokens = Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile
    private var lastLaunchContext: LaunchContext? = null

    private data class LaunchContext(
        val productId: String,
        val offerToken: String?,
        val placement: String
    )

    init {
        if (config.enableBilling) {
            connectToBilling()
            runOnMainThread {
                ProcessLifecycleOwner.get().lifecycle.addObserver(this)
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (config.enableBilling) {
            restorePurchases()
        }
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    private fun connectToBilling() {
        if (!config.enableBilling) return
        if (_isConnectedFlow.value && billingClient.isReady) return
        if (!isConnecting.compareAndSet(false, true)) return

        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                isConnecting.set(false)
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _isConnectedFlow.value = true
                    reconnectAttempts = 0
                    Log.d(TAG, "Billing Service connected successfully.")
                    restorePurchases()
                } else {
                    _isConnectedFlow.value = false
                    Log.e(TAG, "Billing setup failed: ${billingResult.debugMessage}")
                }
            }

            override fun onBillingServiceDisconnected() {
                isConnecting.set(false)
                _isConnectedFlow.value = false
                Log.w(TAG, "Billing Service disconnected. Attempting to reconnect...")
                retryConnectionWithBackoff()
            }
        })
    }

    private fun retryConnectionWithBackoff() {
        if (!config.enableBilling) return
        if (reconnectAttempts < maxReconnectAttempts) {
            val delayMs = (1L shl reconnectAttempts) * 1000L
            reconnectAttempts++
            scope.launch {
                delay(delayMs)
                Log.d(TAG, "Retrying billing service connection (Attempt $reconnectAttempts)...")
                connectToBilling()
            }
        } else {
            Log.e(TAG, "Max billing service reconnection attempts reached.")
        }
    }

    suspend fun ensureConnected(timeoutMs: Long = 5_000L): Boolean {
        if (!config.enableBilling) return false
        if (_isConnectedFlow.value && billingClient.isReady) return true
        connectToBilling()
        return withTimeoutOrNull(timeoutMs) {
            _isConnectedFlow.first { it }
        } ?: false
    }

    /** Syncs active purchases, finalizes pending ack/consume, and updates Remove Ads state. */
    fun restorePurchases(onComplete: ((activeIds: Set<String>?) -> Unit)? = null) {
        if (!config.enableBilling) {
            onComplete?.invoke(null)
            return
        }

        scope.launch {
            if (!ensureConnected()) {
                onComplete?.invoke(null)
                return@launch
            }

            val inAppPurchases = queryPurchasesByType(BillingClient.ProductType.INAPP)
            val subsPurchases = queryPurchasesByType(BillingClient.ProductType.SUBS)

            if (inAppPurchases == null || subsPurchases == null) {
                Log.w(TAG, "Skipping ads state sync: failed to query active purchases.")
                onComplete?.invoke(null)
                return@launch
            }

            val allActive = (inAppPurchases + subsPurchases).filter {
                it.purchaseState == Purchase.PurchaseState.PURCHASED
            }

            for (purchase in allActive) {
                val isConsumable = purchase.productIds.any { config.consumableProductIds.contains(it) }
                if (isConsumable) {
                    consumePurchase(purchase.purchaseToken)
                } else if (!purchase.isAcknowledged) {
                    acknowledgePurchaseAsync(
                        AcknowledgePurchaseParams.newBuilder()
                            .setPurchaseToken(purchase.purchaseToken)
                            .build()
                    )
                }
            }

            val activeIds = allActive.flatMap { it.productIds }.toSet()
            _activeProductIds.value = activeIds

            val removeAdsIds = config.removeAdsProductIds
            if (removeAdsIds.isNotEmpty()) {
                val hasRemoveAds = activeIds.any { removeAdsIds.contains(it) }
                if (hasRemoveAds) {
                    Log.d(TAG, "Active 'Remove Ads' entitlement found. Disabling ads.")
                    AhidoSdk.setAdsDisabled(true)
                } else if (AhidoSdk.isAdsDisabled) {
                    Log.d(TAG, "No active 'Remove Ads' entitlement found (expired/refunded). Re-enabling ads.")
                    AhidoSdk.setAdsDisabled(false)
                }
            }

            onComplete?.invoke(activeIds)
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
                    Log.e(TAG, "Failed to query $productType purchases: ${billingResult.debugMessage}")
                    continuation.resume(null)
                }
            }
        }

    suspend fun queryProductDetails(
        productIds: List<String>,
        productType: String = BillingClient.ProductType.INAPP
    ): List<ProductDetails>? {
        if (productIds.isEmpty()) return emptyList()
        if (!ensureConnected()) return null

        return suspendCancellableCoroutine { continuation ->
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
                    val list = productDetailsResult.productDetailsList
                    list.forEach { productDetailsCache[it.productId] = it }
                    continuation.resume(list)
                } else {
                    Log.e(TAG, "Failed to query products: ${billingResult.debugMessage}")
                    continuation.resume(null)
                }
            }
        }
    }

    suspend fun queryProductInfos(
        productIds: List<String>,
        productType: String = BillingClient.ProductType.INAPP
    ): List<AhidoProductInfo>? {
        return queryProductDetails(productIds, productType)?.map { it.toAhidoProductInfo() }
    }

    /** Launches INAPP or SUBS purchase flow (supports upgrade/downgrade via [oldPurchaseToken]). */
    fun launchPurchaseFlow(
        activity: Activity,
        productDetails: ProductDetails,
        offerToken: String? = null,
        placement: String = "default",
        oldPurchaseToken: String? = null,
        replacementMode: Int = BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION
    ): BillingResult {
        if (!_isConnectedFlow.value || !billingClient.isReady) {
            return BillingResult.newBuilder()
                .setResponseCode(BillingClient.BillingResponseCode.SERVICE_DISCONNECTED)
                .setDebugMessage("Billing client is not connected.")
                .build()
        }

        productDetailsCache[productDetails.productId] = productDetails

        val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)

        var resolvedOfferToken: String? = null
        if (productDetails.productType == BillingClient.ProductType.SUBS) {
            resolvedOfferToken = offerToken
                ?: productDetails.subscriptionOfferDetails?.firstOrNull()?.offerToken
            if (resolvedOfferToken.isNullOrEmpty()) {
                return BillingResult.newBuilder()
                    .setResponseCode(BillingClient.BillingResponseCode.DEVELOPER_ERROR)
                    .setDebugMessage("Subscription product '${productDetails.productId}' has no available offerToken.")
                    .build()
            }
            productParamsBuilder.setOfferToken(resolvedOfferToken)
        }

        lastLaunchContext = LaunchContext(
            productId = productDetails.productId,
            offerToken = resolvedOfferToken,
            placement = placement
        )

        if (config.autoTrackEvents) {
            AhidoIapTracker.trackIapClick(productDetails, placement, resolvedOfferToken)
        }

        val flowParamsBuilder = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParamsBuilder.build()))

        if (!oldPurchaseToken.isNullOrEmpty()) {
            // The item-level replacement API requires an old product ID. Existing callers
            // supply only a token and the legacy replacement mode, whose numeric values differ.
            @Suppress("DEPRECATION")
            val updateParams = BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                .setOldPurchaseToken(oldPurchaseToken)
                .setSubscriptionReplacementMode(replacementMode)
                .build()
            flowParamsBuilder.setSubscriptionUpdateParams(updateParams)
        }

        return billingClient.launchBillingFlow(activity, flowParamsBuilder.build())
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: List<Purchase>?) {
        val ctx = lastLaunchContext
        scope.launch {
            when (billingResult.responseCode) {
                BillingClient.BillingResponseCode.OK -> {
                    if (purchases != null) {
                        for (purchase in purchases) {
                            handlePurchase(purchase, ctx)
                        }
                    }
                }
                BillingClient.BillingResponseCode.USER_CANCELED -> {
                    if (config.autoTrackEvents) {
                        AhidoIapTracker.trackIapCancel(ctx?.productId, ctx?.placement)
                    }
                    _purchaseEvents.emit(PurchaseResult.Cancelled)
                }
                else -> {
                    if (config.autoTrackEvents) {
                        AhidoIapTracker.trackIapFailed(
                            productId = ctx?.productId,
                            responseCode = billingResult.responseCode,
                            debugMessage = billingResult.debugMessage,
                            placement = ctx?.placement
                        )
                    }
                    _purchaseEvents.emit(
                        PurchaseResult.Error(billingResult.responseCode, billingResult.debugMessage)
                    )
                }
            }
        }
    }

    private suspend fun handlePurchase(purchase: Purchase, launchContext: LaunchContext?) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> {
                Log.d(TAG, "Purchase is pending: ${purchase.productIds}")
                _purchaseEvents.emit(PurchaseResult.Pending(purchase))
            }
            Purchase.PurchaseState.PURCHASED -> {
                val productIds = purchase.productIds
                val isConsumable = productIds.any { config.consumableProductIds.contains(it) }
                val finalizeResult: BillingResult? = when {
                    isConsumable -> consumePurchase(purchase.purchaseToken)
                    !purchase.isAcknowledged -> acknowledgePurchaseAsync(
                        AcknowledgePurchaseParams.newBuilder()
                            .setPurchaseToken(purchase.purchaseToken)
                            .build()
                    )
                    else -> null
                }

                if (finalizeResult != null && finalizeResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    Log.e(TAG, "Failed to finalize purchase: ${finalizeResult.debugMessage}")
                    if (config.autoTrackEvents) {
                        AhidoIapTracker.trackIapFailed(
                            productId = productIds.firstOrNull(),
                            responseCode = finalizeResult.responseCode,
                            debugMessage = finalizeResult.debugMessage,
                            placement = launchContext?.placement
                        )
                    }
                    _purchaseEvents.emit(
                        PurchaseResult.Error(finalizeResult.responseCode, finalizeResult.debugMessage)
                    )
                    return
                }

                if (!isConsumable) {
                    _activeProductIds.update { it + productIds }
                    checkAndDisableAdsForPurchase(productIds)
                }

                val productId = productIds.firstOrNull()
                val offerToken = if (launchContext?.productId == productId) launchContext?.offerToken else null
                val productInfo = productId?.let { productDetailsCache[it]?.toAhidoProductInfo(offerToken) }
                val isTrial = productInfo?.hasFreeTrial == true

                if (config.autoTrackEvents && trackedPurchaseTokens.add(purchase.purchaseToken)) {
                    val placement = if (launchContext?.productId == productId) launchContext?.placement else null
                    AhidoIapTracker.trackPurchaseSuccess(purchase, productInfo, placement)
                }

                _purchaseEvents.emit(PurchaseResult.Success(purchase, isTrial = isTrial))
            }
            else -> {
                Log.d(TAG, "Ignoring purchase with unspecified state: ${purchase.purchaseState}")
            }
        }
    }

    private fun checkAndDisableAdsForPurchase(productIds: List<String>) {
        val removeAdsIds = config.removeAdsProductIds
        if (removeAdsIds.isNotEmpty() && productIds.any { removeAdsIds.contains(it) }) {
            Log.d(TAG, "Purchased 'Remove Ads' product. Disabling ads automatically.")
            AhidoSdk.setAdsDisabled(true)
        }
    }

    suspend fun consumePurchase(purchaseToken: String): BillingResult {
        if (!ensureConnected()) {
            return BillingResult.newBuilder()
                .setResponseCode(BillingClient.BillingResponseCode.SERVICE_DISCONNECTED)
                .setDebugMessage("Billing client is not connected.")
                .build()
        }
        val params = ConsumeParams.newBuilder()
            .setPurchaseToken(purchaseToken)
            .build()
        return suspendCancellableCoroutine { continuation ->
            billingClient.consumeAsync(params) { billingResult, _ ->
                if (continuation.isActive) {
                    continuation.resume(billingResult)
                }
            }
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

    suspend fun queryActivePurchases(): List<Purchase>? {
        if (!ensureConnected()) return null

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

    fun isProductActive(productId: String): Boolean = _activeProductIds.value.contains(productId)

    fun release() {
        runOnMainThread {
            ProcessLifecycleOwner.get().lifecycle.removeObserver(this)
        }
        if (billingClient.isReady) {
            billingClient.endConnection()
        }
        _isConnectedFlow.value = false
        scope.cancel()
    }

    sealed interface PurchaseResult {
        data class Success(val purchase: Purchase, val isTrial: Boolean = false) : PurchaseResult
        data class Pending(val purchase: Purchase) : PurchaseResult
        object Cancelled : PurchaseResult
        data class Error(val code: Int, val message: String) : PurchaseResult
    }

    data class Config(
        val enableBilling: Boolean = true,
        val removeAdsProductIds: List<String> = emptyList(),
        val consumableProductIds: List<String> = emptyList(),
        val autoTrackEvents: Boolean = true
    )

    companion object {
        private const val TAG = "AhidoBilling"
    }
}

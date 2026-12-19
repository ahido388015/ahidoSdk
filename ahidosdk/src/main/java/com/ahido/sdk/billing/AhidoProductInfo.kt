package com.ahido.sdk.billing

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.ProductDetails

data class AhidoProductInfo(
    val productId: String,
    val productType: String,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val currencyCode: String,
    val offerToken: String? = null,
    val basePlanId: String? = null,
    val offerId: String? = null,
    val billingPeriod: String? = null,
    val hasFreeTrial: Boolean = false,
    val trialPeriod: String? = null,
    val hasIntroOffer: Boolean = false,
    val introFormattedPrice: String? = null,
    val introPriceAmountMicros: Long? = null,
    val introBillingPeriod: String? = null,
    val productDetails: ProductDetails
) {
    val priceAmount: Double
        get() = priceAmountMicros / 1_000_000.0

    val introPriceAmount: Double?
        get() = introPriceAmountMicros?.let { it / 1_000_000.0 }
}

fun ProductDetails.toAhidoProductInfo(offerToken: String? = null): AhidoProductInfo {
    if (productType == BillingClient.ProductType.SUBS) {
        val offers = subscriptionOfferDetails.orEmpty()
        val offer = if (offerToken != null) {
            offers.firstOrNull { it.offerToken == offerToken } ?: offers.firstOrNull()
        } else {
            offers.firstOrNull()
        }
        return buildSubProductInfo(this, offer)
    }

    val oneTime = oneTimePurchaseOfferDetails
    return AhidoProductInfo(
        productId = productId,
        productType = productType,
        title = title,
        description = description,
        formattedPrice = oneTime?.formattedPrice ?: "",
        priceAmountMicros = oneTime?.priceAmountMicros ?: 0L,
        currencyCode = oneTime?.priceCurrencyCode ?: "USD",
        productDetails = this
    )
}

fun ProductDetails.toAllOfferInfos(): List<AhidoProductInfo> {
    if (productType != BillingClient.ProductType.SUBS) {
        return listOf(toAhidoProductInfo())
    }
    val offers = subscriptionOfferDetails.orEmpty()
    if (offers.isEmpty()) return listOf(buildSubProductInfo(this, null))
    return offers.map { buildSubProductInfo(this, it) }
}

private fun buildSubProductInfo(
    details: ProductDetails,
    offer: ProductDetails.SubscriptionOfferDetails?
): AhidoProductInfo {
    val phases = offer?.pricingPhases?.pricingPhaseList.orEmpty()
    val freeTrialPhase = phases.firstOrNull { it.priceAmountMicros == 0L }
    val mainPhase = phases.lastOrNull()
    val introPhase = phases.firstOrNull { phase ->
        phase.priceAmountMicros > 0L && phase != mainPhase
    }

    return AhidoProductInfo(
        productId = details.productId,
        productType = details.productType,
        title = details.title,
        description = details.description,
        formattedPrice = mainPhase?.formattedPrice ?: "",
        priceAmountMicros = mainPhase?.priceAmountMicros ?: 0L,
        currencyCode = mainPhase?.priceCurrencyCode ?: "USD",
        offerToken = offer?.offerToken,
        basePlanId = offer?.basePlanId,
        offerId = offer?.offerId,
        billingPeriod = mainPhase?.billingPeriod,
        hasFreeTrial = freeTrialPhase != null,
        trialPeriod = freeTrialPhase?.billingPeriod,
        hasIntroOffer = introPhase != null,
        introFormattedPrice = introPhase?.formattedPrice,
        introPriceAmountMicros = introPhase?.priceAmountMicros,
        introBillingPeriod = introPhase?.billingPeriod,
        productDetails = details
    )
}

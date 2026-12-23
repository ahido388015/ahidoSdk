package com.ahido.sdk.event

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import com.google.firebase.analytics.FirebaseAnalytics
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.util.AhidoPreferenceUtils

object AhidoLogEventManager {
    private const val TAG = "AhidoLogEventManager"

    fun logPaidAdImpression(
        @Suppress("UNUSED_PARAMETER") context: Context,
        adValue: AdValue,
        adUnitId: String,
        adFormat: String,
        responseInfo: ResponseInfo? = null
    ) {
        val revenueUsd = adValue.valueMicros / 1_000_000.0
        val adSourceName = responseInfo?.loadedAdSourceResponseInfo?.name
            ?.takeIf { it.isNotBlank() } ?: "AdMob"
        Log.d(TAG, "Ad Impression Revenue: $revenueUsd USD, Format: $adFormat, Source: $adSourceName, Unit: $adUnitId")

        val firebaseParams = Bundle().apply {
            putString(FirebaseAnalytics.Param.AD_PLATFORM, "admob")
            putString(FirebaseAnalytics.Param.AD_SOURCE, adSourceName)
            putString(FirebaseAnalytics.Param.AD_UNIT_NAME, adUnitId)
            putString(FirebaseAnalytics.Param.AD_FORMAT, adFormat)
            putDouble(FirebaseAnalytics.Param.VALUE, revenueUsd)
            putString(FirebaseAnalytics.Param.CURRENCY, adValue.currencyCode)
        }
        AhidoSdk.tracker.logFirebaseEvent(FirebaseAnalytics.Event.AD_IMPRESSION, firebaseParams)

        val params = Bundle().apply {
            putDouble("valuemicros", adValue.valueMicros.toDouble())
            putString("currency", adValue.currencyCode)
            putInt("precision", adValue.precisionType.ordinal)
            putString("adunitid", adUnitId)
            putString("adformat", adFormat)
            putString("ad_source", adSourceName)
        }
        AhidoSdk.tracker.logEvent("paid_ad_impression", params)

        val valueParams = Bundle().apply {
            putDouble("value", revenueUsd)
            putString("currency", adValue.currencyCode)
            putInt("precision", adValue.precisionType.ordinal)
            putString("adunitid", adUnitId)
            putString("adformat", adFormat)
            putString("ad_source", adSourceName)
        }
        AhidoSdk.tracker.logEvent("paid_ad_impression_value", valueParams)

        AhidoPreferenceUtils.addTotalRevenue(revenueUsd.toFloat())
        AhidoPreferenceUtils.addThresholdRevenue(revenueUsd.toFloat())

        AhidoSdk.tracker.logAdRevenue(
            revenueUsd = revenueUsd,
            currency = adValue.currencyCode,
            adUnitId = adUnitId,
            adFormat = adFormat,
            adNetworkName = adSourceName
        )

        val thresholdRevenue = AhidoPreferenceUtils.getThresholdRevenue()
        if (thresholdRevenue >= 0.01f) {
            AhidoPreferenceUtils.resetThresholdRevenue()
            val thresholdParams = Bundle().apply {
                putFloat("value", thresholdRevenue)
            }
            AhidoSdk.tracker.logEvent("paid_ad_impression_value_001", thresholdParams)
        }

        checkAndLogCohortEvents()
    }

    fun logClickAdsEvent(adUnitId: String) {
        Log.d(TAG, "User clicked ad: $adUnitId")
        val bundle = Bundle().apply {
            putString("ad_unit_id", adUnitId)
        }
        AhidoSdk.tracker.logEvent("event_user_click_ads", bundle)
    }

    private fun checkAndLogCohortEvents() {
        val installTime = AhidoPreferenceUtils.getInstallTime()
        val daysElapsed = (System.currentTimeMillis() - installTime) / (24L * 60 * 60 * 1000)

        if (!AhidoPreferenceUtils.isPushed3Day() && daysElapsed >= 3) {
            AhidoPreferenceUtils.setPushed3Day(true)
            val bundle = Bundle().apply {
                putFloat("value", AhidoPreferenceUtils.getTotalRevenue())
            }
            AhidoSdk.tracker.logEvent("event_total_revenue_ad_in_3_days", bundle)
        }

        if (!AhidoPreferenceUtils.isPushed7Day() && daysElapsed >= 7) {
            AhidoPreferenceUtils.setPushed7Day(true)
            val bundle = Bundle().apply {
                putFloat("value", AhidoPreferenceUtils.getTotalRevenue())
            }
            AhidoSdk.tracker.logEvent("event_total_revenue_ad_in_7_days", bundle)
        }
    }
}

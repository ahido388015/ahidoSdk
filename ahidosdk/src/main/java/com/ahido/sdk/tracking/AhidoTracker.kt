package com.ahido.sdk.tracking

import android.content.Context
import android.os.Bundle
import android.util.Log
import com.adjust.sdk.Adjust
import com.adjust.sdk.AdjustAdRevenue
import com.adjust.sdk.AdjustConfig
import com.adjust.sdk.AdjustEvent
import com.adjust.sdk.LogLevel
import com.appsflyer.AppsFlyerLib
import com.facebook.appevents.AppEventsConstants
import com.facebook.appevents.AppEventsLogger
import com.google.firebase.analytics.FirebaseAnalytics
import java.lang.ref.WeakReference

enum class TrackerPlatform {
    FIREBASE,
    APPSFLYER,
    FACEBOOK,
    ADJUST
}

class AhidoTracker(context: Context, private val config: Config) {
    private val contextRef = WeakReference(context.applicationContext)

    private var firebaseAnalytics: FirebaseAnalytics? = null
    private var facebookLogger: AppEventsLogger? = null

    init {
        if (config.enableFirebase) {
            try {
                firebaseAnalytics = FirebaseAnalytics.getInstance(context)
            } catch (e: Exception) {
                Log.w("AhidoTracker", "Firebase Analytics is not initialized. Ensure google-services.json is present. Error: ${e.message}")
            }
        }

        if (config.appsFlyerDevKey != null) {
            try {
                val appsFlyer = AppsFlyerLib.getInstance()
                appsFlyer.init(config.appsFlyerDevKey, null, context)
                appsFlyer.start(context)
                Log.d("AhidoTracker", "AppsFlyer initialized successfully.")
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Failed to initialize AppsFlyer: ${e.message}")
            }
        }

        if (config.enableFacebook) {
            try {
                facebookLogger = AppEventsLogger.newLogger(context)
                val application = context.applicationContext as? android.app.Application
                if (application != null) {
                    AppEventsLogger.activateApp(application)
                }
                Log.d("AhidoTracker", "Facebook AppEvents Logger initialized successfully and App Activation logged.")
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Failed to initialize Facebook AppEvents Logger: ${e.message}")
            }
        }

        if (config.adjustAppToken != null) {
            try {
                val environment = if (config.adjustSandbox) {
                    AdjustConfig.ENVIRONMENT_SANDBOX
                } else {
                    AdjustConfig.ENVIRONMENT_PRODUCTION
                }
                val adjustConfig = AdjustConfig(context.applicationContext, config.adjustAppToken, environment)
                if (config.adjustSandbox) adjustConfig.setLogLevel(LogLevel.VERBOSE)
                Adjust.initSdk(adjustConfig)
                Log.d("AhidoTracker", "Adjust initialized successfully (env=$environment).")
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Failed to initialize Adjust: ${e.message}")
            }
        }
    }

    fun logEvent(
        eventName: String,
        params: Bundle? = null,
        platforms: Set<TrackerPlatform> = setOf(TrackerPlatform.FIREBASE, TrackerPlatform.APPSFLYER, TrackerPlatform.FACEBOOK, TrackerPlatform.ADJUST)
    ) {
        Log.d("AhidoTracker", "Logging event: $eventName to $platforms, Params: ${params?.toString() ?: "empty"}")

        if (platforms.contains(TrackerPlatform.FIREBASE)) {
            try {
                firebaseAnalytics?.logEvent(eventName, params)
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Firebase logEvent failed: ${e.message}")
            }
        }

        if (platforms.contains(TrackerPlatform.APPSFLYER) && config.appsFlyerDevKey != null) {
            try {
                var finalEventName = eventName
                val paramsMap = bundleToMap(params)?.toMutableMap() ?: mutableMapOf()

                when (eventName) {
                    "ad_impression" -> {
                        finalEventName = "af_ad_impression"
                        val adUnit = paramsMap["ad_unit_name"] ?: paramsMap["adunitid"]
                        if (adUnit != null) paramsMap["af_ad_revenue_ad_unit"] = adUnit
                        val adFormat = paramsMap["ad_format"] ?: paramsMap["adformat"]
                        if (adFormat != null) paramsMap["af_ad_revenue_ad_type"] = adFormat
                        val adSource = paramsMap["ad_source"] ?: paramsMap["ad_platform"] ?: "AdMob"
                        paramsMap["af_ad_revenue_network_name"] = adSource
                    }
                    "purchase" -> {
                        finalEventName = "af_purchase"
                        paramsMap["product_id"]?.let { paramsMap["af_content_id"] = it }
                        paramsMap["order_id"]?.let { paramsMap["af_order_id"] = it }
                    }
                    "subscribe" -> {
                        finalEventName = "af_subscribe"
                        paramsMap["product_id"]?.let { paramsMap["af_content_id"] = it }
                        paramsMap["order_id"]?.let { paramsMap["af_order_id"] = it }
                    }
                    "start_trial" -> {
                        finalEventName = "af_start_trial"
                        paramsMap["product_id"]?.let { paramsMap["af_content_id"] = it }
                        paramsMap["order_id"]?.let { paramsMap["af_order_id"] = it }
                        paramsMap["trial_price"]?.let { paramsMap["af_price"] = it }
                    }
                }

                if (paramsMap.containsKey("value")) {
                    val valObj = paramsMap["value"]
                    paramsMap["af_revenue"] = if (valObj is Number) valObj.toDouble() else valObj.toString().toDoubleOrNull() ?: 0.0
                } else if (paramsMap.containsKey("revenue")) {
                    val revObj = paramsMap["revenue"]
                    paramsMap["af_revenue"] = if (revObj is Number) revObj.toDouble() else revObj.toString().toDoubleOrNull() ?: 0.0
                }
                if (paramsMap.containsKey("currency")) {
                    paramsMap["af_currency"] = paramsMap["currency"] ?: "USD"
                }

                val ctx = contextRef.get()
                if (ctx != null) {
                    AppsFlyerLib.getInstance().logEvent(ctx, finalEventName, paramsMap)
                } else {
                    Log.e("AhidoTracker", "AppsFlyer logEvent failed: Context is null.")
                }
            } catch (e: Exception) {
                Log.e("AhidoTracker", "AppsFlyer logEvent failed: ${e.message}")
            }
        }

        if (platforms.contains(TrackerPlatform.FACEBOOK) && config.enableFacebook) {
            try {
                var valueToSum: Double? = null
                var fbParams: Bundle? = params

                if (params != null) {
                    @Suppress("DEPRECATION")
                    val rawVal = params.get("value") ?: params.get("revenue")
                    if (rawVal is Number) {
                        valueToSum = rawVal.toDouble()
                    } else if (rawVal is String) {
                        valueToSum = rawVal.toDoubleOrNull()
                    }

                    if (params.containsKey("currency")) {
                        fbParams = Bundle(params).apply {
                            putString("fb_currency", params.getString("currency"))
                        }
                    }
                }

                when {
                    eventName == "start_trial" -> {
                        facebookLogger?.logEvent(AppEventsConstants.EVENT_NAME_START_TRIAL, fbParams)
                    }
                    (eventName == "purchase" || eventName == "subscribe") && valueToSum != null -> {
                        val currencyCode = params?.getString("currency") ?: "USD"
                        if (eventName == "subscribe") {
                            facebookLogger?.logEvent(AppEventsConstants.EVENT_NAME_SUBSCRIBE, valueToSum, fbParams)
                        }
                        try {
                            val bigDecimalVal = java.math.BigDecimal.valueOf(valueToSum)
                            val currency = java.util.Currency.getInstance(currencyCode)
                            facebookLogger?.logPurchase(bigDecimalVal, currency, fbParams)
                        } catch (e: Exception) {
                            Log.e("AhidoTracker", "Facebook logPurchase failed: ${e.message}")
                            facebookLogger?.logEvent(eventName, valueToSum, fbParams)
                        }
                    }
                    valueToSum != null -> {
                        facebookLogger?.logEvent(eventName, valueToSum, fbParams)
                    }
                    else -> {
                        facebookLogger?.logEvent(eventName, fbParams)
                    }
                }
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Facebook logEvent failed: ${e.message}")
            }
        }

        if (platforms.contains(TrackerPlatform.ADJUST) && config.adjustAppToken != null) {
            try {
                val token = config.adjustEventTokens[eventName]
                if (token == null) {
                    Log.d("AhidoTracker", "Skipping Adjust event '$eventName': no token mapped in adjustEventTokens.")
                } else {
                    val adjustEvent = AdjustEvent(token)
                    val paramsMap = bundleToMap(params) ?: emptyMap()

                    val rawRevenue = paramsMap["value"] ?: paramsMap["revenue"]
                    val revenue = when (rawRevenue) {
                        is Number -> rawRevenue.toDouble()
                        is String -> rawRevenue.toDoubleOrNull()
                        else -> null
                    }
                    val currency = (paramsMap["currency"] as? String) ?: "USD"
                    if (revenue != null) {
                        adjustEvent.setRevenue(revenue, currency)
                    }

                    for ((k, v) in paramsMap) {
                        if (k == "value" || k == "revenue" || k == "currency") continue
                        adjustEvent.addCallbackParameter(k, v.toString())
                    }

                    Adjust.trackEvent(adjustEvent)
                }
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Adjust logEvent failed: ${e.message}")
            }
        }
    }

    fun logFirebaseEvent(eventName: String, params: Bundle? = null) {
        logEvent(eventName, params, setOf(TrackerPlatform.FIREBASE))
    }

    fun logAppsFlyerEvent(eventName: String, params: Bundle? = null) {
        logEvent(eventName, params, setOf(TrackerPlatform.APPSFLYER))
    }

    fun logFacebookEvent(eventName: String, params: Bundle? = null) {
        logEvent(eventName, params, setOf(TrackerPlatform.FACEBOOK))
    }

    fun logAdjustEvent(eventName: String, params: Bundle? = null) {
        logEvent(eventName, params, setOf(TrackerPlatform.ADJUST))
    }

    /** Sends ad revenue to Adjust via `Adjust.trackAdRevenue` (no event token required). */
    fun logAdRevenue(
        revenueUsd: Double,
        currency: String,
        adUnitId: String,
        adFormat: String,
        adNetworkSource: String = "admob_sdk",
        adNetworkName: String? = null
    ) {
        if (config.adjustAppToken == null) return
        try {
            val adRevenue = AdjustAdRevenue(adNetworkSource)
            adRevenue.setRevenue(revenueUsd, currency)
            adRevenue.setAdRevenueUnit(adUnitId)
            adRevenue.setAdRevenuePlacement(adFormat)
            if (!adNetworkName.isNullOrBlank()) {
                adRevenue.setAdRevenueNetwork(adNetworkName)
            }
            Adjust.trackAdRevenue(adRevenue)
        } catch (e: Exception) {
            Log.e("AhidoTracker", "Adjust trackAdRevenue failed: ${e.message}")
        }
    }

    fun setUserId(userId: String) {
        Log.d("AhidoTracker", "Setting User ID: $userId")

        try {
            firebaseAnalytics?.setUserId(userId)
        } catch (e: Exception) {
            Log.e("AhidoTracker", "Firebase setUserId failed: ${e.message}")
        }

        if (config.appsFlyerDevKey != null) {
            try {
                AppsFlyerLib.getInstance().setCustomerUserId(userId)
            } catch (e: Exception) {
                Log.e("AhidoTracker", "AppsFlyer setCustomerUserId failed: ${e.message}")
            }
        }

        if (config.enableFacebook) {
            try {
                AppEventsLogger.setUserID(userId)
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Facebook setUserID failed: ${e.message}")
            }
        }

        if (config.adjustAppToken != null) {
            try {
                Adjust.addGlobalCallbackParameter("user_id", userId)
            } catch (e: Exception) {
                Log.e("AhidoTracker", "Adjust setUserId failed: ${e.message}")
            }
        }
    }

    fun setUserProperty(name: String, value: String?) {
        Log.d("AhidoTracker", "Setting User Property: $name -> $value")
        try {
            firebaseAnalytics?.setUserProperty(name, value)
        } catch (e: Exception) {
            Log.e("AhidoTracker", "Failed to set user property: ${e.message}")
        }
    }

    fun logScreenView(screenName: String, screenClass: String? = null) {
        val bundle = Bundle().apply {
            putString(FirebaseAnalytics.Param.SCREEN_NAME, screenName)
            if (screenClass != null) {
                putString(FirebaseAnalytics.Param.SCREEN_CLASS, screenClass)
            }
        }
        logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, bundle)
    }

    @Suppress("DEPRECATION")
    private fun bundleToMap(bundle: Bundle?): Map<String, Any>? {
        if (bundle == null) return null
        val map = HashMap<String, Any>()
        for (key in bundle.keySet()) {
            val value = bundle.get(key)
            if (value != null) {
                map[key] = value
            }
        }
        return map
    }

    data class Config(
        val enableFirebase: Boolean = true,
        val appsFlyerDevKey: String? = null,
        val enableFacebook: Boolean = false,
        val adjustAppToken: String? = null,
        val adjustSandbox: Boolean = false,
        /** Maps event names (e.g. "purchase", "start_trial") to Adjust event tokens. */
        val adjustEventTokens: Map<String, String> = emptyMap()
    )
}

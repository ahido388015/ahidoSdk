package com.ahido.sdk

import android.content.Context
import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.core.app.OnPictureInPictureModeChangedProvider
import androidx.core.util.Consumer
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.RequestConfiguration
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.ahido.sdk.ads.AhidoAds
import com.ahido.sdk.ads.AhidoConsentManager
import com.ahido.sdk.billing.AhidoBilling
import com.ahido.sdk.tracking.AhidoTracker

import com.ahido.sdk.util.AhidoPreferenceUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object AhidoSdk {
    private var isInitialized = false
    
    var isDebug: Boolean = false
        private set

    private val _isAdsDisabledFlow = MutableStateFlow(false)
    val isAdsDisabledFlow: StateFlow<Boolean> = _isAdsDisabledFlow.asStateFlow()

    var isAdsDisabled: Boolean = false
        private set

    private var enableAds: Boolean = true

    lateinit var ads: AhidoAds
        private set

    lateinit var tracker: AhidoTracker
        private set

    lateinit var billing: AhidoBilling
        private set

    val consent: AhidoConsentManager = AhidoConsentManager

    private var isMobileAdsInitialized = false

    @Synchronized
    fun initializeMobileAds(context: Context) {
        if (isMobileAdsInitialized) return
        if (!enableAds || isAdsDisabled) {
            android.util.Log.d("AhidoSdk", "Skipping Google Mobile Ads init: ads are disabled.")
            return
        }
        val appContext = context.applicationContext
        val appId = ads.config.adMobAppId?.takeIf { it.isNotBlank() }
            ?: resolveManifestAdMobAppId(appContext)
        if (appId.isNullOrBlank()) {
            android.util.Log.e(
                "AhidoSdk",
                "Missing AdMob App ID. Provide AhidoAds.Config(adMobAppId = ...) or com.google.android.gms.ads.APPLICATION_ID in AndroidManifest.xml."
            )
            return
        }

        isMobileAdsInitialized = true
        val requestConfiguration = RequestConfiguration.Builder()
            .setTestDeviceIds(ads.config.testDeviceIds)
            .build()

        CoroutineScope(Dispatchers.IO).launch {
            MobileAds.initialize(
                appContext,
                InitializationConfig.Builder(appId).build()
            ) {
                MobileAds.setRequestConfiguration(requestConfiguration)
                android.util.Log.d("AhidoSdk", "Google Mobile Ads Next-Gen SDK initialized successfully.")
            }
        }
    }

    private fun resolveManifestAdMobAppId(context: Context): String? {
        return try {
            val appInfo = context.packageManager.getApplicationInfo(
                context.packageName,
                android.content.pm.PackageManager.GET_META_DATA
            )
            appInfo.metaData?.getString("com.google.android.gms.ads.APPLICATION_ID")
        } catch (_: Exception) {
            null
        }
    }

    fun init(context: Context, config: SdkConfig) {
        if (isInitialized) return
        
        val appContext = context.applicationContext
        AhidoPreferenceUtils.init(appContext)
        isDebug = config.isDebug
        enableAds = config.enableAds
        isAdsDisabled = AhidoPreferenceUtils.isAdsDisabled()
        _isAdsDisabledFlow.value = isAdsDisabled

        ads = AhidoAds(config.adConfig)

        if (consent.canRequestAds(appContext)) {
            initializeMobileAds(appContext)
        } else {
            android.util.Log.d("AhidoSdk", "Delaying Google Mobile Ads initialization: UMP consent not yet granted.")
        }

        // Auto-hide active ads during Picture-in-Picture
        if (appContext is Application) {
            appContext.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                private val pipListeners = java.util.HashMap<Activity, Consumer<androidx.core.app.PictureInPictureModeChangedInfo>>()

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                    if (activity is OnPictureInPictureModeChangedProvider) {
                        val listener = Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { info ->
                            ads.onPictureInPictureModeChanged(activity, info.isInPictureInPictureMode)
                        }
                        activity.addOnPictureInPictureModeChangedListener(listener)
                        pipListeners[activity] = listener
                    }
                }

                override fun onActivityDestroyed(activity: Activity) {
                    if (activity is OnPictureInPictureModeChangedProvider) {
                        pipListeners.remove(activity)?.let { listener ->
                            activity.removeOnPictureInPictureModeChangedListener(listener)
                        }
                    }
                }

                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            })
        }

        tracker = AhidoTracker(appContext, config.trackingConfig)
        billing = AhidoBilling(appContext, config.billingConfig)

        isInitialized = true
    }

    fun setAdsDisabled(disabled: Boolean) {
        isAdsDisabled = disabled
        _isAdsDisabledFlow.value = disabled
        AhidoPreferenceUtils.setAdsDisabled(disabled)
        if (disabled && ::ads.isInitialized) {
            ads.hideAllActiveAds()
        }
    }

    fun disableAds() {
        setAdsDisabled(true)
    }

    fun release() {
        if (isInitialized) {
            if (::ads.isInitialized) {
                ads.appOpen.stop()
                ads.squeezeback.destroy()
            }
            if (::billing.isInitialized) {
                billing.release()
            }
            isInitialized = false
        }
    }

    data class SdkConfig(
        val isDebug: Boolean = false,
        val enableAds: Boolean = true,
        val adConfig: AhidoAds.Config = AhidoAds.Config(),
        val trackingConfig: AhidoTracker.Config = AhidoTracker.Config(),
        val billingConfig: AhidoBilling.Config = AhidoBilling.Config()
    )
}

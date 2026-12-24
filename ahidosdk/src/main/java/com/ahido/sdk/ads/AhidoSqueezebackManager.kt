package com.ahido.sdk.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.event.AhidoLogEventManager
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.ExperimentalApi
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.squeezeback.SqueezebackAd
import com.google.android.libraries.ads.mobile.sdk.squeezeback.SqueezebackAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.squeezeback.SqueezebackAdOptions
import com.google.android.libraries.ads.mobile.sdk.squeezeback.SqueezebackAdRequest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** App-level manager for AdMob Next-Gen Squeezeback ads (Beta). */
@OptIn(ExperimentalApi::class)
class AhidoSqueezebackManager {

    interface SqueezebackListener {
        fun onAdShown() {}
        fun onAdHidden() {}
        fun onAdFailedToShow(message: String) {}
        fun onAdClicked() {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeAd: SqueezebackAd? = null

    @Volatile
    var isShowing: Boolean = false
        private set

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    suspend fun load(context: Context, adUnitId: String): Boolean {
        if (AhidoSdk.isAdsDisabled || !AhidoConsentManager.canRequestAds(context) || !MobileAds.isInitialized) {
            Log.d(TAG, "Ads disabled, consent not gathered, or MobileAds not initialized yet. Skipping Squeezeback load.")
            return false
        }
        if (AhidoAdPool.hasAd(AdType.SQUEEZEBACK, adUnitId)) {
            return true
        }
        return suspendCancellableCoroutine { continuation ->
            val request = SqueezebackAdRequest.Builder(adUnitId).build()
            SqueezebackAd.load(
                request,
                object : AdLoadCallback<SqueezebackAd> {
                    override fun onAdLoaded(ad: SqueezebackAd) {
                        AhidoAdPool.putAd(AdType.SQUEEZEBACK, adUnitId, ad)
                        Log.d(TAG, "Squeezeback ad loaded successfully.")
                        if (continuation.isActive) {
                            continuation.resume(true)
                        }
                    }

                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        Log.e(TAG, "Error loading Squeezeback ad: ${adError.message}")
                        if (continuation.isActive) {
                            continuation.resume(false)
                        }
                    }
                }
            )
        }
    }

    suspend fun load2F(context: Context, highAdUnitId: String, lowAdUnitId: String): Boolean {
        var loaded = load(context, highAdUnitId)
        if (!loaded) {
            Log.d(TAG, "High floor Squeezeback failed to load. Fetching low floor...")
            loaded = load(context, lowAdUnitId)
        }
        return loaded
    }

    fun show(
        activity: Activity,
        adUnitId: String,
        fallbackBackgroundColor: Int? = null,
        listener: SqueezebackListener? = null
    ): Boolean {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            Log.d(TAG, "Ads disabled, activity dead, or PiP mode. Skipping Squeezeback show.")
            return false
        }
        val ad = (AhidoAdPool.getAd(AdType.SQUEEZEBACK, adUnitId)
            ?: AhidoAdPool.getAnyAd(AdType.SQUEEZEBACK)) as? SqueezebackAd
        if (ad == null) {
            Log.w(TAG, "Squeezeback ad is not ready yet.")
            return false
        }
        showInternal(activity, ad, adUnitId, fallbackBackgroundColor, listener)
        return true
    }

    fun loadAndShow(
        activity: Activity,
        adUnitId: String,
        fallbackBackgroundColor: Int? = null,
        timeoutMs: Long = 10_000L,
        listener: SqueezebackListener? = null
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity)
        ) {
            listener?.onAdFailedToShow("Squeezeback unavailable (disabled, PiP, or no consent).")
            return
        }

        if (AhidoAdPool.hasAd(AdType.SQUEEZEBACK, adUnitId) || AhidoAdPool.hasAdOfAnyId(AdType.SQUEEZEBACK)) {
            show(activity, adUnitId, fallbackBackgroundColor, listener)
            return
        }

        activity.getLifecycleScope().launch {
            val loaded = withTimeoutOrNull(timeoutMs) {
                load(activity, adUnitId)
            } ?: false

            if (activity.isActivityAlive() && loaded) {
                show(activity, adUnitId, fallbackBackgroundColor, listener)
            } else if (!loaded) {
                listener?.onAdFailedToShow("Squeezeback failed to load or timed out (${timeoutMs}ms).")
            }
        }
    }

    fun loadAndShow2F(
        activity: Activity,
        highAdUnitId: String,
        lowAdUnitId: String,
        fallbackBackgroundColor: Int? = null,
        timeoutMs: Long = 10_000L,
        listener: SqueezebackListener? = null
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity)
        ) {
            listener?.onAdFailedToShow("Squeezeback unavailable (disabled, PiP, or no consent).")
            return
        }

        if (AhidoAdPool.hasAd(AdType.SQUEEZEBACK, highAdUnitId) ||
            AhidoAdPool.hasAd(AdType.SQUEEZEBACK, lowAdUnitId) ||
            AhidoAdPool.hasAdOfAnyId(AdType.SQUEEZEBACK)
        ) {
            show(activity, highAdUnitId, fallbackBackgroundColor, listener)
            return
        }

        activity.getLifecycleScope().launch {
            val loaded = withTimeoutOrNull(timeoutMs) {
                load2F(activity, highAdUnitId, lowAdUnitId)
            } ?: false

            if (activity.isActivityAlive() && loaded) {
                show(activity, highAdUnitId, fallbackBackgroundColor, listener)
            } else if (!loaded) {
                listener?.onAdFailedToShow("Both Squeezeback floors failed to load or timed out (${timeoutMs}ms).")
            }
        }
    }

    private fun showInternal(
        activity: Activity,
        ad: SqueezebackAd,
        adUnitId: String,
        fallbackBackgroundColor: Int?,
        listener: SqueezebackListener?
    ) {
        val appContext = activity.applicationContext
        activeAd?.let { previous ->
            previous.adEventCallback = null
            runOnMain {
                try {
                    previous.hide()
                    previous.destroy()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clean up previous Squeezeback ad: ${e.message}")
                }
            }
        }
        activeAd = ad
        isShowing = false
        ad.adEventCallback = object : SqueezebackAdEventCallback {
            override fun onAdPaid(value: AdValue) {
                AhidoLogEventManager.logPaidAdImpression(
                    appContext, value, adUnitId, "Squeezeback", ad.getResponseInfo()
                )
            }

            override fun onAdShown() {
                isShowing = true
                runOnMain { listener?.onAdShown() }
            }

            override fun onAdHidden() {
                isShowing = false
                if (activeAd === ad) {
                    activeAd = null
                }
                runOnMain { listener?.onAdHidden() }
            }

            override fun onAdFailedToShow(error: FullScreenContentError) {
                isShowing = false
                if (activeAd === ad) {
                    activeAd = null
                }
                runOnMain { listener?.onAdFailedToShow(error.message) }
            }

            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(adUnitId)
                runOnMain { listener?.onAdClicked() }
            }
        }

        runOnMain {
            if (!activity.isActivityAlive()) return@runOnMain
            if (fallbackBackgroundColor != null) {
                val options = SqueezebackAdOptions.Builder()
                    .setFallbackBackgroundColor(fallbackBackgroundColor)
                    .build()
                ad.show(activity, options)
            } else {
                ad.show(activity)
            }
        }
    }

    fun hide() {
        val current = activeAd ?: return
        isShowing = false
        runOnMain {
            try {
                current.hide()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to hide Squeezeback ad: ${e.message}")
            }
        }
    }

    fun destroy() {
        val current = activeAd
        activeAd = null
        isShowing = false
        if (current != null) {
            runOnMain {
                try {
                    current.hide()
                    current.destroy()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to destroy Squeezeback ad: ${e.message}")
                }
            }
        }
    }

    companion object {
        private const val TAG = "AhidoSqueezeback"
    }
}

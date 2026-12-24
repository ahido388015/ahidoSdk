package com.ahido.sdk.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.R
import com.ahido.sdk.databinding.AhidoDefaultNativeAdBinding
import com.ahido.sdk.event.AhidoLogEventManager
import com.google.android.gms.ads.mediation.admob.AdMobAdapter
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAd
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AhidoAds(val config: Config) {

    val appOpen: AhidoAppOpenAdManager = AhidoAppOpenAdManager()
    val squeezeback: AhidoSqueezebackManager = AhidoSqueezebackManager()

    private val activeNativeAdViews = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<AhidoNativeAdView, Boolean>())
    )

    private val activeBannerContainers = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<ViewGroup, Boolean>()
    )

    private val activeInlineNativeAds = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<ViewGroup, NativeAd>()
    )

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    @Volatile
    private var lastFullScreenShownAt: Long = 0L

    @Volatile
    private var fullScreenAdCooldownMs: Long = config.fullScreenAdCooldownMs

    fun setFullScreenAdCooldownMs(ms: Long) {
        fullScreenAdCooldownMs = ms.coerceAtLeast(0L)
    }

    fun getFullScreenAdCooldownMs(): Long = fullScreenAdCooldownMs

    fun resetFullScreenAdCooldown() {
        lastFullScreenShownAt = 0L
    }

    internal fun canShowFullScreenAd(): Boolean {
        if (fullScreenAdCooldownMs <= 0L) return true
        return System.currentTimeMillis() - lastFullScreenShownAt >= fullScreenAdCooldownMs
    }

    internal fun markFullScreenAdShown() {
        lastFullScreenShownAt = System.currentTimeMillis()
    }

    /** Hides and destroys all active ads on the main thread. */
    fun hideAllActiveAds() {
        squeezeback.destroy()
        AhidoAdPool.clearAll()
        runOnMainThread {
            synchronized(activeNativeAdViews) {
                for (view in activeNativeAdViews) {
                    view.visibility = android.view.View.GONE
                }
            }
            synchronized(activeBannerContainers) {
                for (container in activeBannerContainers.keys) {
                    for (i in 0 until container.childCount) {
                        val child = container.getChildAt(i)
                        if (child is AdView) {
                            child.destroy()
                        }
                    }
                    container.removeAllViews()
                    container.visibility = android.view.View.GONE
                }
            }
            synchronized(activeInlineNativeAds) {
                for ((container, nativeAd) in activeInlineNativeAds.entries) {
                    nativeAd.destroy()
                    container.removeAllViews()
                    container.visibility = android.view.View.GONE
                }
                activeInlineNativeAds.clear()
            }
        }
    }

    fun registerNativeAdView(view: AhidoNativeAdView) {
        activeNativeAdViews.add(view)
        val activity = view.context.findActivity()
        if (activity != null && activity.isActivityInPiP()) {
            view.onPiPModeChanged(true)
        }
    }

    fun unregisterNativeAdView(view: AhidoNativeAdView) {
        activeNativeAdViews.remove(view)
    }

    fun onPictureInPictureModeChanged(activity: Activity, isInPictureInPictureMode: Boolean) {
        Log.d("AhidoAds", "Activity ${activity.javaClass.simpleName} Picture-in-Picture mode changed: isInPictureInPictureMode = $isInPictureInPictureMode")

        if (isInPictureInPictureMode) {
            squeezeback.hide()
        }

        synchronized(activeNativeAdViews) {
            for (view in activeNativeAdViews) {
                if (view.context.findActivity() == activity) {
                    view.onPiPModeChanged(isInPictureInPictureMode)
                }
            }
        }

        synchronized(activeBannerContainers) {
            for ((container, wasHiddenByPiP) in activeBannerContainers.entries) {
                if (container.context.findActivity() == activity) {
                    if (isInPictureInPictureMode) {
                        if (container.visibility == android.view.View.VISIBLE) {
                            container.visibility = android.view.View.GONE
                            activeBannerContainers[container] = true
                        }
                    } else {
                        if (wasHiddenByPiP == true) {
                            if (!AhidoSdk.isAdsDisabled) {
                                container.visibility = android.view.View.VISIBLE
                            }
                            activeBannerContainers[container] = false
                        }
                    }
                }
            }
        }
    }

    private fun canRequestAds(context: Context): Boolean {
        return !AhidoSdk.isAdsDisabled &&
            AhidoConsentManager.canRequestAds(context) &&
            MobileAds.isInitialized
    }

    suspend fun loadInterstitial(context: Context, adUnitId: String): Boolean {
        if (!canRequestAds(context)) {
            Log.d("AhidoAds", "Ads disabled, consent missing, or MobileAds not initialized. Skipping loadInterstitial.")
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val adRequest = AdRequest.Builder(adUnitId).build()
            InterstitialAd.load(adRequest, object : AdLoadCallback<InterstitialAd> {
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.e("AhidoAds", "Error loading Interstitial: ${adError.message}")
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }

                override fun onAdLoaded(ad: InterstitialAd) {
                    AhidoAdPool.putAd(AdType.INTERSTITIAL, adUnitId, ad)
                    Log.d("AhidoAds", "Interstitial loaded successfully")
                    if (continuation.isActive) {
                        continuation.resume(true)
                    }
                }
            })
        }
    }

    suspend fun loadInterstitial2F(context: Context, highAdUnitId: String, lowAdUnitId: String): Boolean {
        var loaded = loadInterstitial(context, highAdUnitId)
        if (!loaded) {
            Log.d("AhidoAds", "High floor Interstitial failed to load. Fetching low floor...")
            loaded = loadInterstitial(context, lowAdUnitId)
        }
        return loaded
    }

    fun showInterstitial(activity: Activity, adUnitId: String, onAdDismissed: (() -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            Log.d("AhidoAds", "Ads are disabled or activity is in PiP mode. Skipping showInterstitial.")
            onAdDismissed?.invoke()
            return
        }
        if (!canShowFullScreenAd()) {
            Log.d("AhidoAds", "Interstitial blocked by full-screen ad cooldown.")
            onAdDismissed?.invoke()
            return
        }
        val ad = AhidoAdPool.getAd(AdType.INTERSTITIAL, adUnitId) as? InterstitialAd
        if (ad != null) {
            showInterstitialDirect(activity, ad, onAdDismissed)
        } else {
            Log.w("AhidoAds", "Interstitial Ad is not ready yet.")
            onAdDismissed?.invoke()
        }
    }

    private fun showInterstitialDirect(activity: Activity, ad: InterstitialAd, onAdDismissed: (() -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            Log.d("AhidoAds", "Ads are disabled or activity is in PiP mode. Skipping showInterstitial.")
            onAdDismissed?.invoke()
            return
        }
        if (!canShowFullScreenAd()) {
            Log.d("AhidoAds", "Interstitial blocked by full-screen ad cooldown.")
            onAdDismissed?.invoke()
            return
        }
        val appContext = activity.applicationContext
        val adUnitId = ad.adUnitId
        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdPaid(value: AdValue) {
                AhidoLogEventManager.logPaidAdImpression(appContext, value, adUnitId, "Interstitial", ad.getResponseInfo())
            }

            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(adUnitId)
            }

            override fun onAdDismissedFullScreenContent() {
                runOnMainThread { onAdDismissed?.invoke() }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                runOnMainThread { onAdDismissed?.invoke() }
            }
        }
        squeezeback.hide()
        runOnMainThread {
            ad.show(activity)
            markFullScreenAdShown()
        }
    }

    fun showInterstitial2F(activity: Activity, highAdUnitId: String, lowAdUnitId: String, onAdDismissed: (() -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            Log.d("AhidoAds", "Ads are disabled or activity is in PiP mode. Skipping showInterstitial2F.")
            onAdDismissed?.invoke()
            return
        }
        if (!canShowFullScreenAd()) {
            Log.d("AhidoAds", "Interstitial2F blocked by full-screen ad cooldown.")
            onAdDismissed?.invoke()
            return
        }
        if (AhidoAdPool.hasAd(AdType.INTERSTITIAL, highAdUnitId)) {
            showInterstitial(activity, highAdUnitId, onAdDismissed)
        } else if (AhidoAdPool.hasAd(AdType.INTERSTITIAL, lowAdUnitId)) {
            showInterstitial(activity, lowAdUnitId, onAdDismissed)
        } else {
            val fallbackAd = AhidoAdPool.getAnyAd(AdType.INTERSTITIAL) as? InterstitialAd
            if (fallbackAd != null) {
                showInterstitialDirect(activity, fallbackAd, onAdDismissed)
            } else {
                Log.w("AhidoAds", "Neither high floor ($highAdUnitId) nor low floor ($lowAdUnitId) nor any generic Interstitial Ad is ready yet.")
                onAdDismissed?.invoke()
            }
        }
    }

    fun loadAndShowInterstitial2F(
        activity: Activity,
        highAdUnitId: String,
        lowAdUnitId: String,
        loadingConfig: AhidoLoadingDialogConfig = AhidoLoadingDialogConfig(),
        timeoutMs: Long = 10_000L,
        onAdDismissed: () -> Unit
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity) || !canShowFullScreenAd()
        ) {
            onAdDismissed()
            return
        }

        if (AhidoAdPool.hasAd(AdType.INTERSTITIAL, highAdUnitId) ||
            AhidoAdPool.hasAd(AdType.INTERSTITIAL, lowAdUnitId) ||
            AhidoAdPool.hasAdOfAnyId(AdType.INTERSTITIAL)
        ) {
            Log.d("AhidoAds", "Ad pool has cached Interstitial. Showing instantly.")
            showInterstitial2F(activity, highAdUnitId, lowAdUnitId, onAdDismissed)
            return
        }

        val dialog = createLoadingDialog(activity, loadingConfig)
        dialog.show()

        val scope = activity.getLifecycleScope()
        scope.launch {
            val loaded = try {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    loadInterstitial2F(activity, highAdUnitId, lowAdUnitId)
                } ?: false
            } finally {
                runOnMainThread {
                    if (dialog.isShowing && activity.isActivityAlive()) {
                        dialog.dismiss()
                    }
                }
            }

            if (activity.isActivityAlive()) {
                if (loaded) {
                    showInterstitial2F(activity, highAdUnitId, lowAdUnitId, onAdDismissed)
                } else {
                    Log.e("AhidoAds", "Both Interstitial floors failed to load or timed out (${timeoutMs}ms). Skipping ad.")
                    onAdDismissed()
                }
            }
        }
    }

    fun loadAndShowInterstitial(
        activity: Activity,
        adUnitId: String,
        loadingConfig: AhidoLoadingDialogConfig = AhidoLoadingDialogConfig(),
        timeoutMs: Long = 10_000L,
        onAdDismissed: () -> Unit
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity) || !canShowFullScreenAd()
        ) {
            onAdDismissed()
            return
        }

        if (AhidoAdPool.hasAd(AdType.INTERSTITIAL, adUnitId) || AhidoAdPool.hasAdOfAnyId(AdType.INTERSTITIAL)) {
            Log.d("AhidoAds", "Ad pool has cached Interstitial. Showing instantly.")
            showInterstitial(activity, adUnitId, onAdDismissed)
            return
        }

        val dialog = createLoadingDialog(activity, loadingConfig)
        dialog.show()

        val scope = activity.getLifecycleScope()
        scope.launch {
            val loaded = try {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    loadInterstitial(activity, adUnitId)
                } ?: false
            } finally {
                runOnMainThread {
                    if (dialog.isShowing && activity.isActivityAlive()) {
                        dialog.dismiss()
                    }
                }
            }

            if (activity.isActivityAlive()) {
                if (loaded) {
                    showInterstitial(activity, adUnitId, onAdDismissed)
                } else {
                    Log.e("AhidoAds", "Interstitial failed to load or timed out (${timeoutMs}ms). Skipping ad.")
                    onAdDismissed()
                }
            }
        }
    }

    suspend fun loadRewarded(context: Context, adUnitId: String): Boolean {
        if (!canRequestAds(context)) {
            Log.d("AhidoAds", "Ads disabled, consent missing, or MobileAds not initialized. Skipping loadRewarded.")
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val adRequest = AdRequest.Builder(adUnitId).build()
            RewardedAd.load(adRequest, object : AdLoadCallback<RewardedAd> {
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.e("AhidoAds", "Error loading Rewarded: ${adError.message}")
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }

                override fun onAdLoaded(ad: RewardedAd) {
                    AhidoAdPool.putAd(AdType.REWARDED, adUnitId, ad)
                    Log.d("AhidoAds", "Rewarded loaded successfully")
                    if (continuation.isActive) {
                        continuation.resume(true)
                    }
                }
            })
        }
    }

    fun showRewarded(
        activity: Activity,
        adUnitId: String,
        onUserEarnedReward: (amount: Int, type: String) -> Unit,
        onAdDismissed: (() -> Unit)? = null
    ) {
        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            Log.d("AhidoAds", "Ads are disabled or activity is in PiP mode. Skipping showRewarded.")
            onAdDismissed?.invoke()
            return
        }
        val ad = AhidoAdPool.getAd(AdType.REWARDED, adUnitId) as? RewardedAd
        if (ad != null) {
            showRewardedDirect(activity, ad, onUserEarnedReward, onAdDismissed)
        } else {
            Log.w("AhidoAds", "Rewarded Ad is not ready yet.")
            onAdDismissed?.invoke()
        }
    }

    private fun showRewardedDirect(
        activity: Activity,
        ad: RewardedAd,
        onUserEarnedReward: (amount: Int, type: String) -> Unit,
        onAdDismissed: (() -> Unit)? = null
    ) {
        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            Log.d("AhidoAds", "Ads are disabled or activity is in PiP mode. Skipping showRewarded.")
            onAdDismissed?.invoke()
            return
        }
        val appContext = activity.applicationContext
        val adUnitId = ad.adUnitId
        ad.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdPaid(value: AdValue) {
                AhidoLogEventManager.logPaidAdImpression(appContext, value, adUnitId, "Rewarded", ad.getResponseInfo())
            }

            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(adUnitId)
            }

            override fun onAdDismissedFullScreenContent() {
                runOnMainThread { onAdDismissed?.invoke() }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                runOnMainThread { onAdDismissed?.invoke() }
            }
        }
        squeezeback.hide()
        runOnMainThread {
            ad.show(activity) { rewardItem ->
                runOnMainThread { onUserEarnedReward(rewardItem.amount, rewardItem.type) }
            }
        }
    }

    suspend fun loadRewarded2F(context: Context, highAdUnitId: String, lowAdUnitId: String): Boolean {
        var loaded = loadRewarded(context, highAdUnitId)
        if (!loaded) {
            Log.d("AhidoAds", "High floor Rewarded failed to load. Fetching low floor...")
            loaded = loadRewarded(context, lowAdUnitId)
        }
        return loaded
    }

    fun showRewarded2F(
        activity: Activity,
        highAdUnitId: String,
        lowAdUnitId: String,
        onUserEarnedReward: (amount: Int, type: String) -> Unit,
        onAdDismissed: (() -> Unit)? = null
    ) {
        if (AhidoAdPool.hasAd(AdType.REWARDED, highAdUnitId)) {
            showRewarded(activity, highAdUnitId, onUserEarnedReward, onAdDismissed)
        } else if (AhidoAdPool.hasAd(AdType.REWARDED, lowAdUnitId)) {
            showRewarded(activity, lowAdUnitId, onUserEarnedReward, onAdDismissed)
        } else {
            val fallbackAd = AhidoAdPool.getAnyAd(AdType.REWARDED) as? RewardedAd
            if (fallbackAd != null) {
                showRewardedDirect(activity, fallbackAd, onUserEarnedReward, onAdDismissed)
            } else {
                Log.w("AhidoAds", "Neither high floor ($highAdUnitId) nor low floor ($lowAdUnitId) nor any generic Rewarded Ad is ready yet.")
                onAdDismissed?.invoke()
            }
        }
    }

    fun loadAndShowRewarded2F(
        activity: Activity,
        highAdUnitId: String,
        lowAdUnitId: String,
        onUserEarnedReward: (amount: Int, type: String) -> Unit,
        loadingConfig: AhidoLoadingDialogConfig = AhidoLoadingDialogConfig(),
        timeoutMs: Long = 10_000L,
        onAdDismissed: () -> Unit
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity)
        ) {
            onAdDismissed()
            return
        }

        if (AhidoAdPool.hasAd(AdType.REWARDED, highAdUnitId) ||
            AhidoAdPool.hasAd(AdType.REWARDED, lowAdUnitId) ||
            AhidoAdPool.hasAdOfAnyId(AdType.REWARDED)
        ) {
            Log.d("AhidoAds", "Ad pool has cached Rewarded. Showing instantly.")
            showRewarded2F(activity, highAdUnitId, lowAdUnitId, onUserEarnedReward, onAdDismissed)
            return
        }

        val dialog = createLoadingDialog(activity, loadingConfig)
        dialog.show()

        val scope = activity.getLifecycleScope()
        scope.launch {
            val loaded = try {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    loadRewarded2F(activity, highAdUnitId, lowAdUnitId)
                } ?: false
            } finally {
                runOnMainThread {
                    if (dialog.isShowing && activity.isActivityAlive()) {
                        dialog.dismiss()
                    }
                }
            }

            if (activity.isActivityAlive()) {
                if (loaded) {
                    showRewarded2F(activity, highAdUnitId, lowAdUnitId, onUserEarnedReward, onAdDismissed)
                } else {
                    Log.e("AhidoAds", "Both Rewarded floors failed to load or timed out (${timeoutMs}ms). Skipping ad.")
                    onAdDismissed()
                }
            }
        }
    }

    fun loadAndShowRewarded(
        activity: Activity,
        adUnitId: String,
        onUserEarnedReward: (amount: Int, type: String) -> Unit,
        loadingConfig: AhidoLoadingDialogConfig = AhidoLoadingDialogConfig(),
        timeoutMs: Long = 10_000L,
        onAdDismissed: () -> Unit
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity)
        ) {
            onAdDismissed()
            return
        }

        if (AhidoAdPool.hasAd(AdType.REWARDED, adUnitId) || AhidoAdPool.hasAdOfAnyId(AdType.REWARDED)) {
            Log.d("AhidoAds", "Ad pool has cached Rewarded. Showing instantly.")
            showRewarded(activity, adUnitId, onUserEarnedReward, onAdDismissed)
            return
        }

        val dialog = createLoadingDialog(activity, loadingConfig)
        dialog.show()

        val scope = activity.getLifecycleScope()
        scope.launch {
            val loaded = try {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    loadRewarded(activity, adUnitId)
                } ?: false
            } finally {
                runOnMainThread {
                    if (dialog.isShowing && activity.isActivityAlive()) {
                        dialog.dismiss()
                    }
                }
            }

            if (activity.isActivityAlive()) {
                if (loaded) {
                    showRewarded(activity, adUnitId, onUserEarnedReward, onAdDismissed)
                } else {
                    Log.e("AhidoAds", "Rewarded failed to load or timed out (${timeoutMs}ms). Skipping ad.")
                    onAdDismissed()
                }
            }
        }
    }

    suspend fun loadAppOpen(context: Context, adUnitId: String): Boolean {
        if (!canRequestAds(context)) {
            Log.d("AhidoAds", "Ads disabled, consent missing, or MobileAds not initialized. Skipping loadAppOpen.")
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val adRequest = AdRequest.Builder(adUnitId).build()
            AppOpenAd.load(
                adRequest,
                object : AdLoadCallback<AppOpenAd> {
                    override fun onAdLoaded(ad: AppOpenAd) {
                        AhidoAdPool.putAd(AdType.APP_OPEN, adUnitId, ad)
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        Log.e("AhidoAds", "Error loading App Open: ${adError.message}")
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
            )
        }
    }

    fun showAppOpen(activity: Activity, adUnitId: String, onAdDismissed: (() -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP()) {
            onAdDismissed?.invoke()
            return
        }
        if (!canShowFullScreenAd()) {
            Log.d("AhidoAds", "App Open blocked by full-screen ad cooldown.")
            onAdDismissed?.invoke()
            return
        }
        val ad = AhidoAdPool.getAd(AdType.APP_OPEN, adUnitId) as? AppOpenAd
        if (ad == null) {
            Log.w("AhidoAds", "App Open Ad is not ready yet.")
            onAdDismissed?.invoke()
            return
        }
        val appContext = activity.applicationContext
        ad.adEventCallback = object : AppOpenAdEventCallback {
            override fun onAdPaid(value: AdValue) {
                AhidoLogEventManager.logPaidAdImpression(appContext, value, adUnitId, "AppOpen", ad.getResponseInfo())
            }

            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(adUnitId)
            }

            override fun onAdDismissedFullScreenContent() {
                runOnMainThread { onAdDismissed?.invoke() }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                runOnMainThread { onAdDismissed?.invoke() }
            }
        }
        squeezeback.hide()
        runOnMainThread {
            ad.show(activity)
            markFullScreenAdShown()
        }
    }

    fun loadAndShowAppOpen(
        activity: Activity,
        adUnitId: String,
        timeoutMs: Long = 5000L,
        loadingConfig: AhidoLoadingDialogConfig = AhidoLoadingDialogConfig(),
        onAdDismissed: () -> Unit
    ) {
        if (!activity.isActivityAlive() || AhidoSdk.isAdsDisabled || activity.isActivityInPiP() ||
            !AhidoConsentManager.canRequestAds(activity) || !canShowFullScreenAd()
        ) {
            onAdDismissed()
            return
        }

        if (AhidoAdPool.hasAd(AdType.APP_OPEN, adUnitId) || AhidoAdPool.hasAdOfAnyId(AdType.APP_OPEN)) {
            Log.d("AhidoAds", "Ad pool has cached App Open. Showing instantly.")
            showAppOpen(activity, adUnitId, onAdDismissed)
            return
        }

        val dialog = createLoadingDialog(activity, loadingConfig)
        dialog.show()

        val scope = activity.getLifecycleScope()
        scope.launch {
            val loaded = try {
                kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                    loadAppOpen(activity, adUnitId)
                } ?: false
            } finally {
                runOnMainThread {
                    if (dialog.isShowing && activity.isActivityAlive()) {
                        dialog.dismiss()
                    }
                }
            }

            if (activity.isActivityAlive()) {
                if (loaded) {
                    showAppOpen(activity, adUnitId, onAdDismissed)
                } else {
                    Log.w("AhidoAds", "App Open load timed out or failed within ${timeoutMs}ms. Skipping ad.")
                    onAdDismissed()
                }
            }
        }
    }

    /** @param collapsibleType "top", "bottom", or null for standard banner. */
    fun showBanner(
        activity: Activity,
        container: ViewGroup,
        adUnitId: String,
        adSize: AdSize = AdSize.BANNER,
        collapsibleType: String? = null
    ) {
        synchronized(activeBannerContainers) {
            activeBannerContainers[container] = false
        }

        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child is AdView) {
                child.destroy()
            }
        }
        container.removeAllViews()

        container.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                synchronized(activeBannerContainers) {
                    activeBannerContainers[container] = false
                }
            }

            override fun onViewDetachedFromWindow(v: android.view.View) {
                synchronized(activeBannerContainers) {
                    activeBannerContainers.remove(container)
                }
                for (i in 0 until container.childCount) {
                    val child = container.getChildAt(i)
                    if (child is AdView) {
                        child.destroy()
                    }
                }
                container.removeAllViews()
                container.removeOnAttachStateChangeListener(this)
            }
        })

        if (!canRequestAds(activity) || activity.isActivityInPiP()) {
            Log.d("AhidoAds", "Ads disabled, PiP mode, consent missing, or MobileAds not initialized. Hiding banner container.")
            container.visibility = android.view.View.GONE
            return
        }

        val adView = AdView(activity)
        container.addView(adView)
        container.visibility = android.view.View.VISIBLE

        val requestBuilder = BannerAdRequest.Builder(adUnitId, adSize)
        if (collapsibleType != null) {
            val extras = android.os.Bundle().apply {
                putString("collapsible", collapsibleType)
            }
            requestBuilder.putAdSourceExtrasBundle(AdMobAdapter::class.java, extras)
        }

        val appContext = activity.applicationContext
        adView.loadAd(
            requestBuilder.build(),
            object : AdLoadCallback<BannerAd> {
                override fun onAdLoaded(ad: BannerAd) {
                    ad.adEventCallback = object : BannerAdEventCallback {
                        override fun onAdPaid(value: AdValue) {
                            AhidoLogEventManager.logPaidAdImpression(
                                appContext, value, adUnitId, "Banner", ad.getResponseInfo()
                            )
                        }

                        override fun onAdClicked() {
                            AhidoLogEventManager.logClickAdsEvent(adUnitId)
                        }
                    }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.e("AhidoAds", "Error loading Banner: ${adError.message}")
                }
            }
        )
    }

    suspend fun loadNativeAd(context: Context, adUnitId: String): NativeAd? {
        if (!canRequestAds(context)) {
            Log.d("AhidoAds", "Ads disabled, consent missing, or MobileAds not initialized. Skipping loadNativeAd.")
            return null
        }

        val cachedAd = AhidoAdPool.getAd(AdType.NATIVE, adUnitId) as? NativeAd
        if (cachedAd != null) {
            Log.d("AhidoAds", "Returning cached Native Ad from pool.")
            return cachedAd
        }

        val appContext = context.applicationContext
        return suspendCancellableCoroutine { continuation ->
            val request = NativeAdRequest.Builder(
                adUnitId,
                listOf(NativeAd.NativeAdType.NATIVE)
            ).build()

            NativeAdLoader.load(
                request,
                object : NativeAdLoaderCallback {
                    override fun onNativeAdLoaded(nativeAd: NativeAd) {
                        nativeAd.adEventCallback = object : NativeAdEventCallback {
                            override fun onAdPaid(value: AdValue) {
                                AhidoLogEventManager.logPaidAdImpression(
                                    appContext, value, adUnitId, "Native", nativeAd.getResponseInfo()
                                )
                            }

                            override fun onAdClicked() {
                                AhidoLogEventManager.logClickAdsEvent(adUnitId)
                            }
                        }
                        if (continuation.isActive) {
                            continuation.resume(nativeAd)
                        } else {
                            AhidoAdPool.putAd(AdType.NATIVE, adUnitId, nativeAd)
                        }
                    }

                    override fun onAdFailedToLoad(adError: LoadAdError) {
                        Log.e("AhidoAds", "Error loading Native Ad: ${adError.message}")
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                }
            )
        }
    }

    fun preloadNativeAd(context: Context, adUnitId: String, onLoaded: ((success: Boolean) -> Unit)? = null) {
        if (!canRequestAds(context)) {
            onLoaded?.invoke(false)
            return
        }

        if (AhidoAdPool.hasAd(AdType.NATIVE, adUnitId)) {
            onLoaded?.invoke(true)
            return
        }

        val appContext = context.applicationContext
        val request = NativeAdRequest.Builder(
            adUnitId,
            listOf(NativeAd.NativeAdType.NATIVE)
        ).build()

        NativeAdLoader.load(
            request,
            object : NativeAdLoaderCallback {
                override fun onNativeAdLoaded(nativeAd: NativeAd) {
                    nativeAd.adEventCallback = object : NativeAdEventCallback {
                        override fun onAdPaid(value: AdValue) {
                            AhidoLogEventManager.logPaidAdImpression(
                                appContext, value, adUnitId, "Native", nativeAd.getResponseInfo()
                            )
                        }

                        override fun onAdClicked() {
                            AhidoLogEventManager.logClickAdsEvent(adUnitId)
                        }
                    }
                    AhidoAdPool.putAd(AdType.NATIVE, adUnitId, nativeAd)
                    onLoaded?.invoke(true)
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.e("AhidoAds", "Error preloading Native Ad: ${adError.message}")
                    onLoaded?.invoke(false)
                }
            }
        )
    }

    fun preloadNativeAd2F(context: Context, highAdUnitId: String, lowAdUnitId: String, onComplete: ((success: Boolean) -> Unit)? = null) {
        preloadNativeAd(context, highAdUnitId) { success ->
            if (success) {
                onComplete?.invoke(true)
            } else {
                preloadNativeAd(context, lowAdUnitId) { lowSuccess ->
                    onComplete?.invoke(lowSuccess)
                }
            }
        }
    }

    suspend fun loadNativeAd2F(context: Context, highAdUnitId: String, lowAdUnitId: String): NativeAd? {
        var nativeAd = loadNativeAd(context, highAdUnitId)
        if (nativeAd == null) {
            Log.d("AhidoAds", "High floor Native Ad failed to load. Fetching low floor...")
            nativeAd = loadNativeAd(context, lowAdUnitId)
        }
        return nativeAd
    }

    fun loadAndShowNativeAd(
        context: Context,
        adUnitId: String,
        container: ViewGroup,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        if (AhidoSdk.isAdsDisabled) {
            Log.d("AhidoAds", "Ads are disabled. Hiding native ad container.")
            destroyInlineNativeAd(container)
            container.removeAllViews()
            container.visibility = android.view.View.GONE
            onComplete?.invoke(false)
            return
        }
        val scope = context.getLifecycleScope()
        scope.launch {
            val nativeAd = loadNativeAd(context, adUnitId)
            val activity = container.context.findActivity()
            if (activity == null || activity.isActivityAlive()) {
                if (nativeAd != null) {
                    attachInlineNativeAd(context, container, nativeAd, activity)
                    onComplete?.invoke(true)
                } else {
                    onComplete?.invoke(false)
                }
            } else {
                nativeAd?.destroy()
                onComplete?.invoke(false)
            }
        }
    }

    fun loadAndShowNativeAd2F(
        context: Context,
        highAdUnitId: String,
        lowAdUnitId: String,
        container: ViewGroup,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        if (AhidoSdk.isAdsDisabled) {
            Log.d("AhidoAds", "Ads are disabled. Hiding native ad container.")
            destroyInlineNativeAd(container)
            container.removeAllViews()
            container.visibility = android.view.View.GONE
            onComplete?.invoke(false)
            return
        }
        val scope = context.getLifecycleScope()
        scope.launch {
            val nativeAd = loadNativeAd2F(context, highAdUnitId, lowAdUnitId)
            val activity = container.context.findActivity()
            if (activity == null || activity.isActivityAlive()) {
                if (nativeAd != null) {
                    attachInlineNativeAd(context, container, nativeAd, activity)
                    onComplete?.invoke(true)
                } else {
                    onComplete?.invoke(false)
                }
            } else {
                nativeAd?.destroy()
                onComplete?.invoke(false)
            }
        }
    }

    private fun destroyInlineNativeAd(container: ViewGroup) {
        synchronized(activeInlineNativeAds) {
            activeInlineNativeAds.remove(container)?.destroy()
        }
    }

    private fun attachInlineNativeAd(
        context: Context,
        container: ViewGroup,
        nativeAd: NativeAd,
        activity: Activity?
    ) {
        destroyInlineNativeAd(container)
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child is AdView) {
                child.destroy()
            }
        }
        container.removeAllViews()

        val adView = inflateDefaultNativeAdView(context)
        populateNativeAdView(nativeAd, adView)
        container.addView(adView)

        synchronized(activeInlineNativeAds) {
            activeInlineNativeAds[container] = nativeAd
        }

        container.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {}
            override fun onViewDetachedFromWindow(v: android.view.View) {
                synchronized(activeInlineNativeAds) {
                    if (activeInlineNativeAds[container] === nativeAd) {
                        activeInlineNativeAds.remove(container)
                        nativeAd.destroy()
                    }
                }
                container.removeOnAttachStateChangeListener(this)
            }
        })

        if (activity != null && activity.isActivityInPiP()) {
            container.visibility = android.view.View.GONE
        } else {
            container.visibility = android.view.View.VISIBLE
        }
    }

    fun inflateDefaultNativeAdView(context: Context): NativeAdView {
        val binding = AhidoDefaultNativeAdBinding.inflate(LayoutInflater.from(context))
        val adView = binding.root
        adView.headlineView = binding.adHeadline
        adView.bodyView = binding.adBody
        adView.callToActionView = binding.adCallToAction
        adView.iconView = binding.adAppIcon
        return adView
    }

    fun populateNativeAdView(nativeAd: NativeAd, adView: NativeAdView) {
        adView.headlineView = adView.findViewById(R.id.ad_headline) ?: adView.headlineView
        adView.bodyView = adView.findViewById(R.id.ad_body) ?: adView.bodyView
        adView.callToActionView = adView.findViewById(R.id.ad_call_to_action) ?: adView.callToActionView
        adView.iconView = adView.findViewById(R.id.ad_app_icon) ?: adView.iconView
        val mediaView = adView.findViewById<MediaView>(R.id.ad_media) ?: adView.mediaView

        (adView.headlineView as? android.widget.TextView)?.text = nativeAd.headline

        if (nativeAd.body == null) {
            adView.bodyView?.visibility = android.view.View.INVISIBLE
        } else {
            adView.bodyView?.visibility = android.view.View.VISIBLE
            (adView.bodyView as? android.widget.TextView)?.text = nativeAd.body
        }

        if (nativeAd.callToAction == null) {
            adView.callToActionView?.visibility = android.view.View.INVISIBLE
        } else {
            adView.callToActionView?.visibility = android.view.View.VISIBLE
            (adView.callToActionView as? android.widget.Button)?.text = nativeAd.callToAction
        }

        if (nativeAd.icon == null) {
            adView.iconView?.visibility = android.view.View.GONE
        } else {
            adView.iconView?.visibility = android.view.View.VISIBLE
            (adView.iconView as? android.widget.ImageView)?.setImageDrawable(nativeAd.icon?.drawable)
        }

        adView.registerNativeAd(nativeAd, mediaView)
    }

    private fun createLoadingDialog(activity: Activity, config: AhidoLoadingDialogConfig): android.app.Dialog {
        return buildLoadingDialog(activity, config)
    }

    data class Config(
        /** Optional AdMob App ID. Falls back to `com.google.android.gms.ads.APPLICATION_ID` in AndroidManifest.xml. */
        val adMobAppId: String? = null,
        val testDeviceIds: List<String> = emptyList(),
        /** Min interval (ms) between Interstitial/App Open ads; 0 disables. */
        val fullScreenAdCooldownMs: Long = 30_000L
    )
}

fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

fun Activity.isActivityInPiP(): Boolean {
    return android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N && this.isInPictureInPictureMode
}

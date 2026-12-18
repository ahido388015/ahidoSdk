package com.ahido.sdk.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.ahido.sdk.R
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.databinding.AhidoDefaultNativeAdBinding
import com.ahido.sdk.event.AhidoLogEventManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AhidoAds(val config: Config) {

    /**
     * Auto-managed App Open ad helper. Call [AhidoAppOpenAdManager.start] from your Application
     * class once to enable automatic show-on-foreground behavior.
     */
    val appOpen: AhidoAppOpenAdManager = AhidoAppOpenAdManager()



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

    // ---------- Full-screen ad cooldown (Interstitial + App Open) ----------

    @Volatile
    private var lastFullScreenShownAt: Long = 0L

    @Volatile
    private var fullScreenAdCooldownMs: Long = config.fullScreenAdCooldownMs

    /**
     * Updates the cooldown (in ms) between two full-screen ads (Interstitial + App Open).
     * Set to 0 to disable. Defaults to [Config.fullScreenAdCooldownMs] (30s).
     */
    fun setFullScreenAdCooldownMs(ms: Long) {
        fullScreenAdCooldownMs = ms.coerceAtLeast(0L)
    }

    /** Current full-screen ad cooldown in ms. */
    fun getFullScreenAdCooldownMs(): Long = fullScreenAdCooldownMs

    /** Resets the cooldown timer immediately so the next full-screen ad can show. */
    fun resetFullScreenAdCooldown() {
        lastFullScreenShownAt = 0L
    }

    /** True when enough time has passed since the last full-screen ad to show another. */
    internal fun canShowFullScreenAd(): Boolean {
        if (fullScreenAdCooldownMs <= 0L) return true
        return System.currentTimeMillis() - lastFullScreenShownAt >= fullScreenAdCooldownMs
    }

    /** Marks "now" as the last full-screen ad show time. Called by show paths after `ad.show(...)`. */
    internal fun markFullScreenAdShown() {
        lastFullScreenShownAt = System.currentTimeMillis()
    }

    /**
     * Hides and destroys all active ads immediately (e.g. when removing ads on purchase).
     * Safe to call from any thread — view updates are dispatched to the main thread.
     */
    fun hideAllActiveAds() {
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

        // Collapse or restore only native ad views belonging to this activity
        synchronized(activeNativeAdViews) {
            for (view in activeNativeAdViews) {
                if (view.context.findActivity() == activity) {
                    view.onPiPModeChanged(isInPictureInPictureMode)
                }
            }
        }

        // Collapse or restore only banner containers belonging to this activity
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

    suspend fun loadInterstitial(context: Context, adUnitId: String): Boolean {
        if (AhidoSdk.isAdsDisabled || !AhidoConsentManager.canRequestAds(context)) {
            Log.d("AhidoAds", "Ads are disabled or UMP Consent is not gathered. Skipping loadInterstitial.")
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val adRequest = AdRequest.Builder().build()
            InterstitialAd.load(context, adUnitId, adRequest, object : InterstitialAdLoadCallback() {
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.e("AhidoAds", "Error loading Interstitial: ${adError.message}")
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }

                override fun onAdLoaded(interstitialAd: InterstitialAd) {
                    AhidoAdPool.putAd(AdType.INTERSTITIAL, adUnitId, interstitialAd)
                    
                    // Automatically attach ad revenue tracking listener
                    interstitialAd.setOnPaidEventListener { adValue ->
                        AhidoLogEventManager.logPaidAdImpression(context, adValue, adUnitId, "Interstitial")
                    }
                    
                    Log.d("AhidoAds", "Interstitial loaded successfully")
                    if (continuation.isActive) {
                        continuation.resume(true)
                    }
                }
            })
        }
    }

    /**
     * Loads an Interstitial Ad with a 2-floor priority waterfall.
     * Tries high priority first, falls back to low priority if it fails.
     * Returns true if successfully loaded on either floor, false otherwise.
     */
    suspend fun loadInterstitial2F(context: Context, highAdUnitId: String, lowAdUnitId: String): Boolean {
        var loaded = loadInterstitial(context, highAdUnitId)
        if (!loaded) {
            Log.d("AhidoAds", "High floor Interstitial failed to load. Fetching low floor...")
            loaded = loadInterstitial(context, lowAdUnitId)
        }
        return loaded
    }

    /**
     * Shows the Interstitial Ad if it has been loaded previously.
     */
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
            ad.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
                override fun onAdClicked() {
                    // Track click event automatically
                    AhidoLogEventManager.logClickAdsEvent(ad.adUnitId)
                }
                
                override fun onAdDismissedFullScreenContent() {
                    onAdDismissed?.invoke()
                }

                override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                    onAdDismissed?.invoke()
                }
            }
            ad.show(activity)
            markFullScreenAdShown()
        } else {
            Log.w("AhidoAds", "Interstitial Ad is not ready yet.")
            onAdDismissed?.invoke()
        }
    }

    /**
     * Shows an already-retrieved Interstitial Ad directly. Used by the 2-floor waterfall
     * fallback path where the ad was obtained via [AhidoAdPool.getAnyAd] rather than by ID.
     */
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
        ad.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(ad.adUnitId)
            }

            override fun onAdDismissedFullScreenContent() {
                onAdDismissed?.invoke()
            }

            override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                onAdDismissed?.invoke()
            }
        }
        ad.show(activity)
        markFullScreenAdShown()
    }

    /**
     * Shows the Interstitial Ad from a 2-floor waterfall by checking either the high or low floor cache.
     */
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
            // Fallback: explicitly retrieve any available interstitial from the pool
            // regardless of its ad unit ID (e.g. leftover from a previous waterfall load).
            val fallbackAd = AhidoAdPool.getAnyAd(AdType.INTERSTITIAL) as? InterstitialAd
            if (fallbackAd != null) {
                showInterstitialDirect(activity, fallbackAd, onAdDismissed)
            } else {
                Log.w("AhidoAds", "Neither high floor ($highAdUnitId) nor low floor ($lowAdUnitId) nor any generic Interstitial Ad is ready yet.")
                onAdDismissed?.invoke()
            }
        }
    }

    /**
     * Loads an Interstitial ad with a 2-floor waterfall (High -> Low)
     * and shows it automatically upon successful load.
     * Checks the pool, cooldown, and ads-disabled state before displaying a loading dialog.
     * Proceeds immediately calling [onAdDismissed] if both floors fail or [timeoutMs] expires.
     */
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

        // Show immediately if a cached Interstitial is already in the pool (0ms delay).
        if (AhidoAdPool.hasAd(AdType.INTERSTITIAL, highAdUnitId) ||
            AhidoAdPool.hasAd(AdType.INTERSTITIAL, lowAdUnitId) ||
            AhidoAdPool.hasAdOfAnyId(AdType.INTERSTITIAL)
        ) {
            Log.d("AhidoAds", "Ad pool has cached Interstitial. Showing instantly.")
            showInterstitial2F(activity, highAdUnitId, lowAdUnitId, onAdDismissed)
            return
        }

        // Show preparing ad loading dialog locally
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

    /**
     * Loads an Interstitial ad and shows it automatically upon successful load.
     * Checks the pool, cooldown, and ads-disabled state first; if a cached ad is available,
     * displays it instantly (0ms delay).
     * Proceeds immediately calling [onAdDismissed] if loading fails or [timeoutMs] expires.
     */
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

        // Check if an ad is already available in the pool.
        if (AhidoAdPool.hasAd(AdType.INTERSTITIAL, adUnitId) || AhidoAdPool.hasAdOfAnyId(AdType.INTERSTITIAL)) {
            Log.d("AhidoAds", "Ad pool has cached Interstitial. Showing instantly.")
            showInterstitial(activity, adUnitId, onAdDismissed)
            return
        }

        // Show preparing ad loading dialog locally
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
        if (AhidoSdk.isAdsDisabled || !AhidoConsentManager.canRequestAds(context)) {
            Log.d("AhidoAds", "Ads are disabled or UMP Consent is not gathered. Skipping loadRewarded.")
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val adRequest = AdRequest.Builder().build()
            RewardedAd.load(context, adUnitId, adRequest, object : RewardedAdLoadCallback() {
                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.e("AhidoAds", "Error loading Rewarded: ${adError.message}")
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }

                override fun onAdLoaded(rewardedAd: RewardedAd) {
                    AhidoAdPool.putAd(AdType.REWARDED, adUnitId, rewardedAd)
                    
                    // Automatically attach ad revenue tracking listener
                    rewardedAd.setOnPaidEventListener { adValue ->
                        AhidoLogEventManager.logPaidAdImpression(context, adValue, adUnitId, "Rewarded")
                    }
                    
                    Log.d("AhidoAds", "Rewarded loaded successfully")
                    if (continuation.isActive) {
                        continuation.resume(true)
                    }
                }
            })
        }
    }

    /**
     * Shows the Rewarded Ad if it is loaded.
     */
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
            ad.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
                override fun onAdClicked() {
                    // Track click event automatically
                    AhidoLogEventManager.logClickAdsEvent(ad.adUnitId)
                }
                
                override fun onAdDismissedFullScreenContent() {
                    onAdDismissed?.invoke()
                }

                override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                    onAdDismissed?.invoke()
                }
            }
            ad.show(activity) { rewardItem ->
                onUserEarnedReward(rewardItem.amount, rewardItem.type)
            }
        } else {
            Log.w("AhidoAds", "Rewarded Ad is not ready yet.")
            onAdDismissed?.invoke()
        }
    }

    /**
     * Shows an already-retrieved Rewarded Ad directly. Used by the 2-floor waterfall
     * fallback path where the ad was obtained via [AhidoAdPool.getAnyAd] rather than by ID.
     */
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
        ad.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(ad.adUnitId)
            }

            override fun onAdDismissedFullScreenContent() {
                onAdDismissed?.invoke()
            }

            override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                onAdDismissed?.invoke()
            }
        }
        ad.show(activity) { rewardItem ->
            onUserEarnedReward(rewardItem.amount, rewardItem.type)
        }
    }

    /**
     * Loads a Rewarded Ad with a 2-floor priority waterfall.
     * Tries high priority first, falls back to low priority if it fails.
     * Returns true if successfully loaded on either floor, false otherwise.
     */
    suspend fun loadRewarded2F(context: Context, highAdUnitId: String, lowAdUnitId: String): Boolean {
        var loaded = loadRewarded(context, highAdUnitId)
        if (!loaded) {
            Log.d("AhidoAds", "High floor Rewarded failed to load. Fetching low floor...")
            loaded = loadRewarded(context, lowAdUnitId)
        }
        return loaded
    }

    /**
     * Shows the Rewarded Ad from a 2-floor waterfall by checking either the high or low floor cache.
     */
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
            // Fallback: explicitly retrieve any available rewarded ad from the pool
            // regardless of its ad unit ID (e.g. leftover from a previous waterfall load).
            val fallbackAd = AhidoAdPool.getAnyAd(AdType.REWARDED) as? RewardedAd
            if (fallbackAd != null) {
                showRewardedDirect(activity, fallbackAd, onUserEarnedReward, onAdDismissed)
            } else {
                Log.w("AhidoAds", "Neither high floor ($highAdUnitId) nor low floor ($lowAdUnitId) nor any generic Rewarded Ad is ready yet.")
                onAdDismissed?.invoke()
            }
        }
    }

    /**
     * Loads a Rewarded ad with a 2-floor waterfall (High -> Low) and shows it automatically
     * upon successful load. Checks the pool and ads-disabled state before showing the loading dialog.
     * If both floors fail or [timeoutMs] expires, [onAdDismissed] is invoked immediately.
     */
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

    /**
     * Loads a Rewarded ad and shows it automatically upon successful load.
     * Checks the pool and ads-disabled state first; if a cached ad is available,
     * displays it instantly (0ms delay).
     * Proceeds immediately calling [onAdDismissed] if loading fails or [timeoutMs] expires.
     */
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

        // Check if an ad is already available in the pool.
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

    suspend fun loadAppOpen(
        context: Context,
        adUnitId: String
    ): Boolean {
        if (AhidoSdk.isAdsDisabled || !AhidoConsentManager.canRequestAds(context)) {
            Log.d("AhidoAds", "Ads disabled or consent not granted. Skipping loadAppOpen.")
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            com.google.android.gms.ads.appopen.AppOpenAd.load(
                context, adUnitId, AdRequest.Builder().build(),
                object : com.google.android.gms.ads.appopen.AppOpenAd.AppOpenAdLoadCallback() {
                    override fun onAdLoaded(ad: com.google.android.gms.ads.appopen.AppOpenAd) {
                        AhidoAdPool.putAd(AdType.APP_OPEN, adUnitId, ad)
                        ad.setOnPaidEventListener { adValue ->
                            AhidoLogEventManager.logPaidAdImpression(context, adValue, adUnitId, "AppOpen")
                        }
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.e("AhidoAds", "Error loading App Open: ${error.message}")
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
            )
        }
    }

    /**
     * Shows a previously loaded App Open Ad. For manual control. The ad is consumed (one-shot).
     */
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
        val ad = AhidoAdPool.getAd(AdType.APP_OPEN, adUnitId) as? com.google.android.gms.ads.appopen.AppOpenAd
        if (ad == null) {
            Log.w("AhidoAds", "App Open Ad is not ready yet.")
            onAdDismissed?.invoke()
            return
        }
        ad.fullScreenContentCallback = object : com.google.android.gms.ads.FullScreenContentCallback() {
            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(adUnitId)
            }

            override fun onAdDismissedFullScreenContent() { onAdDismissed?.invoke() }
            override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                onAdDismissed?.invoke()
            }
        }
        ad.show(activity)
        markFullScreenAdShown()
    }

    /**
     * Loads an App Open ad and shows it as soon as it's ready, displaying a fullscreen loading
     * dialog while waiting. Designed for splash flows where you want to gate navigation behind the
     * ad. If loading takes longer than [timeoutMs] or fails, [onAdDismissed] is invoked
     * immediately so the user is not blocked.
     *
     * If you also use the auto-managed mode ([appOpen]), add your splash Activity to its
     * blocklist via `appOpen.start(blockedActivities = setOf(SplashActivity::class.java, ...))`
     * to avoid duplicate shows on the same foreground event.
     */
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

    /**
     * Loads and attaches a Banner Ad directly into a Container View.
     * Supports collapsible banners by providing [collapsibleType].
     *
     * @param activity Android Activity.
     * @param container Container View to attach the ad to.
     * @param adUnitId AdMob Ad Unit ID.
     * @param adSize Ad size (defaults to BANNER).
     * @param collapsibleType Collapsible position: "top", "bottom", or null (standard adaptive banner).
     */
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
        
        // Destroy any existing AdView in this container first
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
                // Destroy AdViews inside the container on detach to prevent memory leaks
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

        if (AhidoSdk.isAdsDisabled || activity.isActivityInPiP() || !AhidoConsentManager.canRequestAds(activity)) {
            Log.d("AhidoAds", "Ads are disabled, activity is in PiP mode, or UMP Consent is not gathered. Hiding banner container.")
            container.visibility = android.view.View.GONE
            return
        }
        val adView = AdView(activity)
        adView.adUnitId = adUnitId
        adView.setAdSize(adSize)
        
        // Track ad revenue automatically
        adView.setOnPaidEventListener { adValue ->
            AhidoLogEventManager.logPaidAdImpression(activity, adValue, adUnitId, "Banner")
        }
        
        // Track ad clicks automatically
        adView.adListener = object : com.google.android.gms.ads.AdListener() {
            override fun onAdClicked() {
                AhidoLogEventManager.logClickAdsEvent(adUnitId)
            }
        }
        
        container.addView(adView)
        
        val adRequest = if (collapsibleType != null) {
            val extras = android.os.Bundle().apply {
                putString("collapsible", collapsibleType)
            }
            AdRequest.Builder()
                .addNetworkExtrasBundle(com.google.ads.mediation.admob.AdMobAdapter::class.java, extras)
                .build()
        } else {
            AdRequest.Builder().build()
        }
        adView.loadAd(adRequest)
    }

    /**
     * Loads a Native Ad asynchronously. Checks the pool first.
     * Returns the NativeAd object if successful, null otherwise.
     */
    suspend fun loadNativeAd(context: Context, adUnitId: String): NativeAd? {
        if (AhidoSdk.isAdsDisabled || !AhidoConsentManager.canRequestAds(context)) {
            Log.d("AhidoAds", "Ads are disabled or UMP Consent is not gathered. Skipping loadNativeAd.")
            return null
        }
        
        // Check pool first.
        val cachedAd = AhidoAdPool.getAd(AdType.NATIVE, adUnitId) as? NativeAd
        if (cachedAd != null) {
            Log.d("AhidoAds", "Returning cached Native Ad from pool.")
            return cachedAd
        }

        return suspendCancellableCoroutine { continuation ->
            val adLoader = AdLoader.Builder(context, adUnitId)
                .forNativeAd { nativeAd ->
                    // Track ad revenue automatically
                    nativeAd.setOnPaidEventListener { adValue ->
                        AhidoLogEventManager.logPaidAdImpression(context, adValue, adUnitId, "Native")
                    }
                    
                    if (continuation.isActive) {
                        continuation.resume(nativeAd)
                    } else {
                        // If the load finishes after the coroutine was cancelled (e.g. timeout),
                        // store the ad into the pool for future reuse.
                        AhidoAdPool.putAd(AdType.NATIVE, adUnitId, nativeAd)
                    }
                }
                .withAdListener(object : com.google.android.gms.ads.AdListener() {
                    override fun onAdClicked() {
                        // Track click event automatically
                        AhidoLogEventManager.logClickAdsEvent(adUnitId)
                    }
                    
                    override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                        Log.e("AhidoAds", "Error loading Native Ad: ${loadAdError.message}")
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                })
                .build()
 
            adLoader.loadAd(AdRequest.Builder().build())
        }
    }

    /**
     * Preloads a Native Ad and stores it in the pool.
     */
    fun preloadNativeAd(context: Context, adUnitId: String, onLoaded: ((success: Boolean) -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled || !AhidoConsentManager.canRequestAds(context)) {
            onLoaded?.invoke(false)
            return
        }
        
        // Already preloaded.
        if (AhidoAdPool.hasAd(AdType.NATIVE, adUnitId)) {
            onLoaded?.invoke(true)
            return
        }

        val adLoader = AdLoader.Builder(context, adUnitId)
            .forNativeAd { nativeAd ->
                nativeAd.setOnPaidEventListener { adValue ->
                    AhidoLogEventManager.logPaidAdImpression(context, adValue, adUnitId, "Native")
                }
                AhidoAdPool.putAd(AdType.NATIVE, adUnitId, nativeAd)
                onLoaded?.invoke(true)
            }
            .withAdListener(object : com.google.android.gms.ads.AdListener() {
                override fun onAdClicked() {
                    AhidoLogEventManager.logClickAdsEvent(adUnitId)
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    Log.e("AhidoAds", "Error preloading Native Ad: ${error.message}")
                    onLoaded?.invoke(false)
                }
            })
            .build()
        adLoader.loadAd(AdRequest.Builder().build())
    }

    /**
     * Preloads a Native Ad with a 2-floor priority waterfall.
     */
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

    /**
     * Loads a Native Ad with a 2-floor priority waterfall.
     * Tries high priority first, falls back to low priority if it fails.
     * Returns the loaded NativeAd if successful on either floor, null otherwise.
     */
    suspend fun loadNativeAd2F(context: Context, highAdUnitId: String, lowAdUnitId: String): NativeAd? {
        var nativeAd = loadNativeAd(context, highAdUnitId)
        if (nativeAd == null) {
            Log.d("AhidoAds", "High floor Native Ad failed to load. Fetching low floor...")
            nativeAd = loadNativeAd(context, lowAdUnitId)
        }
        return nativeAd
    }

    /**
     * Loads a Native Ad and immediately displays it in the provided container ViewGroup.
     * Uses the default SDK native ad layout.
     *
     * @param context Android context.
     * @param adUnitId The Ad Unit ID.
     * @param container The container ViewGroup where the ad will be placed.
     * @param onComplete Callback executed with the loading result (true if success, false if failed).
     */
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
            // activity == null → container is hosted by a non-Activity context (e.g. Application);
            // proceed normally since there is no lifecycle to check.
            if (activity == null || activity.isActivityAlive()) {
                if (nativeAd != null) {
                    attachInlineNativeAd(context, container, nativeAd, activity)
                    onComplete?.invoke(true)
                } else {
                    onComplete?.invoke(false)
                }
            } else {
                // Activity was destroyed while the ad was loading — destroy ad to avoid leaks.
                nativeAd?.destroy()
                onComplete?.invoke(false)
            }
        }
    }

    /**
     * Loads a Native Ad with a 2-floor waterfall and immediately displays it in the provided container ViewGroup.
     * Uses the default SDK native ad layout.
     *
     * @param context Android context.
     * @param highAdUnitId High priority Ad Unit ID.
     * @param lowAdUnitId Low priority Ad Unit ID.
     * @param container The container ViewGroup where the ad will be placed.
     * @param onComplete Callback executed with the loading result.
     */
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
            // activity == null → container is hosted by a non-Activity context (e.g. Application);
            // proceed normally since there is no lifecycle to check.
            if (activity == null || activity.isActivityAlive()) {
                if (nativeAd != null) {
                    attachInlineNativeAd(context, container, nativeAd, activity)
                    onComplete?.invoke(true)
                } else {
                    onComplete?.invoke(false)
                }
            } else {
                // Activity was destroyed while the ad was loading — destroy ad to avoid leaks.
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
        // Destroy any previously attached NativeAd or AdView in this container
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

    /**
     * Inflates the SDK's default Native AdView using View Binding.
     */
    fun inflateDefaultNativeAdView(context: Context): NativeAdView {
        val binding = AhidoDefaultNativeAdBinding.inflate(LayoutInflater.from(context))
        val adView = binding.root
        
        // Register layout views to the Google NativeAdView wrapper
        adView.headlineView = binding.adHeadline
        adView.bodyView = binding.adBody
        adView.callToActionView = binding.adCallToAction
        adView.iconView = binding.adAppIcon
        adView.mediaView = binding.adMedia
        
        return adView
    }

    /**
     * Populates native ad details into a NativeAdView.
     * Safely checks for mapped views to support both View Binding structures and custom XMLs.
     */
    fun populateNativeAdView(nativeAd: NativeAd, adView: NativeAdView) {
        // Map elements safely, supporting both pre-bound View Binding references and custom lookups
        adView.headlineView = adView.findViewById(R.id.ad_headline) ?: adView.headlineView
        adView.bodyView = adView.findViewById(R.id.ad_body) ?: adView.bodyView
        adView.callToActionView = adView.findViewById(R.id.ad_call_to_action) ?: adView.callToActionView
        adView.iconView = adView.findViewById(R.id.ad_app_icon) ?: adView.iconView
        adView.mediaView = adView.findViewById(R.id.ad_media) ?: adView.mediaView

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

        adView.setNativeAd(nativeAd)
    }

    private fun createLoadingDialog(activity: Activity, config: AhidoLoadingDialogConfig): android.app.Dialog {
        return buildLoadingDialog(activity, config)
    }

    data class Config(
        val testDeviceIds: List<String> = emptyList(),
        /**
         * Minimum elapsed time (in ms) between two full-screen ads (Interstitial OR App Open).
         * Within this window, further full-screen show requests are silently skipped and their
         * `onAdDismissed` callback fires immediately so the user can proceed.
         *
         * Rewarded ads are NOT subject to this cooldown because they are user-initiated and the
         * user expects the reward.
         *
         * Default: 30 seconds. Set to 0 to disable cooldown.
         */
        val fullScreenAdCooldownMs: Long = 30_000L
    )
}

/**
 * Context extension to safely unwrap and find the host Activity.
 */
fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Safely check if the activity is in Picture-in-Picture mode, supporting SDKs back to API 21.
 */
fun Activity.isActivityInPiP(): Boolean {
    return android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N && this.isInPictureInPictureMode
}

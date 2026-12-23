package com.ahido.sdk.ads

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.R
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AhidoNativeAdView : FrameLayout {

    private var layoutResId: Int = R.layout.ahido_default_native_ad
    val googleNativeAdView: NativeAdView

    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0
    ) : super(context, attrs, defStyleAttr) {
        attrs?.let {
            val typedArray = context.obtainStyledAttributes(it, R.styleable.AhidoNativeAdView, 0, 0)
            try {
                layoutResId = typedArray.getResourceId(
                    R.styleable.AhidoNativeAdView_layout_native,
                    R.layout.ahido_default_native_ad
                )
            } finally {
                typedArray.recycle()
            }
        }
        googleNativeAdView = inflateAndSetupView()
    }

    constructor(context: Context, layoutResId: Int) : super(context) {
        this.layoutResId = layoutResId
        googleNativeAdView = inflateAndSetupView()
    }

    private fun inflateAndSetupView(): NativeAdView {
        if (AhidoSdk.isAdsDisabled) {
            this.visibility = GONE
        }
        val inflatedView = LayoutInflater.from(context).inflate(layoutResId, this, false)
        val adView: NativeAdView
        if (inflatedView is NativeAdView) {
            adView = inflatedView
            if (adView.layoutParams == null) {
                adView.layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT
                )
            }
            addView(adView)
        } else {
            adView = NativeAdView(context).apply {
                layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT
                )
                addView(inflatedView)
            }
            addView(adView)
        }
        return adView
    }

    private var isAdLoaded = false
    private var isPiPHidden = false
    private var currentNativeAd: NativeAd? = null
    // True when loaded via loadAndShowAd* (SDK destroys on detach); false for external setNativeAd().
    private var ownsCurrentAd = false

    /** Binds an externally managed NativeAd; caller retains destroy() ownership. */
    fun setNativeAd(nativeAd: NativeAd) {
        bindNativeAd(nativeAd, owned = false)
    }

    internal fun bindNativeAd(nativeAd: NativeAd, owned: Boolean) {
        if (AhidoSdk.isAdsDisabled) {
            this.visibility = GONE
            isAdLoaded = false
            if (ownsCurrentAd) currentNativeAd?.destroy()
            currentNativeAd = null
            ownsCurrentAd = false
            return
        }

        if (currentNativeAd != nativeAd && ownsCurrentAd) {
            currentNativeAd?.destroy()
        }
        currentNativeAd = nativeAd
        ownsCurrentAd = owned
        isAdLoaded = true

        val activity = context.findActivity()
        if (activity != null && activity.isActivityInPiP()) {
            this.visibility = GONE
            isPiPHidden = true
        } else {
            this.visibility = VISIBLE
            isPiPHidden = false
        }
        AhidoSdk.ads.populateNativeAdView(nativeAd, googleNativeAdView)
    }

    fun onPiPModeChanged(isInPiP: Boolean) {
        if (isInPiP) {
            if (visibility == VISIBLE) {
                visibility = GONE
                isPiPHidden = true
            }
        } else {
            if (isPiPHidden) {
                if (!AhidoSdk.isAdsDisabled && isAdLoaded) {
                    visibility = VISIBLE
                }
                isPiPHidden = false
            }
        }
    }

    fun loadAndShowAd(adUnitId: String, onComplete: ((success: Boolean) -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled) {
            this.visibility = GONE
            onComplete?.invoke(false)
            return
        }
        val scope = context.getLifecycleScope()
        scope.launch {
            val nativeAd = AhidoSdk.ads.loadNativeAd(context, adUnitId)
            val activity = context.findActivity()
            if (activity == null || activity.isActivityAlive()) {
                if (nativeAd != null) {
                    bindNativeAd(nativeAd, owned = true)
                    onComplete?.invoke(true)
                } else {
                    onComplete?.invoke(false)
                }
            }
        }
    }

    fun loadAndShowAd2F(highAdUnitId: String, lowAdUnitId: String, onComplete: ((success: Boolean) -> Unit)? = null) {
        if (AhidoSdk.isAdsDisabled) {
            this.visibility = GONE
            onComplete?.invoke(false)
            return
        }
        val scope = context.getLifecycleScope()
        scope.launch {
            val nativeAd = AhidoSdk.ads.loadNativeAd2F(context, highAdUnitId, lowAdUnitId)
            val activity = context.findActivity()
            if (activity == null || activity.isActivityAlive()) {
                if (nativeAd != null) {
                    bindNativeAd(nativeAd, owned = true)
                    onComplete?.invoke(true)
                } else {
                    onComplete?.invoke(false)
                }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isInEditMode) {
            AhidoSdk.ads.registerNativeAdView(this)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (!isInEditMode) {
            AhidoSdk.ads.unregisterNativeAdView(this)
        }
        if (ownsCurrentAd) {
            currentNativeAd?.destroy()
        }
        currentNativeAd = null
        ownsCurrentAd = false
        isAdLoaded = false
    }
}

fun Activity.isActivityAlive(): Boolean {
    return !this.isFinishing && !this.isDestroyed
}

internal val ahidoFallbackScope: CoroutineScope by lazy {
    CoroutineScope(Dispatchers.Main + SupervisorJob())
}

fun Context.getLifecycleScope(): CoroutineScope {
    val activity = this.findActivity()
    if (activity is androidx.lifecycle.LifecycleOwner) {
        return activity.lifecycleScope
    }
    return ahidoFallbackScope
}

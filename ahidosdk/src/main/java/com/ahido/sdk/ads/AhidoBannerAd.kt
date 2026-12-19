package com.ahido.sdk.ads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.event.AhidoLogEventManager

@Composable
fun AhidoBannerAd(
    adUnitId: String,
    modifier: Modifier = Modifier,
    adSize: AdSize = AdSize.BANNER,
    collapsibleType: String? = null
) {
    val context = LocalContext.current
    val adsDisabled by AhidoSdk.isAdsDisabledFlow.collectAsState()
    if (adsDisabled || !AhidoConsentManager.canRequestAds(context)) {
        return
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            AdView(ctx).apply {
                setAdSize(adSize)
                setAdUnitId(adUnitId)
                setOnPaidEventListener { adValue ->
                    AhidoLogEventManager.logPaidAdImpression(ctx, adValue, adUnitId, "Banner", responseInfo)
                }
                adListener = object : com.google.android.gms.ads.AdListener() {
                    override fun onAdClicked() {
                        AhidoLogEventManager.logClickAdsEvent(adUnitId)
                    }
                }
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
                loadAd(adRequest)
            }
        },
        onRelease = { adView ->
            adView.destroy()
        }
    )
}

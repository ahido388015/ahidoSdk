package com.ahido.sdk.ads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.mediation.admob.AdMobAdapter
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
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
    val adsReady by AhidoSdk.mobileAdsReady.collectAsState()
    if (adsDisabled || !adsReady || !AhidoConsentManager.canRequestAds(context)) {
        return
    }

    key(adUnitId, adSize, collapsibleType) {
        BannerView(adUnitId, modifier, adSize, collapsibleType)
    }
}

@Composable
private fun BannerView(adUnitId: String, modifier: Modifier, adSize: AdSize, collapsibleType: String?) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            AdView(ctx).apply {
                val requestBuilder = BannerAdRequest.Builder(adUnitId, adSize)
                if (collapsibleType != null) {
                    val extras = android.os.Bundle().apply {
                        putString("collapsible", collapsibleType)
                    }
                    requestBuilder.putAdSourceExtrasBundle(AdMobAdapter::class.java, extras)
                }
                loadAd(
                    requestBuilder.build(),
                    object : AdLoadCallback<BannerAd> {
                        override fun onAdLoaded(ad: BannerAd) {
                            AhidoSdk.ads.reporter.record(adUnitId, "Banner", ad.getResponseInfo())
                            ad.adEventCallback = object : BannerAdEventCallback {
                                override fun onAdPaid(value: AdValue) {
                                    AhidoLogEventManager.logPaidAdImpression(
                                        ctx, value, adUnitId, "Banner", ad.getResponseInfo()
                                    )
                                }

                                override fun onAdClicked() {
                                    AhidoLogEventManager.logClickAdsEvent(adUnitId)
                                }
                            }
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            AhidoSdk.ads.reporter.failed(adUnitId, "Banner", adError)
                            android.util.Log.e("AhidoBannerAd", "Error loading Banner: ${adError.message}")
                        }
                    }
                )
            }
        },
        onRelease = { adView ->
            adView.destroy()
        }
    )
}

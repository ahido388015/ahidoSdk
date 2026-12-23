package com.ahido.sdk.ads

import androidx.annotation.LayoutRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.ahido.sdk.R

@Composable
fun AhidoNativeAd(
    nativeAd: NativeAd,
    modifier: Modifier = Modifier,
    @LayoutRes layoutResId: Int? = null
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            val resId = layoutResId ?: R.layout.ahido_default_native_ad
            AhidoNativeAdView(context, resId)
        },
        update = { adView ->
            adView.setNativeAd(nativeAd)
        }
    )
}

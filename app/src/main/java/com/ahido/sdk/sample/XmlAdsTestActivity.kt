package com.ahido.sdk.sample

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.sample.databinding.ActivityXmlAdsTestBinding
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize

class XmlAdsTestActivity : AppCompatActivity() {

    private lateinit var binding: ActivityXmlAdsTestBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityXmlAdsTestBinding.inflate(layoutInflater)
        setContentView(binding.root)

        AhidoSdk.ads.showBanner(
            activity = this,
            container = binding.bannerContainer,
            adUnitId = TestAdIds.BANNER,
            adSize = AdSize.BANNER
        )

        binding.nativeAdView.loadAndShowAd(TestAdIds.NATIVE)

        AhidoSdk.ads.loadAndShowNativeAd(
            context = this,
            adUnitId = TestAdIds.NATIVE,
            container = binding.inlineNativeContainer
        )

        binding.btnShowSqueezeback.setOnClickListener {
            AhidoSdk.ads.squeezeback.loadAndShow(
                activity = this,
                adUnitId = TestAdIds.SQUEEZEBACK,
                fallbackBackgroundColor = android.graphics.Color.BLACK
            )
        }

        binding.btnHideSqueezeback.setOnClickListener {
            AhidoSdk.ads.squeezeback.hide()
        }
    }
}

package com.ahido.sdk.sample

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.sample.databinding.ActivityXmlAdsTestBinding
import com.google.android.gms.ads.AdSize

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
    }
}

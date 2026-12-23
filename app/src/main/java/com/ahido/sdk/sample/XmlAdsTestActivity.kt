package com.ahido.sdk.sample

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.sample.databinding.ActivityXmlAdsTestBinding
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize

class XmlAdsTestActivity : AppCompatActivity() {

    private lateinit var binding: ActivityXmlAdsTestBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityXmlAdsTestBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.root.clipToPadding = false
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            windowInsets
        }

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

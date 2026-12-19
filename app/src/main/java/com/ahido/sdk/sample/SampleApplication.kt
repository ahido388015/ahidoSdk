package com.ahido.sdk.sample

import android.app.Application
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.ads.AhidoAds
import com.ahido.sdk.billing.AhidoBilling
import com.ahido.sdk.tracking.AhidoTracker

class SampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        AhidoSdk.init(
            this,
            AhidoSdk.SdkConfig(
                isDebug = true,
                enableAds = true,
                adConfig = AhidoAds.Config(
                    fullScreenAdCooldownMs = 0L
                ),
                trackingConfig = AhidoTracker.Config(
                    enableFirebase = false
                ),
                billingConfig = AhidoBilling.Config(
                    enableBilling = false
                )
            )
        )

        AhidoSdk.ads.appOpen.start(
            application = this,
            adUnitId = TestAdIds.APP_OPEN,
            skipFirstLaunch = true
        )
    }
}

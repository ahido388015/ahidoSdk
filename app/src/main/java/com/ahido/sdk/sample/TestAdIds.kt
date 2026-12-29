package com.ahido.sdk.sample

import com.ahido.sdk.ads.MediationPlacement

object TestAdIds {
    // Set this only with mapped units and test mode enabled for every partner.
    // Google demo IDs cannot exercise third-party mediation.
    val mediatedInterstitial: MediationPlacement? = null

    const val BANNER = "ca-app-pub-3940256099942544/6300978111"
    const val BANNER_COLLAPSIBLE = "ca-app-pub-3940256099942544/2014213617"
    const val INTERSTITIAL = "ca-app-pub-3940256099942544/1033173712"
    const val REWARDED = "ca-app-pub-3940256099942544/5224354917"
    const val NATIVE = "ca-app-pub-3940256099942544/2247696110"
    const val APP_OPEN = "ca-app-pub-3940256099942544/9257395921"
    const val SQUEEZEBACK = "ca-app-pub-3940256099942544/9983381271"
}

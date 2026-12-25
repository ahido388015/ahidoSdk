package com.ahido.sdk.ads

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Consent and billing can change independently while Mobile Ads starts. */
internal class MobileAdsStartup(
    private val canRequestAds: () -> Boolean,
    private val isInitialized: () -> Boolean,
    private val initialize: () -> Unit,
    private val onReady: () -> Unit
) {
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private var initializing = false

    @Synchronized
    fun refresh() {
        if (!canRequestAds()) {
            _ready.value = false
            return
        }
        if (initializing || _ready.value) return
        if (isInitialized()) {
            _ready.value = true
            onReady()
        } else {
            initializing = true
            initialize()
        }
    }

    @Synchronized
    fun finished() {
        initializing = false
        // A failed attempt can be retried on the next consent or billing update.
        if (isInitialized()) refresh()
    }
}

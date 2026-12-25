package com.ahido.sdk.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileAdsStartupTest {
    private var adsDisabled = true
    private var consentGranted = false
    private var initialized = false
    private var starts = 0
    private var preloads = 0
    private val startup = MobileAdsStartup(
        canRequestAds = { !adsDisabled && consentGranted },
        isInitialized = { initialized },
        initialize = { starts++ },
        onReady = { preloads++ }
    )

    @Test
    fun expiredRemoveAdsStartsAdsAfterConsent() {
        consentGranted = true
        startup.refresh()
        assertEquals(0, starts)
        adsDisabled = false
        startup.refresh()
        startup.refresh()
        assertEquals(1, starts)
        assertFalse(startup.ready.value)
        initialized = true
        startup.finished()
        startup.refresh()
        assertTrue(startup.ready.value)
        assertEquals(1, preloads)
    }

    @Test
    fun billingFinishingFirstWaitsForConsent() {
        adsDisabled = false
        startup.refresh()
        assertEquals(0, starts)
        consentGranted = true
        startup.refresh()
        assertEquals(1, starts)
    }

    @Test
    fun disablingDuringInitializationPreventsPreloadUntilReenabled() {
        adsDisabled = false
        consentGranted = true
        startup.refresh()
        adsDisabled = true
        startup.refresh()
        initialized = true
        startup.finished()
        assertFalse(startup.ready.value)
        assertEquals(0, preloads)
        adsDisabled = false
        startup.refresh()
        assertTrue(startup.ready.value)
        assertEquals(1, starts)
        assertEquals(1, preloads)
    }

    @Test
    fun failedInitializationAllowsALaterRetry() {
        adsDisabled = false
        consentGranted = true
        startup.refresh()
        startup.finished()
        assertFalse(startup.ready.value)
        assertEquals(1, starts)
        startup.refresh()
        assertEquals(2, starts)
    }
}

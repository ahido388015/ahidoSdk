package com.ahido.sdk.ads

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class MediationTest {
    @After fun clearPool() = AhidoAdPool.clearAll()

    @Test fun eachModeSelectsItsOwnAdMobUnit() {
        val placement = MediationPlacement(bidding = "bid", waterfall = "wf", hybrid = "both")
        assertEquals("bid", placement.adUnitId(MediationMode.BIDDING))
        assertEquals("wf", placement.adUnitId(MediationMode.WATERFALL))
        assertEquals("both", placement.adUnitId(MediationMode.HYBRID))
    }

    @Test fun missingModeDoesNotSilentlySendAnotherRequest() {
        val placement = MediationPlacement(hybrid = "both")
        assertThrows(IllegalArgumentException::class.java) {
            placement.adUnitId(MediationMode.BIDDING)
        }
    }

    @Test fun rejectsAmbiguousOrEmptyConfiguration() {
        assertThrows(IllegalArgumentException::class.java) { MediationPlacement() }
        assertThrows(IllegalArgumentException::class.java) { MediationPlacement(waterfall = " ") }
        assertThrows(IllegalArgumentException::class.java) {
            MediationPlacement(bidding = "same", hybrid = "same")
        }
    }

    @Test fun cacheMissDoesNotConsumeAnotherGroupAndPreservesFifo() {
        val first = Any()
        val second = Any()
        val other = Any()
        for (type in listOf(AdType.REWARDED, AdType.INTERSTITIAL, AdType.NATIVE, AdType.APP_OPEN)) {
            AhidoAdPool.putAd(type, "waterfall", other)
            AhidoAdPool.putAd(type, "hybrid", first)
            AhidoAdPool.putAd(type, "hybrid", second)
            assertNull(AhidoAdPool.getAd(type, "bidding"))
            assertSame(first, AhidoAdPool.getAd(type, "hybrid"))
            assertSame(second, AhidoAdPool.getAd(type, "hybrid"))
            assertNull(AhidoAdPool.getAd(type, "hybrid"))
            assertSame(other, AhidoAdPool.getAd(type, "waterfall"))
        }
    }
}

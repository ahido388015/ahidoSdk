package com.ahido.sdk.ads

import android.os.Handler
import android.os.Looper
import com.google.android.libraries.ads.mobile.sdk.common.ExperimentalApi
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.squeezeback.SqueezebackAd
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

enum class AdType {
    INTERSTITIAL,
    REWARDED,
    APP_OPEN,
    NATIVE,
    SQUEEZEBACK
}

data class CachedAd(
    val adUnitId: String,
    val adObject: Any,
    val loadedTimeMs: Long
)

/** Thread-safe preloaded ad cache with 4-hour AdMob expiration and FIFO fallback. */
object AhidoAdPool {
    private const val AD_EXPIRATION_TIME_MS = 4 * 60 * 60 * 1000L
    private val pools = ConcurrentHashMap<AdType, MutableList<CachedAd>>()

    fun putAd(adType: AdType, adUnitId: String, adObject: Any) {
        val cachedAd = CachedAd(adUnitId, adObject, System.currentTimeMillis())
        val pool = pools.getOrPut(adType) {
            Collections.synchronizedList(mutableListOf())
        }
        pool.add(cachedAd)
    }

    fun getAd(adType: AdType, targetAdUnitId: String): Any? {
        val pool = pools[adType] ?: return null
        pruneExpiredAds(pool)
        if (pool.isEmpty()) return null

        synchronized(pool) {
            val exactMatch = pool.firstOrNull { it.adUnitId == targetAdUnitId }
            if (exactMatch != null) {
                pool.remove(exactMatch)
                return exactMatch.adObject
            }
            if (pool.isNotEmpty()) {
                return pool.removeAt(0).adObject
            }
        }
        return null
    }

    fun hasAd(adType: AdType, targetAdUnitId: String): Boolean {
        val pool = pools[adType] ?: return false
        pruneExpiredAds(pool)
        synchronized(pool) {
            return pool.any { it.adUnitId == targetAdUnitId }
        }
    }

    fun hasAdOfAnyId(adType: AdType): Boolean {
        val pool = pools[adType] ?: return false
        pruneExpiredAds(pool)
        synchronized(pool) {
            return pool.isNotEmpty()
        }
    }

    fun getAnyAd(adType: AdType): Any? {
        val pool = pools[adType] ?: return null
        pruneExpiredAds(pool)
        synchronized(pool) {
            if (pool.isNotEmpty()) {
                return pool.removeAt(0).adObject
            }
        }
        return null
    }

    private fun pruneExpiredAds(pool: MutableList<CachedAd>) {
        val now = System.currentTimeMillis()
        val expired = mutableListOf<CachedAd>()
        synchronized(pool) {
            val iterator = pool.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                if (now - item.loadedTimeMs > AD_EXPIRATION_TIME_MS) {
                    expired.add(item)
                    iterator.remove()
                }
            }
        }
        expired.forEach { destroyIfNativeAd(it.adObject) }
    }

    fun clearAll() {
        val toDestroy = mutableListOf<Any>()
        for (pool in pools.values) {
            synchronized(pool) {
                pool.forEach { toDestroy.add(it.adObject) }
                pool.clear()
            }
        }
        pools.clear()
        toDestroy.forEach { destroyIfNativeAd(it) }
    }

    @OptIn(ExperimentalApi::class)
    private fun destroyIfNativeAd(adObject: Any) {
        when (adObject) {
            is NativeAd -> runDestroyOnMain { adObject.destroy() }
            is SqueezebackAd -> runDestroyOnMain {
                adObject.hide()
                adObject.destroy()
            }
        }
    }

    private fun runDestroyOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            Handler(Looper.getMainLooper()).post(action)
        }
    }
}

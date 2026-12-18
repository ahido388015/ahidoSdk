# ahidoSdk - compose với cả xml all in one

[![](https://jitpack.io/v/ahido388015/ahidoSdk.svg)](https://jitpack.io/#ahido388015/ahidoSdk)

`ahidoAds` is an all-in-one Android SDK that wraps **AdMob Ads**, **UMP GDPR Consent**, **Google Play Billing**, and **Analytics/Attribution** (Firebase, AppsFlyer, Facebook, Adjust) into a single, easy-to-use Kotlin API.

## Table of Contents
- [Requirements](#requirements)
- [Installation](#installation)
- [1. Initialize the SDK](#1-initialize-the-sdk)
- [2. GDPR / UMP Consent](#2-gdpr--ump-consent)
- [3. Ads](#3-ads)
  - [Banner Ads (XML & Compose)](#banner-ads-xml--compose)
  - [Interstitial Ads (1-Floor & 2-Floor)](#interstitial-ads-1-floor--2-floor)
  - [Rewarded Ads (1-Floor & 2-Floor)](#rewarded-ads-1-floor--2-floor)
  - [App Open Ads (Auto & Splash)](#app-open-ads-auto--splash)
  - [Native Ads (XML, Container & Compose)](#native-ads-xml-container--compose)
  - [Custom Loading Dialog & Cooldown](#custom-loading-dialog--cooldown)
- [4. Google Play Billing (INAPP & Subscriptions)](#4-google-play-billing-inapp--subscriptions)
- [5. Tracking & Automatic Ad Revenue](#5-tracking--automatic-ad-revenue)
- [6. Remove Ads & Lifecycle Cleanup](#6-remove-ads--lifecycle-cleanup)

---

## Requirements

- **minSdk:** 28
- **compileSdk:** 36
- **Java:** 17
- **Kotlin:** 1.9+

---

## Installation

### 1. Add JitPack repository
In your root `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

### 2. Add dependency
In your `app/build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.ahido388015.ahidoSdk:ahidosdk:1.0.0")
}
```

### 3. Add AdMob App ID in `AndroidManifest.xml`
```xml
<application ...>
    <meta-data
        android:name="com.google.android.gms.ads.APPLICATION_ID"
        android:value="ca-app-pub-3940256099942544~3347511713" />
</application>
```

> If you use **Firebase Analytics**, place your `google-services.json` in `app/`.  
> If you use **Facebook Analytics**, add `com.facebook.sdk.ApplicationId` and `com.facebook.sdk.ClientToken` metadata to `AndroidManifest.xml`.

---

## 1. Initialize the SDK

Call `AhidoSdk.init(...)` once in your `Application.onCreate()`:

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()

        val config = AhidoSdk.SdkConfig(
            isDebug = BuildConfig.DEBUG,
            enableAds = true,
            adConfig = AhidoAds.Config(
                testDeviceIds = listOf("YOUR_TEST_DEVICE_ID"),
                fullScreenAdCooldownMs = 30_000L // 30s between Interstitial/App Open ads (0 to disable)
            ),
            trackingConfig = AhidoTracker.Config(
                enableFirebase = true,
                appsFlyerDevKey = null, // Set your AppsFlyer Dev Key to enable
                enableFacebook = false, // Set true to enable Facebook AppEvents
                adjustAppToken = null,  // Set your Adjust App Token to enable
                adjustSandbox = BuildConfig.DEBUG,
                adjustEventTokens = mapOf(
                    "purchase" to "abc123"
                )
            ),
            billingConfig = AhidoBilling.Config(
                enableBilling = true,
                removeAdsProductIds = listOf("remove_ads_lifetime", "pro_monthly")
            )
        )

        AhidoSdk.init(this, config)
    }
}
```

> Picture-in-Picture (PiP) handling is registered automatically on `Application` — active Banner and Native ads hide while in PiP and restore when exiting PiP.

---

## 2. GDPR / UMP Consent

Google Mobile Ads only initializes after UMP consent allows requesting ads (`canRequestAds() == true`). Call `gatherConsent(...)` in your launcher Activity's `onCreate`:

```kotlin
AhidoSdk.consent.gatherConsent(
    activity = this,
    testDeviceHashedIds = if (BuildConfig.DEBUG) listOf("HASHED_DEVICE_ID") else emptyList(),
    forceEeaForTesting = BuildConfig.DEBUG
) { error ->
    if (error != null) {
        Log.e("Consent", "Consent error: ${error.message}")
    }
    // Safe to preload/show ads here if AhidoSdk.consent.canRequestAds(this) is true
}
```

For a **"Privacy Settings"** button in your app settings:

```kotlin
if (AhidoSdk.consent.isPrivacyOptionsRequired(this)) {
    privacyButton.isVisible = true
    privacyButton.setOnClickListener {
        AhidoSdk.consent.showPrivacyOptionsForm(this) { error ->
            // Handle completion
        }
    }
}
```

---

## 3. Ads

All loaded ads are cached in the thread-safe `AhidoAdPool` (4-hour expiration, FIFO fallback). Every ad format automatically tracks clicks and paid revenue impressions.

### Banner Ads (XML & Compose)

**XML / ViewGroup:**
```kotlin
AhidoSdk.ads.showBanner(
    activity = this,
    container = binding.bannerContainer,
    adUnitId = "ca-app-pub-3940256099942544/6300978111",
    adSize = AdSize.BANNER,
    collapsibleType = null // Use "top" or "bottom" for collapsible banners
)
```

**Jetpack Compose:**
```kotlin
AhidoBannerAd(
    adUnitId = "ca-app-pub-3940256099942544/6300978111",
    modifier = Modifier.fillMaxWidth(),
    adSize = AdSize.BANNER,
    collapsibleType = null
)
```

---

### Interstitial Ads (1-Floor & 2-Floor)

**Option A — Load & Show in one call (shows loading dialog only if not already cached):**
```kotlin
// Single Ad Unit
AhidoSdk.ads.loadAndShowInterstitial(
    activity = this,
    adUnitId = "ca-app-pub-3940256099942544/1033173712",
    timeoutMs = 10_000L
) {
    // Navigate to next screen
}

// 2-Floor Waterfall (High -> Low)
AhidoSdk.ads.loadAndShowInterstitial2F(
    activity = this,
    highAdUnitId = "HIGH_FLOOR_INTER_ID",
    lowAdUnitId = "LOW_FLOOR_INTER_ID",
    timeoutMs = 10_000L
) {
    // Navigate to next screen
}
```

**Option B — Preload in background, then show instantly:**
```kotlin
lifecycleScope.launch {
    AhidoSdk.ads.loadInterstitial2F(this@MainActivity, highId, lowId)
}

// Later:
AhidoSdk.ads.showInterstitial2F(this, highId, lowId) {
    // Ad dismissed or skipped
}
```

---

### Rewarded Ads (1-Floor & 2-Floor)

Rewarded ads are **not** restricted by the full-screen cooldown because they are user-initiated.

```kotlin
// Single Ad Unit (Load & Show)
AhidoSdk.ads.loadAndShowRewarded(
    activity = this,
    adUnitId = "ca-app-pub-3940256099942544/5224354917",
    onUserEarnedReward = { amount, type ->
        // Grant user reward
    },
    timeoutMs = 10_000L
) {
    // Ad dismissed or failed
}

// 2-Floor Waterfall (Load & Show)
AhidoSdk.ads.loadAndShowRewarded2F(
    activity = this,
    highAdUnitId = "HIGH_FLOOR_REWARD_ID",
    lowAdUnitId = "LOW_FLOOR_REWARD_ID",
    onUserEarnedReward = { amount, type ->
        // Grant user reward
    },
    timeoutMs = 10_000L
) {
    // Ad dismissed or failed
}
```

You can also preload with `loadRewarded(...)` / `loadRewarded2F(...)` and display with `showRewarded(...)` / `showRewarded2F(...)`.

---

### App Open Ads (Auto & Splash)

**Auto-managed on app foreground (call in `Application.onCreate()` after `AhidoSdk.init`):**
```kotlin
AhidoSdk.ads.appOpen.start(
    application = this,
    adUnitId = "ca-app-pub-3940256099942544/9257395921",
    skipFirstLaunch = true,
    blockedActivities = setOf(SplashActivity::class.java, PaywallActivity::class.java)
)
```

Useful helpers:
- `AhidoSdk.ads.appOpen.disableNextShow()` — skip the next foreground show once.
- `AhidoSdk.ads.appOpen.addBlockedActivity(...)` / `removeBlockedActivity(...)` — update blocklist at runtime.
- `AhidoSdk.ads.appOpen.stop()` — stop listening.

**Manual / Splash Screen flow (with timeout):**
```kotlin
AhidoSdk.ads.loadAndShowAppOpen(
    activity = this,
    adUnitId = "ca-app-pub-3940256099942544/9257395921",
    timeoutMs = 5_000L
) {
    startActivity(Intent(this, MainActivity::class.java))
    finish()
}
```

---

### Native Ads (XML, Container & Compose)

**Option A — `AhidoNativeAdView` in XML (supports custom layout via `app:layout_native`):**
```xml
<com.ahido.sdk.ads.AhidoNativeAdView
    android:id="@+id/nativeAdView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:layout_native="@layout/my_custom_native_layout" />
```

```kotlin
binding.nativeAdView.loadAndShowAd("ca-app-pub-3940256099942544/2247696110")
// Or 2-floor:
binding.nativeAdView.loadAndShowAd2F(highNativeId, lowNativeId)
```

> In your custom native XML, use the standard view IDs: `@id/ad_headline`, `@id/ad_body`, `@id/ad_call_to_action`, `@id/ad_app_icon`, `@id/ad_media`.

**Option B — Inflate default layout into any `ViewGroup`:**
```kotlin
AhidoSdk.ads.loadAndShowNativeAd(this, nativeAdUnitId, binding.adContainer)
// Or 2-floor:
AhidoSdk.ads.loadAndShowNativeAd2F(this, highNativeId, lowNativeId, binding.adContainer)
```

**Option C — Preload & Jetpack Compose:**
```kotlin
// Preload ahead of time (optional)
AhidoSdk.ads.preloadNativeAd2F(context, highNativeId, lowNativeId)

// Load and display in Compose
var nativeAd by remember { mutableStateOf<NativeAd?>(null) }
LaunchedEffect(Unit) {
    nativeAd = AhidoSdk.ads.loadNativeAd(context, nativeAdUnitId)
}
DisposableEffect(nativeAd) {
    onDispose { nativeAd?.destroy() }
}
nativeAd?.let { ad ->
    AhidoNativeAd(nativeAd = ad, layoutResId = R.layout.my_custom_native_layout)
}
```

---

### Custom Loading Dialog & Cooldown

Customize the loading overlay shown by `loadAndShow*` APIs:

```kotlin
val dialogConfig = AhidoLoadingDialogConfig(
    backgroundColor = Color.WHITE,
    progressColor = Color.parseColor("#FFC107"),
    textColor = Color.BLACK,
    text = "Loading ad...",
    // Or override completely:
    // customLayoutResId = R.layout.custom_ad_loading
    // customDialog = { activity -> MyCustomDialog(activity) }
)

AhidoSdk.ads.loadAndShowInterstitial(this, adUnitId, loadingConfig = dialogConfig) {
    // Done
}
```

Control the shared Interstitial + App Open cooldown at runtime:
```kotlin
AhidoSdk.ads.setFullScreenAdCooldownMs(45_000L) // 45s
AhidoSdk.ads.resetFullScreenAdCooldown()        // Allow next ad immediately
```

---

## 4. Google Play Billing (INAPP & Subscriptions)

`AhidoBilling` connects automatically with exponential backoff, acknowledges purchases automatically, and syncs `AhidoSdk.isAdsDisabled` against `Config.removeAdsProductIds` on both purchase and restore (including re-enabling ads if a subscription expires or is refunded).

### 1. Observe purchase events
```kotlin
lifecycleScope.launch {
    AhidoSdk.billing.purchaseEvents.collect { result ->
        when (result) {
            is AhidoBilling.PurchaseResult.Success -> {
                // Purchase acknowledged. If product is in removeAdsProductIds, ads are already disabled.
            }
            is AhidoBilling.PurchaseResult.Cancelled -> { /* User cancelled */ }
            is AhidoBilling.PurchaseResult.Error -> {
                Log.e("Billing", "Error ${result.code}: ${result.message}")
            }
        }
    }
}
```

### 2. Query products & launch purchase flow
```kotlin
lifecycleScope.launch {
    // One-time product (INAPP)
    val inAppProducts = AhidoSdk.billing.queryProductDetails(
        productIds = listOf("remove_ads_lifetime"),
        productType = BillingClient.ProductType.INAPP
    )
    inAppProducts?.firstOrNull()?.let { product ->
        AhidoSdk.billing.launchPurchaseFlow(this@MainActivity, product)
    }

    // Subscription (SUBS) — automatically picks the first offerToken if omitted
    val subsProducts = AhidoSdk.billing.queryProductDetails(
        productIds = listOf("pro_monthly"),
        productType = BillingClient.ProductType.SUBS
    )
    subsProducts?.firstOrNull()?.let { sub ->
        val offerToken = sub.subscriptionOfferDetails?.firstOrNull()?.offerToken
        AhidoSdk.billing.launchPurchaseFlow(this@MainActivity, sub, offerToken)
    }
}
```

### 3. Restore or query active purchases
```kotlin
AhidoSdk.billing.restorePurchases()

// Or inspect active purchases directly:
lifecycleScope.launch {
    val active = AhidoSdk.billing.queryActivePurchases()
}
```

---

## 5. Tracking & Automatic Ad Revenue

### Custom events
```kotlin
val params = Bundle().apply {
    putString("level", "5")
    putDouble("value", 4.99)
    putString("currency", "USD")
}

// Send to all enabled platforms (Firebase, AppsFlyer, Facebook, Adjust)
AhidoSdk.tracker.logEvent("purchase", params)

// Or target a specific platform
AhidoSdk.tracker.logFirebaseEvent("level_complete", params)
AhidoSdk.tracker.logAppsFlyerEvent("af_level_achieved", params)
AhidoSdk.tracker.logFacebookEvent("custom_fb_event", params)
AhidoSdk.tracker.logAdjustEvent("purchase", params)

// User identity & screen views
AhidoSdk.tracker.setUserId("user_12345")
AhidoSdk.tracker.setUserProperty("plan", "pro")
AhidoSdk.tracker.logScreenView("HomeScreen", "HomeActivity")
```

### Automatic ad events logged by the SDK
Every paid impression automatically logs:
- Firebase standard `ad_impression` (`ad_platform`, `ad_source`, `ad_unit_name`, `ad_format`, `value`, `currency`)
- `paid_ad_impression` and `paid_ad_impression_value` across enabled trackers
- Adjust `Adjust.trackAdRevenue(...)` (no event token required)
- `paid_ad_impression_value_001` each time accumulated revenue crosses `$0.01`
- 3-day and 7-day cohort revenue events (`event_total_revenue_ad_in_3_days`, `event_total_revenue_ad_in_7_days`)
- `event_user_click_ads` on ad clicks

---

## 6. Remove Ads & Lifecycle Cleanup

```kotlin
// Immediately disable all ads, clear the pool, hide active views, and persist the state
AhidoSdk.disableAds()

// Or toggle explicitly
AhidoSdk.setAdsDisabled(false)

// Release App Open callbacks and BillingClient when shutting down
AhidoSdk.release()
```

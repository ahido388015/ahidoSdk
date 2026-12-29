# ahidoSdk

[![](https://jitpack.io/v/ahido388015/ahidoSdk.svg)](https://jitpack.io/#ahido388015/ahidoSdk)

All-in-one Android SDK for Google Mobile Ads Next-Gen SDK (including Squeezeback Beta), UMP Consent, Play Billing, and Analytics.

## AdMob Mediation

The source tree includes AppLovin, Liftoff Monetize (Vungle), Pangle, DT Exchange, Meta Audience Network, Mintegral and Unity Ads. See [Hướng dẫn bidding, waterfall và hybrid](MEDIATION.md) for adapter versions, AdMob mappings, Kotlin examples and testing. The published 1.2 example below predates this change. Use the local module or a release built from this revision for mediation.

> **Requirements:** `minSdk = 28`, `compileSdk = 36`. The sample app targets API 36. The project uses AGP 8.13.2, Gradle 8.13, Kotlin 2.3.20 and JVM target 17.

Version 1.2 migrates from Google Mobile Ads 23 to GMA Next-Gen 1.7.0 and includes UMP 4.0.0, Play Billing 9.2.1 and Firebase Analytics 24.0.0. When upgrading from 1.1, remove direct dependencies on `play-services-ads` and `play-services-ads-lite` and update ad type imports to `com.google.android.libraries.ads.mobile.sdk`.

## Setup

`settings.gradle.kts`
```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://artifact.bytedance.com/repository/pangle/") {
            content { includeGroup("com.pangle.global") }
        }
        maven("https://dl-maven-android.mintegral.com/repository/mbridge_android_sdk_oversea") {
            content { includeGroupByRegex("com[.]mbridge[.].*") }
        }
        maven { url = uri("https://jitpack.io") }
    }
}
```

`app/build.gradle.kts`
```kotlin
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}

dependencies {
    implementation(project(":ahidosdk")) // in this checkout
    // Previous published version without the bundled mediation adapters:
    // implementation("com.github.ahido388015:ahidoSdk:1.2")
}
```

`AndroidManifest.xml`
```xml
<meta-data
    android:name="com.google.android.gms.ads.APPLICATION_ID"
    android:value="ca-app-pub-3940256099942544~3347511713" />
```

## Init (`Application.onCreate`)

```kotlin
AhidoSdk.init(
    this,
    AhidoSdk.SdkConfig(
        isDebug = BuildConfig.DEBUG,
        enableAds = true,
        adConfig = AhidoAds.Config(
            adMobAppId = "ca-app-pub-3940256099942544~3347511713", // optional if set in AndroidManifest.xml
            testDeviceIds = listOf("TEST_DEVICE_ID"),
            fullScreenAdCooldownMs = 30_000L
        ),
        trackingConfig = AhidoTracker.Config(
            enableFirebase = true,
            appsFlyerDevKey = null,
            enableFacebook = false,
            adjustAppToken = null,
            adjustSandbox = BuildConfig.DEBUG,
            adjustEventTokens = mapOf("purchase" to "EVENT_TOKEN")
        ),
        billingConfig = AhidoBilling.Config(
            enableBilling = true,
            removeAdsProductIds = listOf("remove_ads_lifetime", "pro_monthly"),
            consumableProductIds = listOf("coins_100"),
            autoTrackEvents = true
        )
    )
)
```

## UMP Consent

```kotlin
AhidoSdk.consent.gatherConsent(this) { error -> }

if (AhidoSdk.consent.isPrivacyOptionsRequired(this)) {
    AhidoSdk.consent.showPrivacyOptionsForm(this) { error -> }
}
```

## Ads — XML (View)

### Banner (XML)
```xml
<FrameLayout
    android:id="@+id/bannerContainer"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```
```kotlin
AhidoSdk.ads.showBanner(this, binding.bannerContainer, "BANNER_ID", AdSize.BANNER, collapsibleType = null)
```

### Native (XML)
```xml
<com.ahido.sdk.ads.AhidoNativeAdView
    android:id="@+id/nativeAdView"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    app:layout_native="@layout/my_native_layout" />
```
```kotlin
binding.nativeAdView.loadAndShowAd("NATIVE_ID")
binding.nativeAdView.loadAndShowAd2F("HIGH_ID", "LOW_ID")

AhidoSdk.ads.loadAndShowNativeAd(this, "NATIVE_ID", binding.adContainer)
AhidoSdk.ads.loadAndShowNativeAd2F(this, "HIGH_ID", "LOW_ID", binding.adContainer)
```

### Interstitial / Rewarded / App Open (XML / Activity)
```kotlin
AhidoSdk.ads.loadAndShowInterstitial(this, "INTER_ID", timeoutMs = 10_000L) { }
AhidoSdk.ads.loadAndShowInterstitial2F(this, "HIGH_ID", "LOW_ID", timeoutMs = 10_000L) { }

AhidoSdk.ads.loadAndShowRewarded(this, "REWARD_ID", { amount, type -> }, timeoutMs = 10_000L) { }
AhidoSdk.ads.loadAndShowRewarded2F(this, "HIGH_ID", "LOW_ID", { amount, type -> }, timeoutMs = 10_000L) { }

AhidoSdk.ads.loadAndShowAppOpen(this, "APP_OPEN_ID", timeoutMs = 5_000L) { }
```

## Ads — Jetpack Compose

### Banner (Compose)
```kotlin
AhidoBannerAd(
    adUnitId = "BANNER_ID",
    modifier = Modifier.fillMaxWidth(),
    adSize = AdSize.BANNER,
    collapsibleType = null
)
```

### Native (Compose)
```kotlin
@Composable
fun NativeAdSection(adUnitId: String) {
    val context = LocalContext.current
    var nativeAd by remember { mutableStateOf<NativeAd?>(null) }

    LaunchedEffect(adUnitId) {
        nativeAd = AhidoSdk.ads.loadNativeAd(context, adUnitId)
    }
    DisposableEffect(nativeAd) {
        onDispose { nativeAd?.destroy() }
    }

    nativeAd?.let { ad ->
        AhidoNativeAd(
            nativeAd = ad,
            modifier = Modifier.fillMaxWidth(),
            layoutResId = R.layout.my_native_layout
        )
    }
}
```

### Interstitial / Rewarded / App Open (Compose)
```kotlin
@Composable
fun AdButtons() {
    val activity = LocalContext.current.findActivity()

    Button(onClick = {
        activity?.let {
            AhidoSdk.ads.loadAndShowInterstitial2F(it, "HIGH_ID", "LOW_ID") { }
        }
    }) { Text("Interstitial") }

    Button(onClick = {
        activity?.let {
            AhidoSdk.ads.loadAndShowRewarded(it, "REWARD_ID", { amount, type -> }) { }
        }
    }) { Text("Rewarded") }
}
```

### Squeezeback (Beta — Next-Gen SDK)
```kotlin
AhidoSdk.ads.squeezeback.loadAndShow(
    activity = this,
    adUnitId = "SQUEEZEBACK_NATIVE_ID",
    fallbackBackgroundColor = Color.BLACK
)

AhidoSdk.ads.squeezeback.hide()
```

## App Open Auto (`Application.onCreate`)

```kotlin
AhidoSdk.ads.appOpen.start(
    application = this,
    adUnitId = "APP_OPEN_ID",
    skipFirstLaunch = true,
    blockedActivities = setOf(SplashActivity::class.java)
)
```

## Billing & IAP Tracker

```kotlin
AhidoSdk.billing.tracker.trackPaywallView("onboarding_paywall")

lifecycleScope.launch {
    AhidoSdk.billing.purchaseEvents.collect { result ->
        when (result) {
            is AhidoBilling.PurchaseResult.Success -> {
                val isTrial = result.isTrial
            }
            is AhidoBilling.PurchaseResult.Pending -> {}
            is AhidoBilling.PurchaseResult.Cancelled -> {}
            is AhidoBilling.PurchaseResult.Error -> {}
        }
    }
}

lifecycleScope.launch {
    val subs = AhidoSdk.billing.queryProductInfos(listOf("pro_monthly"), BillingClient.ProductType.SUBS)
    subs?.firstOrNull()?.let { info ->
        val price = info.formattedPrice
        val hasTrial = info.hasFreeTrial
        val trialPeriod = info.trialPeriod
        AhidoSdk.billing.launchPurchaseFlow(
            activity = this@MainActivity,
            productDetails = info.productDetails,
            offerToken = info.offerToken,
            placement = "onboarding_paywall"
        )
    }

    val coins = AhidoSdk.billing.queryProductInfos(listOf("coins_100"), BillingClient.ProductType.INAPP)
    coins?.firstOrNull()?.let { info ->
        AhidoSdk.billing.launchPurchaseFlow(this@MainActivity, info.productDetails, placement = "shop")
    }
}

AhidoSdk.billing.restorePurchases()
val activeIds: StateFlow<Set<String>> = AhidoSdk.billing.activeProductIds
val adsDisabled: StateFlow<Boolean> = AhidoSdk.isAdsDisabledFlow
```

## Tracking

```kotlin
AhidoSdk.tracker.logEvent("event_name", params)
AhidoSdk.tracker.setUserId("user_123")
AhidoSdk.tracker.setUserProperty("plan", "pro")
AhidoSdk.tracker.logScreenView("HomeScreen", "HomeActivity")
```

## Control & Cleanup

When a Remove Ads subscription expires or is refunded, a successful billing restore re-enables ads. The SDK waits for UMP to allow ad requests before starting Mobile Ads. Compose banners and automatic App Open preloading resume once initialization completes. Calling `setAdsDisabled(false)` also respects `SdkConfig.enableAds` and UMP consent.

```kotlin
AhidoSdk.disableAds()
AhidoSdk.setAdsDisabled(false)
AhidoSdk.release()
```

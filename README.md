# ahidoSdk

[![](https://jitpack.io/v/ahido388015/ahidoSdk.svg)](https://jitpack.io/#ahido388015/ahidoSdk)

All-in-one Android SDK for Google Mobile Ads Next-Gen SDK (including Squeezeback Beta), UMP Consent, Play Billing, and Analytics.

> **Requirements:** `minSdk = 28`, `compileSdk = 36`, `targetSdk = 36`. Uses `com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk:1.7.0`.

## Setup

`settings.gradle.kts`
```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

`app/build.gradle.kts`
```kotlin
dependencies {
    implementation("com.github.ahido388015.ahidoSdk:ahidosdk:1.1")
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

```kotlin
AhidoSdk.disableAds()
AhidoSdk.setAdsDisabled(false)
AhidoSdk.release()
```

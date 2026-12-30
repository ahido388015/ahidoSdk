package com.ahido.sdk.sample

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.ads.AhidoBannerAd
import com.ahido.sdk.ads.AhidoNativeAd
import com.ahido.sdk.ads.AhidoSqueezebackManager
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var statusMessage by mutableStateOf("Gathering UMP consent...")

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        AhidoSdk.consent.gatherConsent(this) { error ->
            statusMessage = if (error != null) {
                "Consent error: ${error.message}"
            } else {
                "Ready (canRequestAds=${AhidoSdk.consent.canRequestAds(this)})"
            }
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    AdsTestScreen(
                        status = statusMessage,
                        onStatusChange = { statusMessage = it }
                    )
                }
            }
        }
    }

    private data class AdTestItem(
        val title: String,
        val subtitle: String,
        val onClick: () -> Unit
    )

    @Composable
    private fun AdsTestScreen(
        status: String,
        onStatusChange: (String) -> Unit
    ) {
        val context = LocalContext.current
        val adsDisabled by AhidoSdk.isAdsDisabledFlow.collectAsState()
        val lastLoad by AhidoSdk.ads.mediationReports.collectAsState(initial = null)
        var showStandardBanner by remember { mutableStateOf(false) }
        var showCollapsibleBanner by remember { mutableStateOf(false) }
        var composeNativeAd by remember { mutableStateOf<NativeAd?>(null) }

        DisposableEffect(composeNativeAd) {
            onDispose { composeNativeAd?.destroy() }
        }

        val itemsList = remember(adsDisabled, showStandardBanner, showCollapsibleBanner) {
            listOf(
                AdTestItem(
                    title = "1. Interstitial — Load & Show",
                    subtitle = "loadAndShowInterstitial()",
                    onClick = {
                        onStatusChange("Loading Interstitial...")
                        AhidoSdk.ads.loadAndShowInterstitial(this@MainActivity, TestAdIds.INTERSTITIAL) {
                            onStatusChange("Interstitial dismissed")
                        }
                    }
                ),
                AdTestItem(
                    title = "2. Interstitial 2-Floor — Load & Show 2F",
                    subtitle = "loadAndShowInterstitial2F()",
                    onClick = {
                        onStatusChange("Loading Interstitial 2F...")
                        AhidoSdk.ads.loadAndShowInterstitial2F(
                            this@MainActivity,
                            TestAdIds.INTERSTITIAL,
                            TestAdIds.INTERSTITIAL
                        ) {
                            onStatusChange("Interstitial 2F dismissed")
                        }
                    }
                ),
                AdTestItem(
                    title = "3. Interstitial — Preload to Pool",
                    subtitle = "loadInterstitial() -> showInterstitial()",
                    onClick = {
                        onStatusChange("Preloading Interstitial...")
                        lifecycleScope.launch {
                            val ok = AhidoSdk.ads.loadInterstitial(this@MainActivity, TestAdIds.INTERSTITIAL)
                            onStatusChange("Preload Interstitial: $ok")
                        }
                    }
                ),
                AdTestItem(
                    title = "4. Interstitial — Show Cached",
                    subtitle = "showInterstitial()",
                    onClick = {
                        AhidoSdk.ads.showInterstitial(this@MainActivity, TestAdIds.INTERSTITIAL) {
                            onStatusChange("Cached Interstitial dismissed")
                        }
                    }
                ),
                AdTestItem(
                    title = "5. Rewarded — Load & Show",
                    subtitle = "loadAndShowRewarded()",
                    onClick = {
                        onStatusChange("Loading Rewarded...")
                        AhidoSdk.ads.loadAndShowRewarded(
                            activity = this@MainActivity,
                            adUnitId = TestAdIds.REWARDED,
                            onUserEarnedReward = { amount, type ->
                                onStatusChange("Earned reward: $amount $type")
                            }
                        ) {
                            onStatusChange("Rewarded dismissed")
                        }
                    }
                ),
                AdTestItem(
                    title = "6. Rewarded 2-Floor — Load & Show 2F",
                    subtitle = "loadAndShowRewarded2F()",
                    onClick = {
                        onStatusChange("Loading Rewarded 2F...")
                        AhidoSdk.ads.loadAndShowRewarded2F(
                            activity = this@MainActivity,
                            highAdUnitId = TestAdIds.REWARDED,
                            lowAdUnitId = TestAdIds.REWARDED,
                            onUserEarnedReward = { amount, type ->
                                onStatusChange("Earned 2F reward: $amount $type")
                            }
                        ) {
                            onStatusChange("Rewarded 2F dismissed")
                        }
                    }
                ),
                AdTestItem(
                    title = "7. App Open — Manual Load & Show",
                    subtitle = "loadAndShowAppOpen()",
                    onClick = {
                        onStatusChange("Loading App Open...")
                        AhidoSdk.ads.loadAndShowAppOpen(this@MainActivity, TestAdIds.APP_OPEN) {
                            onStatusChange("App Open dismissed")
                        }
                    }
                ),
                AdTestItem(
                    title = "8. Banner (Compose) — Standard",
                    subtitle = if (showStandardBanner) "Showing — tap to hide" else "AhidoBannerAd(AdSize.BANNER)",
                    onClick = {
                        showStandardBanner = !showStandardBanner
                        onStatusChange("Standard Banner: ${if (showStandardBanner) "ON" else "OFF"}")
                    }
                ),
                AdTestItem(
                    title = "9. Banner (Compose) — Collapsible Bottom",
                    subtitle = if (showCollapsibleBanner) "Showing — tap to hide" else "AhidoBannerAd(collapsibleType = \"bottom\")",
                    onClick = {
                        showCollapsibleBanner = !showCollapsibleBanner
                        onStatusChange("Collapsible Banner: ${if (showCollapsibleBanner) "ON" else "OFF"}")
                    }
                ),
                AdTestItem(
                    title = "10. Native Ad (Compose) — Load & Show",
                    subtitle = "loadNativeAd() + AhidoNativeAd()",
                    onClick = {
                        onStatusChange("Loading Native Ad...")
                        lifecycleScope.launch {
                            composeNativeAd?.destroy()
                            composeNativeAd = AhidoSdk.ads.loadNativeAd(context, TestAdIds.NATIVE)
                            onStatusChange(if (composeNativeAd != null) "Native Ad loaded" else "Native Ad failed")
                        }
                    }
                ),
                AdTestItem(
                    title = "11. Squeezeback Ad — Load & Show",
                    subtitle = "AhidoSdk.ads.squeezeback.loadAndShow()",
                    onClick = {
                        onStatusChange("Loading Squeezeback...")
                        AhidoSdk.ads.squeezeback.loadAndShow(
                            activity = this@MainActivity,
                            adUnitId = TestAdIds.SQUEEZEBACK,
                            fallbackBackgroundColor = android.graphics.Color.BLACK,
                            listener = object : AhidoSqueezebackManager.SqueezebackListener {
                                override fun onAdShown() {
                                    onStatusChange("Squeezeback shown")
                                }

                                override fun onAdHidden() {
                                    onStatusChange("Squeezeback hidden")
                                }

                                override fun onAdFailedToShow(message: String) {
                                    onStatusChange("Squeezeback error: $message")
                                }

                                override fun onAdClicked() {
                                    onStatusChange("Squeezeback clicked")
                                }
                            }
                        )
                    }
                ),
                AdTestItem(
                    title = "12. Squeezeback Ad — Hide",
                    subtitle = "AhidoSdk.ads.squeezeback.hide()",
                    onClick = {
                        AhidoSdk.ads.squeezeback.hide()
                        onStatusChange("Squeezeback hidden manually")
                    }
                ),
                AdTestItem(
                    title = "13. XML Ads Screen (View / Layout)",
                    subtitle = "Open XmlAdsTestActivity (Banner + AhidoNativeAdView)",
                    onClick = {
                        startActivity(Intent(this@MainActivity, XmlAdsTestActivity::class.java))
                    }
                ),
                AdTestItem(
                    title = "14. Toggle Remove Ads",
                    subtitle = "isAdsDisabled = $adsDisabled",
                    onClick = {
                        AhidoSdk.setAdsDisabled(!adsDisabled)
                        onStatusChange("isAdsDisabled = ${!adsDisabled}")
                    }
                ),
                AdTestItem(
                    title = "15. Reset UMP Consent & Re-gather",
                    subtitle = "resetConsent() + gatherConsent()",
                    onClick = {
                        AhidoSdk.consent.resetConsent(this@MainActivity)
                        AhidoSdk.consent.gatherConsent(this@MainActivity) { err ->
                            onStatusChange(err?.message ?: "Consent refreshed")
                        }
                    }
                )
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("AhidoSDK Ads Test", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Status: $status", style = MaterialTheme.typography.bodySmall)
                    lastLoad?.let { report ->
                        val result = report.errorCode ?: report.loadedSource ?: "Loaded"
                        Text("Last load: ${report.format} · $result", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        if (MobileAds.isInitialized) {
                            MobileAds.openAdInspector { error ->
                                onStatusChange(error?.message ?: "Ad Inspector closed")
                            }
                        } else {
                            onStatusChange("Waiting for Mobile Ads initialization")
                        }
                    }) { Text("Open Ad Inspector") }
                }
            }

            if (showStandardBanner) {
                AhidoBannerAd(
                    adUnitId = TestAdIds.BANNER,
                    modifier = Modifier.fillMaxWidth(),
                    adSize = AdSize.BANNER
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TestAdIds.mediatedInterstitial?.let { placement ->
                    items(placement.configuredModes) { mode ->
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onStatusChange("Loading $mode")
                                AhidoSdk.ads.loadAndShowInterstitial(
                                    this@MainActivity, placement.adUnitId(mode)
                                ) { onStatusChange("$mode finished") }
                            }
                        ) { Text("Interstitial · $mode") }
                    }
                }
                items(itemsList, key = { it.title }) { item ->
                    OutlinedCard(
                        onClick = item.onClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                composeNativeAd?.let { ad ->
                    item(key = "native_ad_preview") {
                        AhidoNativeAd(
                            nativeAd = ad,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        )
                    }
                }
            }

            if (showCollapsibleBanner) {
                AhidoBannerAd(
                    adUnitId = TestAdIds.BANNER_COLLAPSIBLE,
                    modifier = Modifier.fillMaxWidth(),
                    adSize = AdSize.BANNER,
                    collapsibleType = "bottom"
                )
            }
        }
    }
}

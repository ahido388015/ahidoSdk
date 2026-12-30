plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    id("maven-publish")
}

android {
    namespace = "com.ahido.sdk"
    compileSdk = 36

    defaultConfig {
        minSdk = 28

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        viewBinding = true
    }
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.lifecycle.process)


    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)

    api(libs.ads.mobile.sdk)
    // Keep exclusions on each published dependency too (including the Maven POM).
    listOf(
        libs.mediation.applovin, libs.mediation.vungle, libs.mediation.pangle,
        libs.mediation.fyber, libs.mediation.facebook, libs.mediation.mintegral,
        libs.mediation.unity
    ).forEach { adapter ->
        implementation(adapter) {
            exclude(group = "com.google.android.gms", module = "play-services-ads")
            exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
        }
    }
    implementation(libs.unity.ads)
    api(libs.user.messaging.platform)
    api(libs.play.billing)

    implementation(libs.firebase.analytics)
    implementation(libs.appsflyer)
    implementation(libs.install.referrer)
    implementation(libs.facebook.core)
    implementation(libs.adjust.android)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}

configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}

afterEvaluate {
    publishing {
        publications {
            register<MavenPublication>("release") {
                groupId = "com.github.ahido388015.ahidoSdk"
                artifactId = "ahidosdk"
                version = System.getenv("VERSION")?.takeIf { it.isNotBlank() } ?: "1.2"

                from(components["release"])
            }
        }
    }
}

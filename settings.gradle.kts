pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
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

rootProject.name = "ahidoSdk"
include(":ahidosdk")
include(":app")

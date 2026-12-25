package com.ahido.sdk.ads

import android.app.Activity
import android.content.Context
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.ahido.sdk.AhidoSdk

object AhidoConsentManager {

    fun canRequestAds(context: Context): Boolean {
        return UserMessagingPlatform.getConsentInformation(context).canRequestAds()
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean {
        val status = UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus
        return status == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun gatherConsent(
        activity: Activity,
        testDeviceHashedIds: List<String> = emptyList(),
        forceEeaForTesting: Boolean = false,
        onComplete: (error: Exception?) -> Unit
    ) {
        val paramsBuilder = ConsentRequestParameters.Builder()

        if (testDeviceHashedIds.isNotEmpty()) {
            val debugBuilder = ConsentDebugSettings.Builder(activity)
            testDeviceHashedIds.forEach { debugBuilder.addTestDeviceHashedId(it) }
            if (forceEeaForTesting) {
                debugBuilder.setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
            }
            paramsBuilder.setConsentDebugSettings(debugBuilder.build())
        }

        val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
        consentInformation.requestConsentInfoUpdate(
            activity,
            paramsBuilder.build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    AhidoSdk.initializeMobileAds(activity.applicationContext)
                    onComplete(formError?.let { Exception(it.message) })
                }
            },
            { requestConsentError ->
                // UMP can still allow requests using consent from a previous session.
                AhidoSdk.initializeMobileAds(activity.applicationContext)
                onComplete(Exception(requestConsentError.message))
            }
        )
    }

    /** Testing only — resets UMP consent state. */
    fun resetConsent(context: Context) {
        UserMessagingPlatform.getConsentInformation(context).reset()
        AhidoSdk.initializeMobileAds(context)
    }

    fun showPrivacyOptionsForm(
        activity: Activity,
        onComplete: (error: Exception?) -> Unit
    ) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            AhidoSdk.initializeMobileAds(activity.applicationContext)
            onComplete(formError?.let { Exception(it.message) })
        }
    }
}

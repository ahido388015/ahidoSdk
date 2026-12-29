package com.ahido.sdk.ads

import android.util.Log
import com.ahido.sdk.AhidoSdk
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** One GMA load callback, not an impression. Sources are in GMA response order. */
data class MediationReport(
    val adUnitId: String,
    val format: String,
    val responseId: String?,
    val loadedSource: String?,
    val errorCode: String?,
    val sources: List<Source>
) {
    data class Source(
        val name: String,
        val adapter: String,
        val latencyMs: Long,
        val errorCode: String?
    )
}

internal class MediationReporter {
    private val events = MutableSharedFlow<MediationReport>(
        extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val reports = events.asSharedFlow()

    fun failed(unit: String, format: String, error: LoadAdError) =
        record(unit, format, error.responseInfo, error.code.toString())

    fun record(unit: String, format: String, info: ResponseInfo?, errorCode: String? = null) {
        if (!AhidoSdk.isDebug && events.subscriptionCount.value == 0) return
        val report = MediationReport(
            adUnitId = unit,
            format = format,
            responseId = info?.responseId,
            loadedSource = info?.loadedAdSourceResponseInfo?.name,
            errorCode = errorCode,
            sources = info?.adSourceResponses.orEmpty().map {
                MediationReport.Source(it.name, it.adapterClassName, it.latencyMillis, it.adError?.code?.toString())
            }
        )
        if (AhidoSdk.isDebug) Log.d("AhidoMediation", report.toString())
        events.tryEmit(report)
    }
}

package com.ahido.sdk.ads

/** The ad sources and auction for each mode are configured in AdMob. */
enum class MediationMode { BIDDING, WATERFALL, HYBRID }

/**
 * AdMob units for the same placement and format. Select one before loading and
 * reuse the selected ID when showing. Hybrid is one mediated request.
 */
class MediationPlacement(
    bidding: String? = null,
    waterfall: String? = null,
    hybrid: String? = null
) {
    private val units = mapOf(
        MediationMode.BIDDING to bidding,
        MediationMode.WATERFALL to waterfall,
        MediationMode.HYBRID to hybrid
    )

    val configuredModes: List<MediationMode> = units.filterValues { it != null }.keys.toList()

    init {
        val ids = units.values.filterNotNull()
        require(ids.isNotEmpty()) { "Configure at least one AdMob unit" }
        require(ids.all { it.isNotBlank() && it == it.trim() }) { "Invalid AdMob unit ID" }
        require(ids.distinct().size == ids.size) { "Use distinct AdMob units for different modes" }
    }

    fun adUnitId(mode: MediationMode): String =
        requireNotNull(units[mode]) { "No AdMob unit configured for $mode" }
}

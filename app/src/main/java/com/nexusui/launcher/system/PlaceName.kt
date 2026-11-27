package com.nexusui.launcher.system

import android.location.Location
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Pure helpers, unit tested. */
object PlaceNameMath {
    /** Look the name up again once the car has moved this far from the last lookup. */
    const val MOVE_M = 150f
    /** Never more often than this (Photon is a free, shared service). */
    const val MIN_GAP_MS = 20_000L

    /**
     * "Street, Town" from a Photon reverse reply: the street (or the place's own name when it has no street),
     * then the district or city. Null when the reply names nothing.
     */
    fun label(json: String): String? = runCatching {
        val features = JSONObject(json).optJSONArray("features") ?: return null
        val p = features.optJSONObject(0)?.optJSONObject("properties") ?: return null
        fun s(key: String) = p.optString(key).trim().ifBlank { null }
        val road = s("street") ?: s("name")
        val town = s("district") ?: s("city") ?: s("locality") ?: s("county")
        listOfNotNull(road, town?.takeIf { it != road }).joinToString(", ").ifBlank { null }
    }.getOrNull()
}

/**
 * The name of the place the car is in, for the map's bottom corner (like Tesla's). OpenStreetMap's
 * reverse geocoder (Photon, free, no key), looked up again after the car moves [PlaceNameMath.MOVE_M].
 */
class PlaceNameRepository(scope: CoroutineScope, location: StateFlow<Location?>) {
    private val _name = MutableStateFlow<String?>(null)
    val name: StateFlow<String?> = _name.asStateFlow()

    init {
        scope.launch {
            var last: Location? = null
            while (true) {
                val loc = location.value
                if (loc != null && (last == null || last.distanceTo(loc) >= PlaceNameMath.MOVE_M)) {
                    val label = runCatching {
                        com.nexusui.launcher.route.FreeNav.get(com.nexusui.launcher.route.FreeNav.reverseUrl(loc.latitude, loc.longitude))
                    }.getOrNull()?.let(PlaceNameMath::label)
                    if (label != null) { _name.value = label; last = loc }
                }
                delay(PlaceNameMath.MIN_GAP_MS)
            }
        }
    }
}

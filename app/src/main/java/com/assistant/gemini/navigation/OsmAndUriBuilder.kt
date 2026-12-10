package com.assistant.gemini.navigation

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin builder for official OsmAnd API URIs (osmand.api://) and geo: fallback URIs.
 * Kept Android-free so it can be thoroughly unit-tested on the JVM.
 */
object OsmAndUriBuilder {

    const val PREFIX = "osmand.api://"

    val SUPPORTED_PROFILES = setOf(
        "default", "car", "bicycle", "pedestrian",
        "aircraft", "boat", "hiking", "motorcycle", "truck"
    )

    fun normalizeProfile(raw: String?, fallback: String = "car"): String {
        val cleaned = raw?.trim()?.lowercase().orEmpty()
        if (cleaned.isEmpty()) return fallback
        return when (cleaned) {
            "drive", "driving", "auto", "car" -> "car"
            "walk", "walking", "foot", "on foot", "pedestrian" -> "pedestrian"
            "bike", "biking", "cycle", "cycling", "bicycle" -> "bicycle"
            "hike", "hiking", "trail" -> "hiking"
            "moto", "motorbike", "motorcycle" -> "motorcycle"
            "truck", "lorry", "hgv" -> "truck"
            "boat", "sailing", "water" -> "boat"
            "plane", "aircraft" -> "aircraft"
            "default" -> "default"
            else -> if (cleaned in SUPPORTED_PROFILES) cleaned else fallback
        }
    }

    /**
     * Builds an official OsmAnd navigate_search URI so OsmAnd searches its offline/online maps
     * and starts turn-by-turn navigation from the user's current GPS position.
     */
    fun buildNavigateSearchUri(
        destinationQuery: String,
        profile: String = "car",
        force: Boolean = true,
        showSearchResults: Boolean = false,
        searchLat: Double? = null,
        searchLon: Double? = null
    ): String {
        val params = linkedMapOf(
            "dest_search_query" to destinationQuery.trim(),
            "profile" to normalizeProfile(profile),
            "force" to force.toString(),
            "show_search_results" to showSearchResults.toString()
        )
        if (searchLat != null && searchLon != null) {
            params["search_lat"] = searchLat.toString()
            params["search_lon"] = searchLon.toString()
        }
        return buildApiUri("navigate_search", params)
    }

    /**
     * Builds an official OsmAnd navigate URI for explicit destination coordinates.
     */
    fun buildNavigateCoordinatesUri(
        destLat: Double,
        destLon: Double,
        destName: String? = null,
        profile: String = "car",
        force: Boolean = true
    ): String {
        val params = linkedMapOf(
            "dest_lat" to destLat.toString(),
            "dest_lon" to destLon.toString(),
            "profile" to normalizeProfile(profile),
            "force" to force.toString(),
            "location_permission" to "true"
        )
        if (!destName.isNullOrBlank()) {
            params["dest_name"] = destName.trim()
        }
        return buildApiUri("navigate", params)
    }

    /**
     * Builds OsmAnd navigation control commands: stop, pause, resume, mute, unmute.
     */
    fun buildControlUri(action: String): String? {
        val command = when (action.trim().lowercase()) {
            "stop", "stop_navigation", "cancel", "end" -> "stop_navigation"
            "pause", "pause_navigation" -> "pause_navigation"
            "resume", "resume_navigation", "continue" -> "resume_navigation"
            "mute", "mute_navigation", "silence" -> "mute_navigation"
            "unmute", "unmute_navigation" -> "unmute_navigation"
            else -> null
        } ?: return null
        return "$PREFIX$command"
    }

    fun buildGeoFallbackUri(destinationQuery: String, lat: Double? = null, lon: Double? = null): String {
        val encoded = encode(destinationQuery.trim())
        return if (lat != null && lon != null) {
            "geo:$lat,$lon?q=$lat,$lon($encoded)"
        } else {
            "geo:0,0?q=$encoded"
        }
    }

    private fun buildApiUri(command: String, params: Map<String, String>): String {
        val query = params.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return "$PREFIX$command?$query"
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
}

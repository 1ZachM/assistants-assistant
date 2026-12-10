package com.assistant.gemini.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmAndUriBuilderTest {

    @Test
    fun buildsNavigateSearchUriWithoutCoordinates() {
        val uri = OsmAndUriBuilder.buildNavigateSearchUri(
            destinationQuery = "Central Park, NY",
            profile = "driving",
            force = true,
            showSearchResults = false
        )
        assertTrue(uri.startsWith("osmand.api://navigate_search?"))
        assertTrue(uri.contains("dest_search_query=Central%20Park%2C%20NY"))
        assertTrue(uri.contains("profile=car"))
        assertTrue(uri.contains("force=true"))
        assertTrue(uri.contains("show_search_results=false"))
    }

    @Test
    fun buildsNavigateSearchUriWithGpsBias() {
        val uri = OsmAndUriBuilder.buildNavigateSearchUri(
            destinationQuery = "Coffee Shop",
            profile = "walking",
            searchLat = 40.7128,
            searchLon = -74.006
        )
        assertTrue(uri.contains("profile=pedestrian"))
        assertTrue(uri.contains("search_lat=40.7128"))
        assertTrue(uri.contains("search_lon=-74.006"))
    }

    @Test
    fun buildsNavigateCoordinatesUri() {
        val uri = OsmAndUriBuilder.buildNavigateCoordinatesUri(
            destLat = 52.5200,
            destLon = 13.4050,
            destName = "Berlin",
            profile = "cycling"
        )
        assertTrue(uri.startsWith("osmand.api://navigate?"))
        assertTrue(uri.contains("dest_lat=52.52"))
        assertTrue(uri.contains("dest_lon=13.405"))
        assertTrue(uri.contains("dest_name=Berlin"))
        assertTrue(uri.contains("profile=bicycle"))
    }

    @Test
    fun buildsControlUris() {
        assertEquals("osmand.api://stop_navigation", OsmAndUriBuilder.buildControlUri("stop"))
        assertEquals("osmand.api://pause_navigation", OsmAndUriBuilder.buildControlUri("pause"))
        assertEquals("osmand.api://resume_navigation", OsmAndUriBuilder.buildControlUri("resume"))
        assertEquals("osmand.api://mute_navigation", OsmAndUriBuilder.buildControlUri("mute"))
        assertEquals("osmand.api://unmute_navigation", OsmAndUriBuilder.buildControlUri("unmute"))
        assertNull(OsmAndUriBuilder.buildControlUri("unknown"))
    }
}

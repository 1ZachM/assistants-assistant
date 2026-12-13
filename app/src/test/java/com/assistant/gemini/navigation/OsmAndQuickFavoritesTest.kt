package com.assistant.gemini.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class OsmAndQuickFavoritesTest {

    private val sampleFavorites = listOf(
        OsmAndFavorite("AAA Trailhead", 45.1, -122.1),
        OsmAndFavorite("BBB Random Spot", 45.2, -122.2),
        OsmAndFavorite("Cabin", 45.3, -122.3),
        OsmAndFavorite("Home", 45.4, -122.4),
        OsmAndFavorite("Work", 45.5, -122.5)
    )

    @Test
    fun resolvesDefaultOrderWhenUncurated() {
        val quick = OsmAndFavoritesRepository.resolveQuickFavorites(
            allFavorites = sampleFavorites,
            curatedNames = emptyList(),
            defaultLimit = 3
        )
        assertEquals(listOf("AAA Trailhead", "BBB Random Spot", "Cabin"), quick.map { it.name })
    }

    @Test
    fun replacesUnwantedSlotInPlaceWithoutDuplicates() {
        val current = listOf("AAA Trailhead", "BBB Random Spot", "Cabin")
        val updated = OsmAndFavoritesRepository.replaceQuickSlot(
            currentSlots = current,
            oldName = "BBB Random Spot",
            newName = "Home"
        )
        assertEquals(listOf("AAA Trailhead", "Home", "Cabin"), updated)

        // Replacing slot 0 with an already-present item ("Cabin") deduplicates cleanly
        val deduped = OsmAndFavoritesRepository.replaceQuickSlot(
            currentSlots = updated,
            oldName = "AAA Trailhead",
            newName = "Cabin"
        )
        assertEquals(listOf("Cabin", "Home"), deduped)
    }

    @Test
    fun pinsFavoriteToFrontAndRemovesFromQuickSlots() {
        val current = listOf("AAA Trailhead", "Home", "Work")
        val pinned = OsmAndFavoritesRepository.pinToFront(current, "Work")
        assertEquals(listOf("Work", "AAA Trailhead", "Home"), pinned)

        val removed = OsmAndFavoritesRepository.removeQuickSlot(pinned, "AAA Trailhead")
        assertEquals(listOf("Work", "Home"), removed)

        val resolved = OsmAndFavoritesRepository.resolveQuickFavorites(
            allFavorites = sampleFavorites,
            curatedNames = removed
        )
        assertEquals(listOf("Work", "Home"), resolved.map { it.name })
    }
}

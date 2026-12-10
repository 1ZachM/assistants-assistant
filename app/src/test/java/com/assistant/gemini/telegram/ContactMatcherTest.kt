package com.assistant.gemini.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactMatcherTest {

    @Test
    fun prefersExactAndChatMatches() {
        val candidates = listOf(
            ContactCandidate(id = 1L, displayName = "Amanda Smith", isChat = true),
            ContactCandidate(id = 2L, displayName = "Mander", isChat = false),
            ContactCandidate(id = 3L, displayName = "Mander", isChat = true),
            ContactCandidate(id = 4L, displayName = "Mander Work", isChat = true)
        )
        val best = ContactMatcher.findBestMatch("mander", candidates)
        assertEquals(3L, best?.id)
    }

    @Test
    fun matchesByUsernameOrFirstWord() {
        val candidates = listOf(
            ContactCandidate(id = 10L, displayName = "Sarah Connor", username = "mander_handle", isChat = false),
            ContactCandidate(id = 11L, displayName = "John Doe", username = "jdoe", isChat = true)
        )
        assertEquals(10L, ContactMatcher.findBestMatch("@mander_handle", candidates)?.id)
        assertEquals(11L, ContactMatcher.findBestMatch("John", candidates)?.id)
        assertNull(ContactMatcher.findBestMatch("NonExistent", candidates))
    }
}

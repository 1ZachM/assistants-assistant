package com.assistant.gemini.trigger

import com.assistant.gemini.data.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WakeWordMatcherTest {

    @Test
    fun matchesOkayAndOkEquivalently() {
        val phrases = listOf("okay friday", "hey jarvis")
        val match = WakeWordMatcher.match("OK Friday", phrases)
        assertNotNull(match)
        assertEquals("okay friday", match!!.matchedPhrase)
        assertEquals("", match.trailingCommand)
    }

    @Test
    fun extractsInlineCommandAfterWakePhrase() {
        val phrases = listOf("okay friday", "hey friday")
        val match = WakeWordMatcher.match("Okay Friday, navigate to Central Park with OsmAnd", phrases)
        assertNotNull(match)
        assertEquals("okay friday", match!!.matchedPhrase)
        assertEquals("navigate to Central Park with OsmAnd", match.trailingCommand)
    }

    @Test
    fun supportsCustomUserPhrasesAndAliases() {
        val parsed = AppPreferences.parseWakePhrases("Hey Jarvis, Computer; Wake up Nova")
        assertEquals(listOf("Hey Jarvis", "Computer", "Wake up Nova"), parsed)

        val m1 = WakeWordMatcher.match("computer turn off wifi", parsed)
        assertNotNull(m1)
        assertEquals("Computer", m1!!.matchedPhrase)
        assertEquals("turn off wifi", m1.trailingCommand)

        val m2 = WakeWordMatcher.match("wake up nova: run bedtime task", parsed)
        assertNotNull(m2)
        assertEquals("Wake up Nova", m2!!.matchedPhrase)
        assertEquals("run bedtime task", m2.trailingCommand)
    }

    @Test
    fun returnsNullWhenWakePhraseNotPresent() {
        assertNull(WakeWordMatcher.match("text Mander I am heading home", listOf("okay friday")))
    }
}

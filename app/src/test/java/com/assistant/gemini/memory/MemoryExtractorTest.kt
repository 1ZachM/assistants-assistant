package com.assistant.gemini.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryExtractorTest {

    @Test
    fun heuristicTriggersOnPreferencesAliasesAndCorrectionsOnly() {
        assertTrue(MemoryExtractor.shouldAttemptExtraction("Remember that Mander is my wife Amanda on Telegram"))
        assertTrue(MemoryExtractor.shouldAttemptExtraction("Always use motorcycle profile when navigating with OsmAnd"))
        assertTrue(MemoryExtractor.shouldAttemptExtraction("No, I meant call my brother Dave next time"))
        assertFalse(MemoryExtractor.shouldAttemptExtraction("Turn on the flashlight"))
        assertFalse(MemoryExtractor.shouldAttemptExtraction("Hi"))
    }

    @Test
    fun parsesCategorizedMemoryFactAndStripsThinkingBlock() {
        val raw = """
            <think>The user specified an alias for Telegram.</think>
            CONTACT_ALIAS: Mander refers to Amanda on Telegram
        """.trimIndent()

        val parsed = MemoryExtractor.parseExtractedOutput(raw)
        assertNotNull(parsed)
        assertEquals(MemoryCategory.CONTACT_ALIAS, parsed!!.category)
        assertEquals("Mander refers to Amanda on Telegram", parsed.factText)
    }

    @Test
    fun returnsNullForNoneOutput() {
        assertNull(MemoryExtractor.parseExtractedOutput("NONE"))
        assertNull(MemoryExtractor.parseExtractedOutput("<thought>Nothing permanent</thought> NONE"))
        assertNull(MemoryExtractor.parseExtractedOutput("There is no permanent preference here."))
    }

    @Test
    fun normalizesCategoryAliasesCleanly() {
        assertEquals(MemoryCategory.ROUTING_PREF, MemoryCategory.normalize("osmand_navigation"))
        assertEquals(MemoryCategory.CONTACT_ALIAS, MemoryCategory.normalize("contact"))
        assertEquals(MemoryCategory.APP_RULE, MemoryCategory.normalize("app_rule"))
        assertEquals(MemoryCategory.GENERAL_FACT, MemoryCategory.normalize("misc"))
    }
}

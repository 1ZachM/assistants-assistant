package com.assistant.gemini.memory

import com.assistant.gemini.ai.OnDeviceToolProtocol
import com.assistant.gemini.gemini.AssistantTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KnowledgeBaseManagerTest {

    @Test
    fun sanitizesFileNamesAndExtractsTitlesAndBullets() {
        assertEquals("my_app_guide.md", KnowledgeBaseManager.sanitizeKnowledgeFileName("my app guide"))
        assertEquals("notes.txt", KnowledgeBaseManager.sanitizeKnowledgeFileName("notes.txt"))

        val content = """
            # App Screen Control Playbook
            - Always call screen_action(read_screen) to inspect visible buttons.
            - Use open_app before tapping inside another app.
        """.trimIndent()
        assertEquals("App Screen Control Playbook", KnowledgeBaseManager.extractTitle("01.md", content))

        val doc = KnowledgeDoc("01.md", "App Screen Control Playbook", content, true, 0L, content.length.toLong())
        val bullets = KnowledgeBaseManager.extractKnowledgeBullets(listOf(doc))
        assertEquals(2, bullets.size)
        assertTrue(bullets[0].second.contains("read_screen"))
    }

    @Test
    fun injectsLiveCapabilitiesAndKnowledgeBaseIntoCloudAndOnDevicePrompts() {
        val doc = KnowledgeDoc(
            fileName = "01_app_capabilities.md",
            title = "Built-In Capabilities",
            content = KnowledgeBaseManager.DEFAULT_GUIDES["01_app_capabilities.md"]!!,
            enabled = true,
            lastModifiedMs = 0L,
            sizeBytes = 500L
        )
        val kbBlock = KnowledgeBaseManager.buildPromptBlock(listOf(doc), maxChars = 2500)
        assertTrue(kbBlock.contains("Assistant Knowledge Base"))
        assertTrue(kbBlock.contains("read_screen"))

        val fullPrompt = AssistantTools.systemPrompt(
            defaultOsmAndProfile = "car",
            knowledgeBaseBlock = kbBlock,
            liveCapabilities = AssistantTools.LiveAppCapabilities(
                accessibilityConnected = true,
                foregroundPackage = "com.spotify.music",
                osmandInstalled = true,
                osmandFavoriteCount = 7,
                porterAvailable = true,
                porterIdentity = "ADB Shell (UID 2000)",
                knowledgeDocCount = 2
            )
        )
        assertTrue(fullPrompt.contains("Screen Vision & UI Control"))
        assertTrue(fullPrompt.contains("ENABLED ✓"))
        assertTrue(fullPrompt.contains("com.spotify.music"))
        assertTrue(fullPrompt.contains("7 synced OsmAnd favorites"))

        // Even on a general question with zero tools triggered, on-device prompt MUST include Live Capabilities + Knowledge!
        val compactPrompt = OnDeviceToolProtocol.buildCompactSystemPrompt(
            baseSystemInstruction = fullPrompt,
            latestUserText = "Can you see my screen and control my apps?"
        )
        assertTrue(compactPrompt.contains("Live Device & App Capabilities"))
        assertTrue(compactPrompt.contains("Assistant Knowledge Base"))
    }

    @Test
    fun searchesKnowledgeDocsByKeywords() {
        val docs = KnowledgeBaseManager.DEFAULT_GUIDES.map { (name, body) ->
            KnowledgeDoc(name, KnowledgeBaseManager.extractTitle(name, body), body, true, 0L, body.length.toLong())
        }
        val hits = KnowledgeBaseManager.searchDocs(docs, "read screen tap button")
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.any { it.second.contains("read_screen") })
    }
}

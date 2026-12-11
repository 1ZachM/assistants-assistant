package com.assistant.gemini.ai

import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceToolProtocolTest {

    @Test
    fun normalConversationPromptContainsNoToolSchemasOrOsmAnd() {
        val prompt = OnDeviceToolProtocol.buildCompactSystemPrompt(
            baseSystemInstruction = "base",
            latestUserText = "Hey, how are you doing today?"
        )
        assertFalse(prompt.contains("navigate_osmand"))
        assertFalse(prompt.contains("toggle_flashlight"))
        assertTrue(prompt.contains("Do NOT output JSON"))
    }

    @Test
    fun rejectsHallucinatedOsmAndToolCallOnNormalChat() {
        val hallucinated = """{"tool":"navigate_osmand","args":{"destination":"hello"}}"""
        val reply = OnDeviceToolProtocol.parseModelOutput(
            rawOutput = hallucinated,
            latestUserText = "Hello, tell me a joke"
        )
        assertTrue(reply is AiReply.Text)
        assertFalse(reply is AiReply.ToolCalls)
    }

    @Test
    fun allowsOsmAndToolCallWhenUserExplicitlyAsksForNavigation() {
        val raw = """{"tool":"navigate_osmand","args":{"destination":"Central Park","profile":"car"}}"""
        val reply = OnDeviceToolProtocol.parseModelOutput(
            rawOutput = raw,
            latestUserText = "Navigate to Central Park with OsmAnd"
        )
        assertTrue(reply is AiReply.ToolCalls)
        val call = (reply as AiReply.ToolCalls).calls.first()
        assertEquals(AssistantTools.TOOL_NAVIGATE_OSMAND, call.name)
        assertEquals("Central Park", call.args["destination"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesRawJsonToolCallFromOnDeviceModel() {
        val raw = """{"tool":"toggle_flashlight","args":{"enabled":true}}"""
        val reply = OnDeviceToolProtocol.parseModelOutput(
            rawOutput = raw,
            latestUserText = "Turn on the flashlight"
        )
        assertTrue(reply is AiReply.ToolCalls)
        val call = (reply as AiReply.ToolCalls).calls.first()
        assertEquals(AssistantTools.TOOL_TOGGLE_FLASHLIGHT, call.name)
        assertTrue(call.args["enabled"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun parsesFencedJsonToolCallAndStripsThinkBlock() {
        val raw = """
            <think>The user wants to open Spotify, so I should call open_app.</think>
            ```json
            {"tool": "open_app", "args": {"app_name": "Spotify"}}
            ```
        """.trimIndent()
        val reply = OnDeviceToolProtocol.parseModelOutput(
            rawOutput = raw,
            latestUserText = "Open Spotify"
        )
        assertTrue(reply is AiReply.ToolCalls)
        val call = (reply as AiReply.ToolCalls).calls.first()
        assertEquals(AssistantTools.TOOL_OPEN_APP, call.name)
        assertEquals("Spotify", call.args["app_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun ignoresUnknownToolNameAndReturnsPlainText() {
        val raw = """{"tool":"nonexistent_tool","args":{}}"""
        val reply = OnDeviceToolProtocol.parseModelOutput(raw, "Open Spotify")
        assertTrue(reply is AiReply.Text)
    }

    @Test
    fun returnsPlainTextAfterStrippingThinkingBlock() {
        val raw = "<thought>Simple greeting</thought>Hello! How can I help you today?"
        val reply = OnDeviceToolProtocol.parseModelOutput(raw, "Hi")
        assertEquals(AiReply.Text("Hello! How can I help you today?"), reply)
    }

    @Test
    fun buildsCompactTranscriptWithOnlyRelevantTool() {
        val prompt = OnDeviceToolProtocol.buildSinglePromptTranscript(
            systemInstruction = "base",
            history = listOf(
                AiTurn.User("Turn on the flashlight")
            )
        )
        assertTrue(prompt.contains("toggle_flashlight"))
        assertFalse(prompt.contains("navigate_osmand"))
        assertTrue(prompt.contains("User: Turn on the flashlight"))
        assertTrue(prompt.endsWith("Assistant:"))
    }

    @Test
    fun preservesLearnedMemoriesInCompactPromptWithoutInjectingOsmAnd() {
        val base = """
            ### Learned User Preferences, Aliases & Rules (persistent onboard memory):
            - [CONTACT_ALIAS] Mander is Amanda on Telegram
            - [ROUTING_PREF] Prefer motorcycle profile in OsmAnd

            You are an Android voice phone assistant.
        """.trimIndent()

        val prompt = OnDeviceToolProtocol.buildCompactSystemPrompt(
            baseSystemInstruction = base,
            latestUserText = "Good morning!"
        )
        assertTrue(prompt.contains("Mander is Amanda on Telegram"))
        assertFalse(prompt.contains("navigate_osmand"))
        assertTrue(prompt.contains("Do NOT output JSON"))
    }
}

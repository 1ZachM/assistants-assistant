package com.assistant.gemini.ai

import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceToolProtocolTest {

    @Test
    fun parsesRawJsonToolCallFromOnDeviceModel() {
        val raw = """{"tool":"toggle_flashlight","args":{"enabled":true}}"""
        val reply = OnDeviceToolProtocol.parseModelOutput(raw)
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
        val reply = OnDeviceToolProtocol.parseModelOutput(raw)
        assertTrue(reply is AiReply.ToolCalls)
        val call = (reply as AiReply.ToolCalls).calls.first()
        assertEquals(AssistantTools.TOOL_OPEN_APP, call.name)
        assertEquals("Spotify", call.args["app_name"]?.jsonPrimitive?.content)
    }

    @Test
    fun ignoresUnknownToolNameAndReturnsPlainText() {
        val raw = """{"tool":"nonexistent_tool","args":{}}"""
        val reply = OnDeviceToolProtocol.parseModelOutput(raw)
        assertTrue(reply is AiReply.Text)
    }

    @Test
    fun returnsPlainTextAfterStrippingThinkingBlock() {
        val raw = "<thought>Simple greeting</thought>Hello! How can I help you today?"
        val reply = OnDeviceToolProtocol.parseModelOutput(raw)
        assertEquals(AiReply.Text("Hello! How can I help you today?"), reply)
    }

    @Test
    fun buildsCompactTranscriptWithRecentHistory() {
        val prompt = OnDeviceToolProtocol.buildSinglePromptTranscript(
            systemInstruction = "base",
            history = listOf(
                AiTurn.User("Turn on the flashlight")
            )
        )
        assertTrue(prompt.contains("toggle_flashlight"))
        assertTrue(prompt.contains("User: Turn on the flashlight"))
        assertTrue(prompt.endsWith("Assistant:"))
    }
}

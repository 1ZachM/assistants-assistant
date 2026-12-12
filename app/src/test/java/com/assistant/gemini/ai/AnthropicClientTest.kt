package com.assistant.gemini.ai

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicClientTest {

    private val client = AnthropicClient()

    @Test
    fun buildRequestJsonEncodesSystemToolsToolUseAndToolResult() {
        val toolArgs = buildJsonObject { put("destination", "Portland, OR") }
        val toolResultPayload = buildJsonObject { put("ok", true) }
        val history = listOf(
            AiTurn.User("Navigate to Portland"),
            AiTurn.AssistantToolCalls(
                text = "Starting navigation.",
                calls = listOf(AiToolCall(id = "toolu_123", name = "navigate_osmand", args = toolArgs))
            ),
            AiTurn.ToolResult(
                toolCallId = "toolu_123",
                toolName = "navigate_osmand",
                payload = toolResultPayload
            )
        )

        val request = client.buildRequestJson(
            model = "claude-sonnet-4-5",
            systemInstruction = "Be concise.",
            history = history,
            includeTools = true
        )

        assertEquals("claude-sonnet-4-5", request["model"]?.jsonPrimitive?.content)
        assertEquals("Be concise.", request["system"]?.jsonPrimitive?.content)
        val tools = request["tools"]!!.jsonArray
        assertTrue(tools.any { it.jsonObject["name"]?.jsonPrimitive?.content == "run_custom_app_action" })

        val messages = request["messages"]!!.jsonArray
        assertEquals(3, messages.size)
        assertEquals("assistant", messages[1].jsonObject["role"]?.jsonPrimitive?.content)
        val assistantContent = messages[1].jsonObject["content"]!!.jsonArray
        assertEquals("tool_use", assistantContent[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("toolu_123", assistantContent[1].jsonObject["id"]?.jsonPrimitive?.content)

        val resultContent = messages[2].jsonObject["content"]!!.jsonArray
        assertEquals("tool_result", resultContent[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("toolu_123", resultContent[0].jsonObject["tool_use_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun parseMessagesResponseHandlesTextAndToolUseBlocks() {
        val textReply = client.parseMessagesResponse(
            """{"content":[{"type":"text","text":"All set!"}]}"""
        )
        assertTrue(textReply is AiReply.Text)
        assertEquals("All set!", (textReply as AiReply.Text).text)

        val toolReply = client.parseMessagesResponse(
            """
            {
              "content": [
                {"type": "text", "text": "Opening Spotify."},
                {
                  "type": "tool_use",
                  "id": "toolu_99",
                  "name": "run_custom_app_action",
                  "input": {"app": "Spotify", "action": "Search & Play on Spotify"}
                }
              ]
            }
            """.trimIndent()
        )
        assertTrue(toolReply is AiReply.ToolCalls)
        val calls = toolReply as AiReply.ToolCalls
        assertEquals("Opening Spotify.", calls.spokenText)
        assertEquals(1, calls.calls.size)
        assertEquals("toolu_99", calls.calls[0].id)
        assertEquals("run_custom_app_action", calls.calls[0].name)
        assertEquals("Spotify", calls.calls[0].args["app"]?.jsonPrimitive?.content)
    }

    @Test
    fun normalizesCustomOpenAiCompatibleEndpoints() {
        assertEquals(
            "http://192.168.1.50:11434/v1/chat/completions",
            AiRouterClient.normalizeChatCompletionsEndpoint("http://192.168.1.50:11434")
        )
        assertEquals(
            "http://192.168.1.50:11434/v1/chat/completions",
            AiRouterClient.normalizeChatCompletionsEndpoint("http://192.168.1.50:11434/v1/")
        )
        assertEquals(
            "https://my-proxy.example/v1/chat/completions",
            AiRouterClient.normalizeChatCompletionsEndpoint("https://my-proxy.example/v1/chat/completions")
        )
        assertEquals("", AiRouterClient.normalizeChatCompletionsEndpoint("   "))
    }
}

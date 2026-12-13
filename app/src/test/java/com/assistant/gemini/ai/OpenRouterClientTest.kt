package com.assistant.gemini.ai

import com.assistant.gemini.gemini.AssistantTools
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRouterClientTest {

    private val client = OpenRouterClient()

    @Test
    fun buildsValidOpenAiCompatibleRequestPayload() {
        val history = listOf(
            AiTurn.User("Text Mander with Telegram: Heading home."),
            AiTurn.AssistantToolCalls(
                calls = listOf(
                    AiToolCall(
                        id = "call_abc",
                        name = AssistantTools.TOOL_SEND_TELEGRAM,
                        args = buildJsonObject {
                            put("recipient", "Mander")
                            put("message", "Heading home.")
                            put("send_immediately", false)
                        }
                    )
                )
            ),
            AiTurn.ToolResult(
                toolCallId = "call_abc",
                toolName = AssistantTools.TOOL_SEND_TELEGRAM,
                payload = buildJsonObject { put("success", true) }
            )
        )

        val payload = client.buildRequestJson(
            model = "google/gemini-2.5-flash",
            systemInstruction = "Test system prompt",
            history = history,
            tools = AssistantTools.buildOpenAiToolsJson()
        )

        assertEquals("google/gemini-2.5-flash", payload["model"]?.jsonPrimitive?.content)
        val messages = payload["messages"]!!.jsonArray
        assertEquals(4, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("user", messages[1].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("assistant", messages[2].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("tool", messages[3].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("call_abc", messages[3].jsonObject["tool_call_id"]?.jsonPrimitive?.content)

        val tools = payload["tools"]!!.jsonArray
        assertEquals(AssistantTools.ALL_DECLARATIONS.size, tools.size)
        assertEquals("function", tools[0].jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesOpenRouterToolCallsResponse() {
        val sampleJson = """
            {
              "id": "gen-123",
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": null,
                    "tool_calls": [
                      {
                        "id": "call_001",
                        "type": "function",
                        "function": {
                          "name": "send_telegram_message",
                          "arguments": "{\"recipient\":\"Mander\",\"message\":\"Heading home. Do you need anything sweetheart?\",\"send_immediately\":false}"
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = client.parseChatCompletionResponse(sampleJson)
        assertTrue(reply is AiReply.ToolCalls)
        val calls = (reply as AiReply.ToolCalls).calls
        assertEquals(1, calls.size)
        assertEquals("call_001", calls[0].id)
        assertEquals("send_telegram_message", calls[0].name)
        assertEquals("Mander", calls[0].args["recipient"]?.jsonPrimitive?.content)
        assertEquals(
            "Heading home. Do you need anything sweetheart?",
            calls[0].args["message"]?.jsonPrimitive?.content
        )
        assertFalse(calls[0].args["send_immediately"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun parsesOpenRouterTextResponse() {
        val sampleJson = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "Starting OsmAnd navigation to Central Park."
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = client.parseChatCompletionResponse(sampleJson)
        assertEquals(AiReply.Text("Starting OsmAnd navigation to Central Park."), reply)
    }

    @Test
    fun derivesModelsEndpointForPocketPalOllamaAndFullUrls() {
        assertEquals(
            "http://127.0.0.1:8080/v1/models",
            OpenRouterClient.deriveModelsEndpoint("http://127.0.0.1:8080/v1")
        )
        assertEquals(
            "http://127.0.0.1:8080/v1/models",
            OpenRouterClient.deriveModelsEndpoint("http://127.0.0.1:8080/v1/")
        )
        assertEquals(
            "http://127.0.0.1:8080/v1/models",
            OpenRouterClient.deriveModelsEndpoint("http://127.0.0.1:8080/v1/chat/completions")
        )
        assertEquals(
            "http://127.0.0.1:8080/v1/models",
            OpenRouterClient.deriveModelsEndpoint("http://127.0.0.1:8080")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/models",
            OpenRouterClient.deriveModelsEndpoint("http://127.0.0.1:11434/v1/models")
        )
    }

    @Test
    fun buildsNoToolsPayloadWithDisableThinkingForPocketPalFallback() {
        val payload = client.buildRequestJson(
            model = "qwen3-4b-gguf",
            systemInstruction = "Compact system prompt",
            history = listOf(AiTurn.User("Turn on the flashlight")),
            tools = kotlinx.serialization.json.JsonArray(emptyList()),
            disableThinking = true
        )
        assertFalse(payload.containsKey("tools"))
        assertFalse(payload.containsKey("tool_choice"))
        val kwargs = payload["chat_template_kwargs"]!!.jsonObject
        assertFalse(kwargs["enable_thinking"]!!.jsonPrimitive.boolean)
    }
}

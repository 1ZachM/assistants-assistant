package com.assistant.gemini.gemini

import com.assistant.gemini.ai.AiReply
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.ai.AiTurn
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiClientParserTest {

    private val client = GeminiClient()

    @Test
    fun parsesTelegramFunctionCallResponse() {
        val sampleJson = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [
                      {
                        "functionCall": {
                          "name": "send_telegram_message",
                          "args": {
                            "recipient": "Mander",
                            "message": "Heading home. Do you need anything sweetheart?",
                            "send_immediately": false
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = client.parseGenerateContentResponse(sampleJson)
        assertTrue(reply is AiReply.ToolCalls)
        val toolCalls = (reply as AiReply.ToolCalls).calls
        assertEquals(1, toolCalls.size)
        assertEquals("send_telegram_message", toolCalls[0].name)
        assertEquals("Mander", toolCalls[0].args["recipient"]?.jsonPrimitive?.content)
        assertEquals(
            "Heading home. Do you need anything sweetheart?",
            toolCalls[0].args["message"]?.jsonPrimitive?.content
        )
        assertFalse(toolCalls[0].args["send_immediately"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun parsesOsmAndFunctionCallResponse() {
        val sampleJson = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [
                      {
                        "functionCall": {
                          "name": "navigate_osmand",
                          "args": {
                            "destination": "Golden Gate Bridge",
                            "profile": "car"
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = client.parseGenerateContentResponse(sampleJson)
        assertTrue(reply is AiReply.ToolCalls)
        val call = (reply as AiReply.ToolCalls).calls.first()
        assertEquals("navigate_osmand", call.name)
        assertEquals("Golden Gate Bridge", call.args["destination"]?.jsonPrimitive?.content)
    }

    @Test
    fun parsesTextResponse() {
        val sampleJson = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [
                      { "text": "What message would you like to send to Mander?" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = client.parseGenerateContentResponse(sampleJson)
        assertEquals(AiReply.Text("What message would you like to send to Mander?"), reply)
    }

    @Test
    fun preservesGemini35ThoughtSignatureAndSkipsThoughtSummaryText() {
        val sampleJson = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [
                      {
                        "text": "Internal reasoning trace that should not be spoken",
                        "thought": true
                      },
                      {
                        "functionCall": {
                          "name": "list_tasker_tasks",
                          "args": {}
                        },
                        "thoughtSignature": "sig_abc123_opaque"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val reply = client.parseGenerateContentResponse(sampleJson)
        assertTrue(reply is AiReply.ToolCalls)
        val toolCallsReply = reply as AiReply.ToolCalls
        assertEquals(null, toolCallsReply.spokenText)
        assertEquals(1, toolCallsReply.calls.size)
        assertEquals("list_tasker_tasks", toolCallsReply.calls[0].name)
        assertEquals("sig_abc123_opaque", toolCallsReply.calls[0].thoughtSignature)

        // Verify request builder replays thoughtSignature verbatim when paired with ToolResult
        val req = client.buildRequestJson(
            systemInstruction = "test",
            history = listOf(
                AiTurn.User("List my Tasker tasks"),
                AiTurn.AssistantToolCalls(toolCallsReply.calls),
                AiTurn.ToolResult(
                    toolCallId = toolCallsReply.calls[0].id,
                    toolName = "list_tasker_tasks",
                    payload = buildJsonObject { put("ok", true) }
                )
            ),
            tools = AssistantTools.buildGeminiToolsJson()
        )
        val reqStr = req.toString()
        assertTrue(reqStr.contains("\"thoughtSignature\":\"sig_abc123_opaque\""))
    }

    @Test
    fun sanitizeHistoryDropsOrphanedPorterToolResultAndDanglingToolCalls() {
        val porterCall = AiToolCall(
            id = "p1",
            name = AssistantTools.TOOL_PORTER_ACTION,
            args = buildJsonObject {}
        )
        val orphanedResult = AiTurn.ToolResult(
            toolCallId = "p0",
            toolName = AssistantTools.TOOL_PORTER_ACTION,
            payload = buildJsonObject { put("ok", true) }
        )
        val history = listOf(
            // Leading orphaned ToolResult (could happen after naive history trim)
            orphanedResult,
            AiTurn.User("Turn on flashlight"),
            // Dangling AssistantToolCalls with no ToolResult (e.g. cancelled confirmation)
            AiTurn.AssistantToolCalls(listOf(porterCall)),
            AiTurn.User("Actually turn off flashlight"),
            // Properly paired tool call + result
            AiTurn.AssistantToolCalls(listOf(porterCall)),
            AiTurn.ToolResult(
                toolCallId = "p1",
                toolName = AssistantTools.TOOL_PORTER_ACTION,
                payload = buildJsonObject { put("ok", true) }
            )
        )

        val clean = GeminiClient.sanitizeHistory(history)
        assertEquals(3, clean.size)
        assertTrue(clean[0] is AiTurn.User)
        assertTrue((clean[0] as AiTurn.User).text.contains("Turn on flashlight"))
        assertTrue((clean[0] as AiTurn.User).text.contains("Actually turn off flashlight"))
        assertTrue(clean[1] is AiTurn.AssistantToolCalls)
        assertTrue(clean[2] is AiTurn.ToolResult)
    }

    @Test
    fun sanitizeHistoryClosesPostToolTurnBeforeNextUserAndStripsTrailingModelTurn() {
        val call = AiToolCall(
            id = "f1",
            name = AssistantTools.TOOL_TOGGLE_FLASHLIGHT,
            args = buildJsonObject {}
        )
        val history = listOf(
            AiTurn.User("Turn on flashlight"),
            AiTurn.AssistantToolCalls(listOf(call)),
            AiTurn.ToolResult(
                toolCallId = "f1",
                toolName = AssistantTools.TOOL_TOGGLE_FLASHLIGHT,
                payload = buildJsonObject { put("ok", true) }
            ),
            // Next user turn arrived after a failed post-tool model reply
            AiTurn.User("Now turn it off"),
            AiTurn.AssistantText("Trailing model turn should be stripped")
        )

        val clean = GeminiClient.sanitizeHistory(history)
        assertEquals(5, clean.size)
        assertTrue(clean[0] is AiTurn.User)
        assertTrue(clean[1] is AiTurn.AssistantToolCalls)
        assertTrue(clean[2] is AiTurn.ToolResult)
        assertTrue(clean[3] is AiTurn.AssistantText)
        assertTrue(clean[4] is AiTurn.User)
        assertEquals("Now turn it off", (clean[4] as AiTurn.User).text)
    }
}

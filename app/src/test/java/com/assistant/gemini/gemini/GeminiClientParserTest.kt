package com.assistant.gemini.gemini

import com.assistant.gemini.ai.AiReply
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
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
}

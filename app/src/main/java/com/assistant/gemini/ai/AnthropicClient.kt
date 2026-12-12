package com.assistant.gemini.ai

import com.assistant.gemini.gemini.AssistantTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Direct Anthropic Claude Messages API client (`/v1/messages`) with native tool calling.
 */
class AnthropicClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun generate(
        apiKey: String,
        model: String,
        systemInstruction: String,
        history: List<AiTurn>,
        includeTools: Boolean = true
    ): AiReply = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiReply.Error(
                "Anthropic Claude API key is missing. Add your key in Settings → AI Provider."
            )
        }

        val payload = buildRequestJson(
            model = model.trim(),
            systemInstruction = systemInstruction,
            history = history,
            includeTools = includeTools
        )

        val request = Request.Builder()
            .url(ENDPOINT)
            .addHeader("x-api-key", apiKey.trim())
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = extractErrorMessage(body)
                    return@withContext AiReply.Error(
                        "Anthropic API error (${response.code}): ${errMsg ?: body.take(220)}"
                    )
                }
                parseMessagesResponse(body)
            }
        } catch (e: Exception) {
            AiReply.Error("Network error contacting Anthropic Claude: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun buildRequestJson(
        model: String,
        systemInstruction: String,
        history: List<AiTurn>,
        includeTools: Boolean = true
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("max_tokens", 1024)
        if (systemInstruction.isNotBlank()) {
            put("system", systemInstruction)
        }
        if (includeTools) {
            put("tools", buildAnthropicToolsJson())
        }
        put(
            "messages",
            buildJsonArray {
                history.forEach { turn ->
                    when (turn) {
                        is AiTurn.User -> add(
                            buildJsonObject {
                                put("role", "user")
                                put("content", turn.text)
                            }
                        )

                        is AiTurn.AssistantText -> add(
                            buildJsonObject {
                                put("role", "assistant")
                                put("content", turn.text)
                            }
                        )

                        is AiTurn.AssistantToolCalls -> add(
                            buildJsonObject {
                                put("role", "assistant")
                                put(
                                    "content",
                                    buildJsonArray {
                                        if (!turn.text.isNullOrBlank()) {
                                            add(
                                                buildJsonObject {
                                                    put("type", "text")
                                                    put("text", turn.text)
                                                }
                                            )
                                        }
                                        turn.calls.forEach { call ->
                                            add(
                                                buildJsonObject {
                                                    put("type", "tool_use")
                                                    put("id", call.id)
                                                    put("name", call.name)
                                                    put("input", call.args)
                                                }
                                            )
                                        }
                                    }
                                )
                            }
                        )

                        is AiTurn.ToolResult -> add(
                            buildJsonObject {
                                put("role", "user")
                                put(
                                    "content",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("type", "tool_result")
                                                put("tool_use_id", turn.toolCallId)
                                                put("content", turn.payload.toString())
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                }
            }
        )
    }

    fun buildAnthropicToolsJson(): JsonArray = buildJsonArray {
        AssistantTools.ALL_DECLARATIONS.forEach { decl ->
            add(
                buildJsonObject {
                    put("name", decl.name)
                    put("description", decl.description)
                    put(
                        "input_schema",
                        buildJsonObject {
                            put("type", "object")
                            put(
                                "properties",
                                buildJsonObject {
                                    decl.params.forEach { param ->
                                        put(
                                            param.name,
                                            buildJsonObject {
                                                put("type", param.type.lowercase())
                                                put("description", param.description)
                                            }
                                        )
                                    }
                                }
                            )
                            val required = decl.params.filter { it.required }
                            if (required.isNotEmpty()) {
                                put(
                                    "required",
                                    buildJsonArray {
                                        required.forEach { add(JsonPrimitive(it.name)) }
                                    }
                                )
                            }
                        }
                    )
                }
            )
        }
    }

    fun parseMessagesResponse(responseJson: String): AiReply {
        return try {
            val root = json.parseToJsonElement(responseJson).jsonObject
            val content = root["content"]?.jsonArray
                ?: return AiReply.Error("Anthropic returned no content blocks.")

            val textParts = mutableListOf<String>()
            val toolCalls = mutableListOf<AiToolCall>()

            content.forEach { blockEl ->
                val block = blockEl.jsonObject
                when (block["type"]?.jsonPrimitive?.contentOrNull) {
                    "text" -> block["text"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { textParts += it }

                    "tool_use" -> {
                        val id = block["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: "claude_${UUID.randomUUID()}"
                        val name = block["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val input = block["input"] as? JsonObject ?: buildJsonObject {}
                        if (name.isNotBlank()) {
                            toolCalls += AiToolCall(id = id, name = name, args = input)
                        }
                    }
                }
            }

            val combinedText = textParts.joinToString("\n").trim().takeIf { it.isNotBlank() }
            if (toolCalls.isNotEmpty()) {
                AiReply.ToolCalls(calls = toolCalls, spokenText = combinedText)
            } else if (!combinedText.isNullOrBlank()) {
                AiReply.Text(combinedText)
            } else {
                AiReply.Error("Anthropic returned an empty response.")
            }
        } catch (e: Exception) {
            AiReply.Error("Failed to parse Anthropic response: ${e.message}")
        }
    }

    private fun extractErrorMessage(body: String): String? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    companion object {
        const val ENDPOINT = "https://api.anthropic.com/v1/messages"
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

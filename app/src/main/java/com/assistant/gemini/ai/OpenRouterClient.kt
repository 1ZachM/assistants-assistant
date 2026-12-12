package com.assistant.gemini.ai

import com.assistant.gemini.gemini.AssistantTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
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
 * OpenRouter Chat Completions client (OpenAI-compatible) supporting function/tool calling
 * across Gemini, Claude, GPT, Llama, and other models using a single OpenRouter API token.
 */
class OpenRouterClient(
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
        tools: JsonArray = AssistantTools.buildOpenAiToolsJson(),
        endpoint: String = OPENROUTER_ENDPOINT,
        providerLabel: String = "OpenRouter",
        includeTools: Boolean = true,
        requireApiKey: Boolean = true,
        extraHeaders: Map<String, String> = mapOf(
            "HTTP-Referer" to "https://github.com/1ZachM/assistants-assistant",
            "X-Title" to "Assistant's Assistant"
        )
    ): AiReply = withContext(Dispatchers.IO) {
        if (requireApiKey && apiKey.isBlank()) {
            return@withContext AiReply.Error(
                "$providerLabel API key is missing. Add your key in Settings → AI Provider."
            )
        }
        val cleanEndpoint = endpoint.trim()
        if (!cleanEndpoint.startsWith("http://") && !cleanEndpoint.startsWith("https://")) {
            return@withContext AiReply.Error(
                "Invalid $providerLabel endpoint URL. Use http:// or https://."
            )
        }

        val requestPayload = buildRequestJson(
            model = model.trim(),
            systemInstruction = systemInstruction,
            history = history,
            tools = if (includeTools) tools else JsonArray(emptyList())
        )

        val builder = Request.Builder()
            .url(cleanEndpoint)
            .addHeader("Content-Type", "application/json")

        if (apiKey.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
        }
        extraHeaders.forEach { (k, v) -> builder.addHeader(k, v) }

        val request = builder
            .post(requestPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiError = extractErrorMessage(bodyString)
                    return@withContext AiReply.Error(
                        "$providerLabel API error (${response.code}): ${apiError ?: bodyString.take(220)}"
                    )
                }
                parseChatCompletionResponse(bodyString)
            }
        } catch (e: Exception) {
            AiReply.Error("Network error contacting $providerLabel: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun buildRequestJson(
        model: String,
        systemInstruction: String,
        history: List<AiTurn>,
        tools: JsonArray
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("temperature", JsonPrimitive(0.2))
        if (tools.isNotEmpty()) {
            put("tool_choice", "auto")
            put("tools", tools)
        }
        put(
            "messages",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("role", "system")
                        put("content", systemInstruction)
                    }
                )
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
                                if (turn.text.isNullOrBlank()) {
                                    put("content", JsonNull)
                                } else {
                                    put("content", turn.text)
                                }
                                put(
                                    "tool_calls",
                                    buildJsonArray {
                                        turn.calls.forEach { call ->
                                            add(
                                                buildJsonObject {
                                                    put("id", call.id)
                                                    put("type", "function")
                                                    put(
                                                        "function",
                                                        buildJsonObject {
                                                            put("name", call.name)
                                                            put("arguments", call.args.toString())
                                                        }
                                                    )
                                                }
                                            )
                                        }
                                    }
                                )
                            }
                        )

                        is AiTurn.ToolResult -> add(
                            buildJsonObject {
                                put("role", "tool")
                                put("tool_call_id", turn.toolCallId)
                                put("name", turn.toolName)
                                put("content", turn.payload.toString())
                            }
                        )
                    }
                }
            }
        )
    }

    fun parseChatCompletionResponse(responseJson: String): AiReply {
        return try {
            val root = json.parseToJsonElement(responseJson).jsonObject
            val choices = root["choices"]?.jsonArray
            val firstChoice = choices?.firstOrNull()?.jsonObject
                ?: return AiReply.Error("OpenRouter returned no choices.")

            val message = firstChoice["message"]?.jsonObject
                ?: return AiReply.Error("OpenRouter returned an empty message.")

            val textContent = message["content"]?.let { el ->
                if (el is JsonNull) null else el.jsonPrimitive.contentOrNull?.trim()
            }?.takeIf { it.isNotBlank() }

            val rawToolCalls = message["tool_calls"]?.let { el ->
                if (el is JsonArray) el else null
            }

            val parsedCalls = mutableListOf<AiToolCall>()
            rawToolCalls?.forEach { item ->
                val callObj = item.jsonObject
                val id = callObj["id"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: "or_${UUID.randomUUID()}"
                val fnObj = callObj["function"]?.jsonObject ?: return@forEach
                val name = fnObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val argsRaw = fnObj["arguments"]
                val argsObj = when {
                    argsRaw is JsonObject -> argsRaw
                    argsRaw != null -> {
                        val str = argsRaw.jsonPrimitive.contentOrNull.orEmpty()
                        runCatching { json.parseToJsonElement(str).jsonObject }
                            .getOrElse { buildJsonObject {} }
                    }

                    else -> buildJsonObject {}
                }
                if (name.isNotBlank()) {
                    parsedCalls += AiToolCall(id = id, name = name, args = argsObj)
                }
            }

            if (parsedCalls.isNotEmpty()) {
                AiReply.ToolCalls(calls = parsedCalls, spokenText = textContent)
            } else if (!textContent.isNullOrBlank()) {
                AiReply.Text(textContent)
            } else {
                AiReply.Error("OpenRouter response contained neither text nor tool calls.")
            }
        } catch (e: Exception) {
            AiReply.Error("Failed to parse OpenRouter response: ${e.message}")
        }
    }

    private fun extractErrorMessage(body: String): String? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    companion object {
        const val OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

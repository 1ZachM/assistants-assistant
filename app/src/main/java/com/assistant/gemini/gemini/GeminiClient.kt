package com.assistant.gemini.gemini

import com.assistant.gemini.ai.AiReply
import com.assistant.gemini.ai.AiToolCall
import com.assistant.gemini.ai.AiTurn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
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

class GeminiClient(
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
        tools: JsonArray = AssistantTools.buildGeminiToolsJson()
    ): AiReply = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiReply.Error(
                "Gemini API key is missing. Add your key in Settings or switch to OpenRouter."
            )
        }

        val requestPayload = buildRequestJson(systemInstruction, history, tools)
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${model.trim()}:generateContent"

        val maxAttempts = 2
        var lastError: AiReply.Error? = null

        for (attempt in 1..maxAttempts) {
            val request = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", apiKey.trim())
                .addHeader("Content-Type", "application/json")
                .post(requestPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val bodyString = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val apiError = extractErrorMessage(bodyString)
                        val err = AiReply.Error(
                            "Gemini API error (${response.code}): ${apiError ?: bodyString.take(200)}"
                        )
                        val transientHttp = response.code == 503 || response.code == 429 || response.code == 500
                        if (transientHttp && attempt < maxAttempts) {
                            lastError = err
                            delay(900L)
                            return@use
                        }
                        return@withContext err
                    }
                    val parsed = parseGenerateContentResponse(bodyString)
                    val isTransientEmpty = parsed is AiReply.Error &&
                        parsed.message.contains("empty response", ignoreCase = true)
                    if (isTransientEmpty && attempt < maxAttempts) {
                        lastError = parsed as AiReply.Error
                        delay(500L)
                        return@use
                    }
                    return@withContext parsed
                }
            } catch (e: Exception) {
                val err = AiReply.Error("Network error contacting Gemini: ${e.message ?: e.javaClass.simpleName}")
                if (attempt < maxAttempts) {
                    lastError = err
                    delay(700L)
                } else {
                    return@withContext err
                }
            }
        }
        lastError ?: AiReply.Error("Gemini request failed.")
    }

    fun buildRequestJson(
        systemInstruction: String,
        history: List<AiTurn>,
        tools: JsonArray
    ): JsonObject {
        val cleanHistory = sanitizeHistory(history)
        return buildJsonObject {
            put(
                "system_instruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", systemInstruction) })
                        }
                    )
                }
            )
            put(
                "contents",
                buildJsonArray {
                    var i = 0
                    while (i < cleanHistory.size) {
                        when (val turn = cleanHistory[i]) {
                            is AiTurn.User -> {
                                add(
                                    buildJsonObject {
                                        put("role", "user")
                                        put(
                                            "parts",
                                            buildJsonArray { add(buildJsonObject { put("text", turn.text) }) }
                                        )
                                    }
                                )
                                i++
                            }

                            is AiTurn.AssistantText -> {
                                add(
                                    buildJsonObject {
                                        put("role", "model")
                                        put(
                                            "parts",
                                            buildJsonArray {
                                                add(
                                                    buildJsonObject {
                                                        put("text", turn.text)
                                                        if (!turn.thoughtSignature.isNullOrBlank()) {
                                                            put("thoughtSignature", turn.thoughtSignature)
                                                        }
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                                i++
                            }

                            is AiTurn.AssistantToolCalls -> {
                                add(
                                    buildJsonObject {
                                        put("role", "model")
                                        put(
                                            "parts",
                                            buildJsonArray {
                                                if (!turn.text.isNullOrBlank()) {
                                                    add(buildJsonObject { put("text", turn.text) })
                                                }
                                                turn.calls.forEachIndexed { idx, call ->
                                                    add(
                                                        buildJsonObject {
                                                            put(
                                                                "functionCall",
                                                                buildJsonObject {
                                                                    put("name", call.name)
                                                                    put("args", call.args)
                                                                }
                                                            )
                                                            val sig = call.thoughtSignature
                                                            if (!sig.isNullOrBlank()) {
                                                                put("thoughtSignature", sig)
                                                            } else if (idx == 0) {
                                                                put("thoughtSignature", SKIP_THOUGHT_SIGNATURE_VALIDATOR)
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    }
                                )
                                i++
                            }

                            is AiTurn.ToolResult -> {
                                val groupedParts = buildJsonArray {
                                    while (i < cleanHistory.size && cleanHistory[i] is AiTurn.ToolResult) {
                                        val res = cleanHistory[i] as AiTurn.ToolResult
                                        add(
                                            buildJsonObject {
                                                put(
                                                    "functionResponse",
                                                    buildJsonObject {
                                                        put("name", res.toolName)
                                                        put("response", res.payload)
                                                    }
                                                )
                                            }
                                        )
                                        i++
                                    }
                                }
                                add(
                                    buildJsonObject {
                                        put("role", "user")
                                        put("parts", groupedParts)
                                    }
                                )
                            }
                        }
                    }
                }
            )
            put("tools", tools)
        }
    }

    fun parseGenerateContentResponse(responseJson: String): AiReply {
        return try {
            val root = json.parseToJsonElement(responseJson).jsonObject
            val candidates = root["candidates"]?.jsonArray
            val firstCandidate = candidates?.firstOrNull()?.jsonObject
                ?: return AiReply.Error("Gemini returned no candidates.")

            val finishReason = firstCandidate["finishReason"]?.jsonPrimitive?.contentOrNull
            val content = firstCandidate["content"]?.jsonObject
            val parts = content?.get("parts")?.jsonArray
                ?: return AiReply.Error(
                    if (!finishReason.isNullOrBlank()) {
                        "Gemini returned an empty response (finishReason=$finishReason)."
                    } else {
                        "Gemini returned an empty response."
                    }
                )

            val toolCalls = mutableListOf<AiToolCall>()
            val textSnippets = mutableListOf<String>()
            var lastTextThoughtSignature: String? = null

            for (element in parts) {
                val partObj = element.jsonObject
                val isThoughtSummary = partObj["thought"]?.jsonPrimitive?.booleanOrNull == true
                val thoughtSig = partObj["thoughtSignature"]?.jsonPrimitive?.contentOrNull
                    ?: partObj["thought_signature"]?.jsonPrimitive?.contentOrNull

                val fnCall = partObj["functionCall"]?.jsonObject
                if (fnCall != null) {
                    val name = fnCall["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val args = fnCall["args"]?.jsonObject ?: buildJsonObject {}
                    val id = fnCall["id"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                        ?: "gemini_${UUID.randomUUID()}"
                    if (name.isNotBlank()) {
                        toolCalls += AiToolCall(
                            id = id,
                            name = name,
                            args = args,
                            thoughtSignature = thoughtSig
                        )
                    }
                }

                val text = partObj["text"]?.jsonPrimitive?.contentOrNull
                if (!text.isNullOrBlank() && !isThoughtSummary) {
                    textSnippets += text.trim()
                    if (!thoughtSig.isNullOrBlank()) {
                        lastTextThoughtSignature = thoughtSig
                    }
                }
            }

            if (toolCalls.isNotEmpty()) {
                AiReply.ToolCalls(
                    calls = toolCalls,
                    spokenText = textSnippets.joinToString(" ").ifBlank { null }
                )
            } else {
                val combined = textSnippets.joinToString("\n").trim()
                if (combined.isNotEmpty()) {
                    AiReply.Text(combined, thoughtSignature = lastTextThoughtSignature)
                } else {
                    AiReply.Error(
                        if (!finishReason.isNullOrBlank()) {
                            "Gemini returned no text or tool calls (finishReason=$finishReason)."
                        } else {
                            "Gemini response contained neither text nor tool calls."
                        }
                    )
                }
            }
        } catch (e: Exception) {
            AiReply.Error("Failed to parse Gemini response: ${e.message}")
        }
    }

    private fun extractErrorMessage(body: String): String? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val SKIP_THOUGHT_SIGNATURE_VALIDATOR = "skip_thought_signature_validator"

        /**
         * Enforces strict Gemini 3.5+/4 turn-ordering invariants so cancelled confirmations,
         * prior API errors, or history trimming can NEVER cause HTTP 400 turn-order rejections:
         * 1. Conversation starts with a User turn.
         * 2. Every AssistantToolCalls turn is immediately preceded by User or ToolResult AND
         *    immediately followed by matching ToolResult(s); incomplete pairs are dropped cleanly.
         * 3. Orphaned ToolResult turns without a preceding AssistantToolCalls are dropped.
         * 4. Consecutive User turns are merged with a newline so model/user alternation holds.
         * 5. Trailing model turns (AssistantText / AssistantToolCalls) are stripped.
         */
        fun sanitizeHistory(history: List<AiTurn>): List<AiTurn> {
            val out = mutableListOf<AiTurn>()
            var i = 0
            while (i < history.size) {
                when (val turn = history[i]) {
                    is AiTurn.User -> {
                        when (val last = out.lastOrNull()) {
                            is AiTurn.User -> {
                                out[out.lastIndex] = AiTurn.User("${last.text}\n${turn.text}")
                            }

                            is AiTurn.ToolResult -> {
                                // Previous post-tool model reply failed; close the tool turn so
                                // two role="user" messages never appear back-to-back.
                                out += AiTurn.AssistantText("Done.")
                                out += turn
                            }

                            else -> {
                                out += turn
                            }
                        }
                        i++
                    }

                    is AiTurn.AssistantText -> {
                        val last = out.lastOrNull()
                        if (last is AiTurn.User || last is AiTurn.ToolResult) {
                            out += turn
                        }
                        i++
                    }

                    is AiTurn.AssistantToolCalls -> {
                        val last = out.lastOrNull()
                        // Collect immediately following ToolResults
                        val results = mutableListOf<AiTurn.ToolResult>()
                        var j = i + 1
                        while (j < history.size && history[j] is AiTurn.ToolResult) {
                            results += history[j] as AiTurn.ToolResult
                            j++
                        }

                        val validPredecessor = last is AiTurn.User || last is AiTurn.ToolResult
                        val namesMatch = results.size == turn.calls.size &&
                            results.zip(turn.calls).all { (res, call) -> res.toolName == call.name }
                        if (validPredecessor && turn.calls.isNotEmpty() && namesMatch) {
                            out += turn
                            out.addAll(results)
                        }
                        // Advance past both the tool calls and their paired (or orphaned) results
                        i = j
                    }

                    is AiTurn.ToolResult -> {
                        // Orphaned ToolResult with no preceding AssistantToolCalls — skip
                        i++
                    }
                }
            }

            // Gemini 3.5+/4 rejects requests ending with a model turn
            while (out.isNotEmpty() && (out.last() is AiTurn.AssistantText || out.last() is AiTurn.AssistantToolCalls)) {
                out.removeAt(out.lastIndex)
            }
            return out
        }
    }
}

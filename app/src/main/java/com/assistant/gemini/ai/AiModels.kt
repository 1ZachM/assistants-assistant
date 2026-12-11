package com.assistant.gemini.ai

import kotlinx.serialization.json.JsonObject

enum class AiProvider(val label: String, val subtitle: String) {
    GEMINI(
        label = "Gemini (Cloud)",
        subtitle = "Direct Google AI Studio API key (aistudio.google.com)"
    ),
    OPENROUTER(
        label = "OpenRouter",
        subtitle = "Unified API key for Gemini, Claude, GPT, Llama, and 200+ models"
    ),
    GEMINI_NANO(
        label = "Gemini Nano (Device)",
        subtitle = "Built-in Pixel 9+ / AICore on-device model — 100% offline, no API key"
    ),
    LOCAL_OFFLINE(
        label = "Offline Model",
        subtitle = "Downloadable open-weight models (Qwen3, Gemma 4) for any Android phone"
    )
}

data class AiToolCall(
    val id: String,
    val name: String,
    val args: JsonObject,
    val thoughtSignature: String? = null
)

sealed class AiTurn {
    data class User(val text: String) : AiTurn()
    data class AssistantText(
        val text: String,
        val thoughtSignature: String? = null
    ) : AiTurn()

    data class AssistantToolCalls(
        val calls: List<AiToolCall>,
        val text: String? = null
    ) : AiTurn()

    data class ToolResult(
        val toolCallId: String,
        val toolName: String,
        val payload: JsonObject
    ) : AiTurn()
}

sealed class AiReply {
    data class ToolCalls(
        val calls: List<AiToolCall>,
        val spokenText: String? = null
    ) : AiReply()

    data class Text(
        val text: String,
        val thoughtSignature: String? = null
    ) : AiReply()

    data class Error(val message: String) : AiReply()
}

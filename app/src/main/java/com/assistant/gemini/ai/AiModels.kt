package com.assistant.gemini.ai

import kotlinx.serialization.json.JsonObject

enum class AiProvider(val label: String, val subtitle: String) {
    GEMINI(
        label = "Gemini (Google)",
        subtitle = "Direct Google AI Studio API key (aistudio.google.com)"
    ),
    OPENAI(
        label = "ChatGPT (OpenAI)",
        subtitle = "Direct OpenAI API key for GPT-5, GPT-4.1, GPT-4o & o4-mini (platform.openai.com)"
    ),
    XAI(
        label = "Grok (xAI)",
        subtitle = "Direct xAI API key for Grok 4 & Grok 3 models (console.x.ai)"
    ),
    ANTHROPIC(
        label = "Claude (Anthropic)",
        subtitle = "Direct Anthropic API key for Claude Sonnet, Opus & Haiku (console.anthropic.com)"
    ),
    OPENROUTER(
        label = "OpenRouter",
        subtitle = "Unified API key for Gemini, Claude, GPT, Grok, Llama & 200+ models"
    ),
    DEEPSEEK(
        label = "DeepSeek",
        subtitle = "Direct DeepSeek API key for DeepSeek-V3 Chat & R1 Reasoner (platform.deepseek.com)"
    ),
    PERPLEXITY(
        label = "Perplexity",
        subtitle = "Direct Perplexity API key for Sonar web-grounded models (perplexity.ai)"
    ),
    MISTRAL(
        label = "Mistral AI",
        subtitle = "Direct Mistral API key for Mistral Large & Small models (console.mistral.ai)"
    ),
    CUSTOM_OPENAI(
        label = "Custom / Ollama",
        subtitle = "Any OpenAI-compatible server (Ollama, LM Studio, vLLM, LocalAI, Groq, Together)"
    ),
    GEMINI_NANO(
        label = "Gemini Nano (Device)",
        subtitle = "Built-in Pixel 9+ / AICore on-device model — 100% offline, no API key"
    ),
    LOCAL_OFFLINE(
        label = "Offline Model",
        subtitle = "Downloadable open-weight models (Gemma 4 E4B/E2B, Qwen3) for any Android phone"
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

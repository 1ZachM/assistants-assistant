package com.assistant.gemini.ai

import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.GeminiClient

/**
 * Routes AI inference requests to Google AI Studio (Cloud Gemini), OpenRouter,
 * On-Device Gemini Nano (AICore), or Downloadable Offline Models (LiteRT-LM)
 * based on the user's selected [AiProvider].
 */
class AiRouterClient(
    private val preferences: AppPreferences,
    private val geminiClient: GeminiClient = GeminiClient(),
    private val openRouterClient: OpenRouterClient = OpenRouterClient(),
    private val anthropicClient: AnthropicClient = AnthropicClient(),
    private val geminiNanoClient: GeminiNanoClient? = null,
    private val localLiteRtClient: LocalLiteRtClient? = null
) {
    suspend fun generate(
        systemInstruction: String,
        history: List<AiTurn>
    ): AiReply = when (preferences.aiProvider) {
        AiProvider.GEMINI -> geminiClient.generate(
            apiKey = preferences.geminiApiKey,
            model = preferences.geminiModel,
            systemInstruction = systemInstruction,
            history = history
        )

        AiProvider.OPENAI -> openRouterClient.generate(
            apiKey = preferences.openAiApiKey,
            model = preferences.openAiModel,
            systemInstruction = systemInstruction,
            history = history,
            endpoint = OPENAI_ENDPOINT,
            providerLabel = "OpenAI (ChatGPT)",
            extraHeaders = emptyMap()
        )

        AiProvider.XAI -> openRouterClient.generate(
            apiKey = preferences.xaiApiKey,
            model = preferences.xaiModel,
            systemInstruction = systemInstruction,
            history = history,
            endpoint = XAI_ENDPOINT,
            providerLabel = "xAI (Grok)",
            extraHeaders = emptyMap()
        )

        AiProvider.ANTHROPIC -> anthropicClient.generate(
            apiKey = preferences.anthropicApiKey,
            model = preferences.anthropicModel,
            systemInstruction = systemInstruction,
            history = history
        )

        AiProvider.OPENROUTER -> openRouterClient.generate(
            apiKey = preferences.openRouterApiKey,
            model = preferences.openRouterModel,
            systemInstruction = systemInstruction,
            history = history
        )

        AiProvider.DEEPSEEK -> openRouterClient.generate(
            apiKey = preferences.deepSeekApiKey,
            model = preferences.deepSeekModel,
            systemInstruction = systemInstruction,
            history = history,
            endpoint = DEEPSEEK_ENDPOINT,
            providerLabel = "DeepSeek",
            extraHeaders = emptyMap()
        )

        AiProvider.PERPLEXITY -> openRouterClient.generate(
            apiKey = preferences.perplexityApiKey,
            model = preferences.perplexityModel,
            systemInstruction = systemInstruction,
            history = history,
            endpoint = PERPLEXITY_ENDPOINT,
            providerLabel = "Perplexity",
            includeTools = false,
            extraHeaders = emptyMap()
        )

        AiProvider.MISTRAL -> openRouterClient.generate(
            apiKey = preferences.mistralApiKey,
            model = preferences.mistralModel,
            systemInstruction = systemInstruction,
            history = history,
            endpoint = MISTRAL_ENDPOINT,
            providerLabel = "Mistral AI",
            extraHeaders = emptyMap()
        )

        AiProvider.CUSTOM_OPENAI -> {
            val normalizedUrl = normalizeChatCompletionsEndpoint(preferences.customOpenAiBaseUrl)
            openRouterClient.generate(
                apiKey = preferences.customOpenAiApiKey,
                model = preferences.customOpenAiModel,
                systemInstruction = systemInstruction,
                history = history,
                endpoint = normalizedUrl,
                providerLabel = "Custom / Local AI",
                requireApiKey = false,
                allowToolProtocolFallback = true,
                extraHeaders = emptyMap()
            )
        }

        AiProvider.GEMINI_NANO -> geminiNanoClient?.generate(
            systemInstruction = systemInstruction,
            history = history
        ) ?: AiReply.Error("On-device Gemini Nano client is not initialized.")

        AiProvider.LOCAL_OFFLINE -> localLiteRtClient?.generate(
            systemInstruction = systemInstruction,
            history = history
        ) ?: AiReply.Error("Offline local model engine is not initialized.")
    }

    /**
     * Lightweight single-turn text completion used by background memory extraction.
     */
    suspend fun generatePlainText(
        systemPrompt: String,
        userPrompt: String
    ): String? = when (preferences.aiProvider) {
        AiProvider.LOCAL_OFFLINE -> localLiteRtClient?.generateRawText(systemPrompt, userPrompt)
        AiProvider.ANTHROPIC -> {
            val reply = anthropicClient.generate(
                apiKey = preferences.anthropicApiKey,
                model = preferences.anthropicModel,
                systemInstruction = systemPrompt,
                history = listOf(AiTurn.User(userPrompt)),
                includeTools = false
            )
            (reply as? AiReply.Text)?.text
        }
        else -> {
            val reply = generate(
                systemInstruction = systemPrompt,
                history = listOf(AiTurn.User(userPrompt))
            )
            (reply as? AiReply.Text)?.text
        }
    }

    companion object {
        const val OPENAI_ENDPOINT = "https://api.openai.com/v1/chat/completions"
        const val XAI_ENDPOINT = "https://api.x.ai/v1/chat/completions"
        const val DEEPSEEK_ENDPOINT = "https://api.deepseek.com/v1/chat/completions"
        const val PERPLEXITY_ENDPOINT = "https://api.perplexity.ai/chat/completions"
        const val MISTRAL_ENDPOINT = "https://api.mistral.ai/v1/chat/completions"

        fun normalizeChatCompletionsEndpoint(rawBaseOrFull: String): String {
            val trimmed = rawBaseOrFull.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return when {
                trimmed.endsWith("/chat/completions", ignoreCase = true) -> trimmed
                trimmed.endsWith("/v1", ignoreCase = true) -> "$trimmed/chat/completions"
                else -> "$trimmed/v1/chat/completions"
            }
        }
    }
}

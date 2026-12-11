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

        AiProvider.OPENROUTER -> openRouterClient.generate(
            apiKey = preferences.openRouterApiKey,
            model = preferences.openRouterModel,
            systemInstruction = systemInstruction,
            history = history
        )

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
        else -> {
            val reply = generate(
                systemInstruction = systemPrompt,
                history = listOf(AiTurn.User(userPrompt))
            )
            (reply as? AiReply.Text)?.text
        }
    }
}

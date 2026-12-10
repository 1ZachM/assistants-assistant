package com.assistant.gemini.ai

import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.GeminiClient

/**
 * Routes AI inference requests to either Google AI Studio (Gemini) or OpenRouter
 * based on the user's selected [AiProvider].
 */
class AiRouterClient(
    private val preferences: AppPreferences,
    private val geminiClient: GeminiClient = GeminiClient(),
    private val openRouterClient: OpenRouterClient = OpenRouterClient()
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
    }
}

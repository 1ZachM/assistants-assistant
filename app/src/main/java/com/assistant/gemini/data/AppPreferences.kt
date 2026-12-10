package com.assistant.gemini.data

import android.content.Context
import android.content.SharedPreferences
import com.assistant.gemini.ai.AiProvider

enum class TelegramDeliveryMode(val label: String, val description: String) {
    AUTO("Auto (TDLib → Accessibility)", "Uses TDLib when signed in; falls back to Accessibility UI automation."),
    TDLIB_ONLY("TDLib Only", "Instant background sending via Telegram Client API (requires login)."),
    ACCESSIBILITY_ONLY("Accessibility Only", "Automates the installed Telegram app on screen.")
}

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("gemini_assistant_prefs", Context.MODE_PRIVATE)

    var aiProvider: AiProvider
        get() {
            val raw = prefs.getString(KEY_AI_PROVIDER, AiProvider.GEMINI.name)
            return runCatching { AiProvider.valueOf(raw ?: "") }.getOrDefault(AiProvider.GEMINI)
        }
        set(value) = prefs.edit().putString(KEY_AI_PROVIDER, value.name).apply()

    var geminiApiKey: String
        get() = prefs.getString(KEY_GEMINI_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEMINI_API_KEY, value.trim()).apply()

    var geminiModel: String
        get() = prefs.getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL
        set(value) = prefs.edit().putString(KEY_GEMINI_MODEL, value.trim().ifEmpty { DEFAULT_GEMINI_MODEL }).apply()

    var openRouterApiKey: String
        get() = prefs.getString(KEY_OPENROUTER_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OPENROUTER_API_KEY, value.trim()).apply()

    var openRouterModel: String
        get() = prefs.getString(KEY_OPENROUTER_MODEL, DEFAULT_OPENROUTER_MODEL) ?: DEFAULT_OPENROUTER_MODEL
        set(value) = prefs.edit()
            .putString(KEY_OPENROUTER_MODEL, value.trim().ifEmpty { DEFAULT_OPENROUTER_MODEL })
            .apply()

    var telegramApiId: Int
        get() = prefs.getInt(KEY_TELEGRAM_API_ID, 0)
        set(value) = prefs.edit().putInt(KEY_TELEGRAM_API_ID, value).apply()

    var telegramApiHash: String
        get() = prefs.getString(KEY_TELEGRAM_API_HASH, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TELEGRAM_API_HASH, value.trim()).apply()

    var telegramMode: TelegramDeliveryMode
        get() {
            val raw = prefs.getString(KEY_TELEGRAM_MODE, TelegramDeliveryMode.AUTO.name)
            return runCatching { TelegramDeliveryMode.valueOf(raw ?: "") }
                .getOrDefault(TelegramDeliveryMode.AUTO)
        }
        set(value) = prefs.edit().putString(KEY_TELEGRAM_MODE, value.name).apply()

    var osmandDefaultProfile: String
        get() = prefs.getString(KEY_OSMAND_PROFILE, "car") ?: "car"
        set(value) = prefs.edit().putString(KEY_OSMAND_PROFILE, value).apply()

    var autoListenForConfirmation: Boolean
        get() = prefs.getBoolean(KEY_AUTO_LISTEN_CONFIRM, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_LISTEN_CONFIRM, value).apply()

    var speakResponses: Boolean
        get() = prefs.getBoolean(KEY_SPEAK_RESPONSES, true)
        set(value) = prefs.edit().putBoolean(KEY_SPEAK_RESPONSES, value).apply()

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()

    var githubRepo: String
        get() = prefs.getString(KEY_GITHUB_REPO, DEFAULT_GITHUB_REPO) ?: DEFAULT_GITHUB_REPO
        set(value) = prefs.edit().putString(KEY_GITHUB_REPO, value.trim().ifEmpty { DEFAULT_GITHUB_REPO }).apply()

    fun hasActiveAiKey(): Boolean = when (aiProvider) {
        AiProvider.GEMINI -> geminiApiKey.isNotBlank()
        AiProvider.OPENROUTER -> openRouterApiKey.isNotBlank()
    }

    fun activeAiLabel(): String = when (aiProvider) {
        AiProvider.GEMINI -> "Gemini"
        AiProvider.OPENROUTER -> "OpenRouter"
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_OPENROUTER_MODEL = "google/gemini-2.5-flash"
        const val DEFAULT_GITHUB_REPO = "1ZachM/assistants-assistant"

        val GEMINI_MODELS = listOf(
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-2.0-flash"
        )

        val OPENROUTER_PRESET_MODELS = listOf(
            "google/gemini-2.5-flash",
            "google/gemini-2.5-pro",
            "anthropic/claude-sonnet-4",
            "openai/gpt-4o-mini",
            "meta-llama/llama-3.3-70b-instruct"
        )

        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_OPENROUTER_API_KEY = "openrouter_api_key"
        private const val KEY_OPENROUTER_MODEL = "openrouter_model"
        private const val KEY_TELEGRAM_API_ID = "telegram_api_id"
        private const val KEY_TELEGRAM_API_HASH = "telegram_api_hash"
        private const val KEY_TELEGRAM_MODE = "telegram_mode"
        private const val KEY_OSMAND_PROFILE = "osmand_profile"
        private const val KEY_AUTO_LISTEN_CONFIRM = "auto_listen_confirm"
        private const val KEY_SPEAK_RESPONSES = "speak_responses"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_GITHUB_REPO = "github_repo"
    }
}

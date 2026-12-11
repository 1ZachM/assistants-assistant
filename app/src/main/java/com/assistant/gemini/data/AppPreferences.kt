package com.assistant.gemini.data

import android.content.Context
import android.content.SharedPreferences
import com.assistant.gemini.ai.AiProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class TelegramDeliveryMode(val label: String, val description: String) {
    AUTO("Auto (TDLib → Accessibility)", "Uses TDLib when signed in; falls back to Accessibility UI automation."),
    TDLIB_ONLY("TDLib Only", "Instant background sending via Telegram Client API (requires login)."),
    ACCESSIBILITY_ONLY("Accessibility Only", "Automates the installed Telegram app on screen.")
}

enum class ButtonTriggerType(val label: String, val description: String) {
    NONE("Off", "No hardware button trigger."),
    DOUBLE_TAP_VOLUME_UP("Double-tap Vol Up", "Press Volume Up twice quickly to start listening."),
    DOUBLE_TAP_VOLUME_DOWN("Double-tap Vol Down", "Press Volume Down twice quickly to start listening."),
    LONG_PRESS_VOLUME_UP("Long-press Vol Up", "Hold Volume Up for ~0.6s to start listening."),
    LONG_PRESS_VOLUME_DOWN("Long-press Vol Down", "Hold Volume Down for ~0.6s to start listening."),
    VOLUME_UP_AND_DOWN("Vol Up + Vol Down", "Press both Volume buttons together to start listening.")
}

@Serializable
enum class AppInteractionMode(val label: String, val description: String) {
    AUTO("Auto", "Pick the best available method (direct integration, Accessibility, or Porter)."),
    DIRECT_INTEGRATION("Direct Integration", "Use built-in API/Intent integration when available (Telegram, OsmAnd, Tasker)."),
    ACCESSIBILITY_UI("Accessibility UI", "Launch app and automate UI taps/typing via AccessibilityService."),
    PORTER_ADB("Porter (ADB/Shell)", "Control app via Porter / Shizuku ADB commands."),
    LAUNCH_ONLY("Launch Only", "Only open this app without automating clicks inside it.")
}

@Serializable
data class AppInteractionConfig(
    val packageName: String,
    val displayName: String,
    val enabled: Boolean = false,
    val interactionMode: AppInteractionMode = AppInteractionMode.AUTO,
    val aliases: String = "",
    val customNotes: String = "",
    val requireConfirmation: Boolean = false
)

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("gemini_assistant_prefs", Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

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

    var ttsSpeechRate: Float
        get() = prefs.getFloat(KEY_TTS_SPEECH_RATE, DEFAULT_TTS_SPEECH_RATE).coerceIn(0.5f, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_TTS_SPEECH_RATE, value.coerceIn(0.5f, 2.0f)).apply()

    var ttsPitch: Float
        get() = prefs.getFloat(KEY_TTS_PITCH, DEFAULT_TTS_PITCH).coerceIn(0.5f, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_TTS_PITCH, value.coerceIn(0.5f, 2.0f)).apply()

    var ttsVoiceName: String
        get() = prefs.getString(KEY_TTS_VOICE_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TTS_VOICE_NAME, value.trim()).apply()

    var conversationModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_CONVERSATION_MODE_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_CONVERSATION_MODE_ENABLED, value).apply()

    var conversationFollowUpTimeoutSec: Int
        get() {
            val raw = prefs.getInt(KEY_CONVERSATION_TIMEOUT_SEC, DEFAULT_CONVERSATION_TIMEOUT_SEC)
            return if (raw == CONVERSATION_TIMEOUT_CONTINUOUS) raw else raw.coerceIn(0, MAX_CONVERSATION_TIMEOUT_SEC)
        }
        set(value) {
            val normalized = if (value == CONVERSATION_TIMEOUT_CONTINUOUS) {
                CONVERSATION_TIMEOUT_CONTINUOUS
            } else {
                value.coerceIn(0, MAX_CONVERSATION_TIMEOUT_SEC)
            }
            prefs.edit().putInt(KEY_CONVERSATION_TIMEOUT_SEC, normalized).apply()
        }

    // --- Appearance & Theme ---

    var themeMode: com.assistant.gemini.ui.AppThemeMode
        get() {
            val raw = prefs.getString(KEY_THEME_MODE, com.assistant.gemini.ui.AppThemeMode.DARK.name)
            return runCatching { com.assistant.gemini.ui.AppThemeMode.valueOf(raw ?: "") }
                .getOrDefault(com.assistant.gemini.ui.AppThemeMode.DARK)
        }
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.name).apply()

    var oledBlackEnabled: Boolean
        get() = prefs.getBoolean(KEY_OLED_BLACK_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_OLED_BLACK_ENABLED, value).apply()

    var accentColorArgb: Long
        get() = prefs.getLong(KEY_ACCENT_COLOR_ARGB, DEFAULT_ACCENT_COLOR_ARGB)
        set(value) = prefs.edit().putLong(KEY_ACCENT_COLOR_ARGB, value).apply()

    fun currentThemeSettings(): com.assistant.gemini.ui.ThemeSettings =
        com.assistant.gemini.ui.ThemeSettings(
            themeMode = themeMode,
            oledBlackEnabled = oledBlackEnabled,
            accentArgb = accentColorArgb
        )

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()

    var githubRepo: String
        get() = prefs.getString(KEY_GITHUB_REPO, DEFAULT_GITHUB_REPO) ?: DEFAULT_GITHUB_REPO
        set(value) = prefs.edit().putString(KEY_GITHUB_REPO, value.trim().ifEmpty { DEFAULT_GITHUB_REPO }).apply()

    // --- Hardware & Voice Triggers ---

    var buttonTriggerType: ButtonTriggerType
        get() {
            val raw = prefs.getString(KEY_BUTTON_TRIGGER_TYPE, ButtonTriggerType.DOUBLE_TAP_VOLUME_UP.name)
            return runCatching { ButtonTriggerType.valueOf(raw ?: "") }
                .getOrDefault(ButtonTriggerType.DOUBLE_TAP_VOLUME_UP)
        }
        set(value) = prefs.edit().putString(KEY_BUTTON_TRIGGER_TYPE, value.name).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, value).apply()

    var wakePhrasesRaw: String
        get() = prefs.getString(KEY_WAKE_PHRASES, DEFAULT_WAKE_PHRASES) ?: DEFAULT_WAKE_PHRASES
        set(value) = prefs.edit()
            .putString(KEY_WAKE_PHRASES, value.trim().ifEmpty { DEFAULT_WAKE_PHRASES })
            .apply()

    fun wakePhrasesList(): List<String> = parseWakePhrases(wakePhrasesRaw)

    var triggerHapticFeedback: Boolean
        get() = prefs.getBoolean(KEY_TRIGGER_HAPTIC, true)
        set(value) = prefs.edit().putBoolean(KEY_TRIGGER_HAPTIC, value).apply()

    // --- Tasker & Porter & Per-Integration Auto-Run (No Confirmation) ---

    var taskerEnabled: Boolean
        get() = prefs.getBoolean(KEY_TASKER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_TASKER_ENABLED, value).apply()

    var porterEnabled: Boolean
        get() = prefs.getBoolean(KEY_PORTER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PORTER_ENABLED, value).apply()

    /**
     * Default false (auto-run enabled) in v1.4+ so Porter commands don't require constant
     * confirmation unless the user unchecks "Auto-run without confirmation".
     */
    var porterRequireConfirmation: Boolean
        get() = prefs.getBoolean(KEY_PORTER_CONFIRM, false)
        set(value) = prefs.edit().putBoolean(KEY_PORTER_CONFIRM, value).apply()

    var porterAutoRunWithoutConfirmation: Boolean
        get() = !porterRequireConfirmation
        set(value) {
            porterRequireConfirmation = !value
        }

    var taskerAutoRunWithoutConfirmation: Boolean
        get() = prefs.getBoolean(KEY_TASKER_AUTO_RUN, true)
        set(value) = prefs.edit().putBoolean(KEY_TASKER_AUTO_RUN, value).apply()

    var telegramAutoRunWithoutConfirmation: Boolean
        get() = prefs.getBoolean(KEY_TELEGRAM_AUTO_RUN, false)
        set(value) = prefs.edit().putBoolean(KEY_TELEGRAM_AUTO_RUN, value).apply()

    var osmandAutoRunWithoutConfirmation: Boolean
        get() = prefs.getBoolean(KEY_OSMAND_AUTO_RUN, true)
        set(value) = prefs.edit().putBoolean(KEY_OSMAND_AUTO_RUN, value).apply()

    fun isAutoRunAllowedForPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        val cfg = getAppConfig(packageName)
        return when (packageName) {
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram" -> telegramAutoRunWithoutConfirmation

            "net.osmand.plus",
            "net.osmand",
            "net.osmand.dev" -> osmandAutoRunWithoutConfirmation

            "net.dinglisch.android.taskerm",
            "net.dinglisch.android.tasker" -> taskerAutoRunWithoutConfirmation

            "eu.darken.porter",
            "moe.shizuku.privileged.api" -> porterAutoRunWithoutConfirmation

            else -> !(cfg?.requireConfirmation ?: false)
        }
    }

    // --- Per-App Selection & Direct Interaction Settings ---

    fun getAppConfigs(): Map<String, AppInteractionConfig> {
        val raw = prefs.getString(KEY_APP_CONFIGS_JSON, null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, AppInteractionConfig>>(raw)
        }.getOrDefault(emptyMap())
    }

    fun getAppConfig(packageName: String): AppInteractionConfig? = getAppConfigs()[packageName]

    fun saveAppConfig(config: AppInteractionConfig) {
        val updated = getAppConfigs().toMutableMap()
        updated[config.packageName] = config
        prefs.edit().putString(KEY_APP_CONFIGS_JSON, json.encodeToString(updated)).apply()
    }

    fun replaceAllAppConfigs(configs: Map<String, AppInteractionConfig>) {
        prefs.edit().putString(KEY_APP_CONFIGS_JSON, json.encodeToString(configs)).apply()
    }

    fun getEnabledAppConfigs(): List<AppInteractionConfig> =
        getAppConfigs().values.filter { it.enabled }.sortedBy { it.displayName.lowercase() }

    // --- Offline Local AI Models (LiteRT-LM / Gemma 4 / Qwen3) ---

    var offlineSelectedModelId: String
        get() = prefs.getString(KEY_OFFLINE_MODEL_ID, DEFAULT_OFFLINE_MODEL_ID) ?: DEFAULT_OFFLINE_MODEL_ID
        set(value) = prefs.edit().putString(KEY_OFFLINE_MODEL_ID, value.trim()).apply()

    var offlineBackendPreference: String
        get() = prefs.getString(KEY_OFFLINE_BACKEND, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_OFFLINE_BACKEND, value.trim().ifEmpty { "auto" }).apply()

    var huggingFaceToken: String
        get() = prefs.getString(KEY_HUGGINGFACE_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_HUGGINGFACE_TOKEN, value.trim()).apply()

    // --- Onboard AI Learning Memory & Google Drive Memory Sync (SEPARATE from Settings Backup) ---

    var memoryAutoLearnEnabled: Boolean
        get() = prefs.getBoolean(KEY_MEMORY_AUTO_LEARN, true)
        set(value) = prefs.edit().putBoolean(KEY_MEMORY_AUTO_LEARN, value).apply()

    var memoryPromptInjectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_MEMORY_PROMPT_INJECTION, true)
        set(value) = prefs.edit().putBoolean(KEY_MEMORY_PROMPT_INJECTION, value).apply()

    var driveAccountEmail: String
        get() = prefs.getString(KEY_DRIVE_ACCOUNT_EMAIL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DRIVE_ACCOUNT_EMAIL, value.trim()).apply()

    /**
     * Optional subfolder inside `AssistantBackups/MemoryDatabase/` (e.g. "" for root,
     * "SharedMaster", or a device/profile name like "Pixel_9_Pro_XL").
     */
    var driveMemorySubfolder: String
        get() = prefs.getString(KEY_DRIVE_MEMORY_SUBFOLDER, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DRIVE_MEMORY_SUBFOLDER, value.trim()).apply()

    var driveAutoBackupMemory: Boolean
        get() = prefs.getBoolean(KEY_DRIVE_AUTO_BACKUP_MEMORY, false)
        set(value) = prefs.edit().putBoolean(KEY_DRIVE_AUTO_BACKUP_MEMORY, value).apply()

    var driveLastMemoryBackupMs: Long
        get() = prefs.getLong(KEY_DRIVE_LAST_MEMORY_BACKUP_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_DRIVE_LAST_MEMORY_BACKUP_MS, value).apply()

    var driveLastMemoryBackupSummary: String
        get() = prefs.getString(KEY_DRIVE_LAST_MEMORY_BACKUP_SUMMARY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DRIVE_LAST_MEMORY_BACKUP_SUMMARY, value).apply()

    // --- Settings & App Configuration Backup (SEPARATE from AI Learning Memory DB) ---

    var settingsBackupSafTreeUri: String
        get() = prefs.getString(KEY_SETTINGS_BACKUP_SAF_URI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SETTINGS_BACKUP_SAF_URI, value.trim()).apply()

    var settingsBackupIncludeSecrets: Boolean
        get() = prefs.getBoolean(KEY_SETTINGS_BACKUP_INCLUDE_SECRETS, false)
        set(value) = prefs.edit().putBoolean(KEY_SETTINGS_BACKUP_INCLUDE_SECRETS, value).apply()

    var webDavUrl: String
        get() = prefs.getString(KEY_WEBDAV_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WEBDAV_URL, value.trim()).apply()

    var webDavUsername: String
        get() = prefs.getString(KEY_WEBDAV_USERNAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WEBDAV_USERNAME, value.trim()).apply()

    var webDavPassword: String
        get() = prefs.getString(KEY_WEBDAV_PASSWORD, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WEBDAV_PASSWORD, value).apply()

    var webDavFolderPath: String
        get() = prefs.getString(KEY_WEBDAV_FOLDER_PATH, "AssistantBackups/Settings") ?: "AssistantBackups/Settings"
        set(value) = prefs.edit()
            .putString(KEY_WEBDAV_FOLDER_PATH, value.trim().trim('/').ifEmpty { "AssistantBackups/Settings" })
            .apply()

    var lastSettingsBackupSummary: String
        get() = prefs.getString(KEY_LAST_SETTINGS_BACKUP_SUMMARY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SETTINGS_BACKUP_SUMMARY, value).apply()

    fun hasActiveAiKey(): Boolean = when (aiProvider) {
        AiProvider.GEMINI -> geminiApiKey.isNotBlank()
        AiProvider.OPENROUTER -> openRouterApiKey.isNotBlank()
        AiProvider.GEMINI_NANO -> true
        AiProvider.LOCAL_OFFLINE -> true
    }

    fun activeAiLabel(): String = when (aiProvider) {
        AiProvider.GEMINI -> "Gemini"
        AiProvider.OPENROUTER -> "OpenRouter"
        AiProvider.GEMINI_NANO -> "Gemini Nano"
        AiProvider.LOCAL_OFFLINE -> "Offline LLM"
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val DEFAULT_OPENROUTER_MODEL = "google/gemini-3.5-flash-lite"
        const val DEFAULT_OFFLINE_MODEL_ID = "gemma_4_e4b_it"
        const val DEFAULT_GITHUB_REPO = "1ZachM/assistants-assistant"
        const val DEFAULT_WAKE_PHRASES = "okay friday, hey friday"
        const val DEFAULT_TTS_SPEECH_RATE = 1.0f
        const val DEFAULT_TTS_PITCH = 1.0f
        const val DEFAULT_CONVERSATION_TIMEOUT_SEC = 8
        const val MAX_CONVERSATION_TIMEOUT_SEC = 600
        const val CONVERSATION_TIMEOUT_CONTINUOUS = -1
        const val DEFAULT_ACCENT_COLOR_ARGB = 0xFF38BDF8L

        val CONVERSATION_TIMEOUT_PRESETS = listOf(
            0, 5, 8, 12, 15, 20, 30, 45, 60, 90, 120, 180, 300, CONVERSATION_TIMEOUT_CONTINUOUS
        )

        fun formatFollowUpTimeout(sec: Int): String = when {
            sec == CONVERSATION_TIMEOUT_CONTINUOUS -> "Continuous"
            sec <= 0 -> "Off"
            sec < 60 -> "${sec}s"
            sec % 60 == 0 -> "${sec / 60}m"
            else -> "${sec / 60}m ${sec % 60}s"
        }

        val GEMINI_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.5-flash",
            "gemini-3.6-flash",
            "gemini-4-hydrogen",
            "gemini-2.5-flash-lite"
        )

        val OPENROUTER_PRESET_MODELS = listOf(
            "google/gemini-3.5-flash-lite",
            "google/gemini-3.6-flash",
            "anthropic/claude-sonnet-4",
            "openai/gpt-4o-mini",
            "meta-llama/llama-3.3-70b-instruct"
        )

        val WAKE_PHRASE_PRESETS = listOf(
            "okay friday, hey friday",
            "hey jarvis, okay jarvis",
            "hey nova, okay nova",
            "hey assistant, computer"
        )

        fun parseWakePhrases(raw: String): List<String> =
            raw.split(",", "\n", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }

        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_OPENROUTER_API_KEY = "openrouter_api_key"
        private const val KEY_OPENROUTER_MODEL = "openrouter_model"
        private const val KEY_OFFLINE_MODEL_ID = "offline_model_id"
        private const val KEY_OFFLINE_BACKEND = "offline_backend"
        private const val KEY_HUGGINGFACE_TOKEN = "huggingface_token"
        private const val KEY_TELEGRAM_API_ID = "telegram_api_id"
        private const val KEY_TELEGRAM_API_HASH = "telegram_api_hash"
        private const val KEY_TELEGRAM_MODE = "telegram_mode"
        private const val KEY_OSMAND_PROFILE = "osmand_profile"
        private const val KEY_AUTO_LISTEN_CONFIRM = "auto_listen_confirm"
        private const val KEY_SPEAK_RESPONSES = "speak_responses"
        private const val KEY_TTS_SPEECH_RATE = "tts_speech_rate"
        private const val KEY_TTS_PITCH = "tts_pitch"
        private const val KEY_TTS_VOICE_NAME = "tts_voice_name"
        private const val KEY_CONVERSATION_MODE_ENABLED = "conversation_mode_enabled"
        private const val KEY_CONVERSATION_TIMEOUT_SEC = "conversation_timeout_sec"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_GITHUB_REPO = "github_repo"
        private const val KEY_BUTTON_TRIGGER_TYPE = "button_trigger_type"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WAKE_PHRASES = "wake_phrases"
        private const val KEY_TRIGGER_HAPTIC = "trigger_haptic"
        private const val KEY_TASKER_ENABLED = "tasker_enabled"
        private const val KEY_PORTER_ENABLED = "porter_enabled"
        private const val KEY_PORTER_CONFIRM = "porter_confirm_v2"
        private const val KEY_TASKER_AUTO_RUN = "tasker_auto_run"
        private const val KEY_TELEGRAM_AUTO_RUN = "telegram_auto_run"
        private const val KEY_OSMAND_AUTO_RUN = "osmand_auto_run"
        private const val KEY_APP_CONFIGS_JSON = "app_configs_json"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_OLED_BLACK_ENABLED = "oled_black_enabled"
        private const val KEY_ACCENT_COLOR_ARGB = "accent_color_argb"
        private const val KEY_MEMORY_AUTO_LEARN = "memory_auto_learn"
        private const val KEY_MEMORY_PROMPT_INJECTION = "memory_prompt_injection"
        private const val KEY_DRIVE_ACCOUNT_EMAIL = "drive_account_email"
        private const val KEY_DRIVE_MEMORY_SUBFOLDER = "drive_memory_subfolder"
        private const val KEY_DRIVE_AUTO_BACKUP_MEMORY = "drive_auto_backup_memory"
        private const val KEY_DRIVE_LAST_MEMORY_BACKUP_MS = "drive_last_memory_backup_ms"
        private const val KEY_DRIVE_LAST_MEMORY_BACKUP_SUMMARY = "drive_last_memory_backup_summary"
        private const val KEY_SETTINGS_BACKUP_SAF_URI = "settings_backup_saf_uri"
        private const val KEY_SETTINGS_BACKUP_INCLUDE_SECRETS = "settings_backup_include_secrets"
        private const val KEY_WEBDAV_URL = "webdav_url"
        private const val KEY_WEBDAV_USERNAME = "webdav_username"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"
        private const val KEY_WEBDAV_FOLDER_PATH = "webdav_folder_path"
        private const val KEY_LAST_SETTINGS_BACKUP_SUMMARY = "last_settings_backup_summary"
    }
}

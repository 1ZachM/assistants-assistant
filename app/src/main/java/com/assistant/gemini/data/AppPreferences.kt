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
enum class DirectActionLaunchType(val label: String) {
    VIEW_URI("URI / Deep Link"),
    INTENT_ACTION("Android Intent"),
    BROADCAST("Broadcast Intent")
}

@Serializable
data class DirectAppAction(
    val id: String,
    val name: String,
    val description: String = "",
    val launchType: DirectActionLaunchType = DirectActionLaunchType.VIEW_URI,
    val uriTemplate: String = "",
    val intentAction: String = "android.intent.action.VIEW",
    val extrasTemplates: Map<String, String> = emptyMap(),
    val targetComponentClass: String = ""
)

@Serializable
data class AppInteractionConfig(
    val packageName: String,
    val displayName: String,
    val enabled: Boolean = false,
    val interactionMode: AppInteractionMode = AppInteractionMode.AUTO,
    val aliases: String = "",
    val customNotes: String = "",
    val requireConfirmation: Boolean = false,
    val directActions: List<DirectAppAction> = emptyList()
)

/**
 * Complete typed snapshot of SharedPreferences entries used by Settings Backup so
 * 100% of settings (including dynamic per-bubble, finger gesture, Telegram, OsmAnd,
 * and future keys) are backed up and restored without omission.
 */
@Serializable
data class RawPreferencesSnapshot(
    val strings: Map<String, String> = emptyMap(),
    val booleans: Map<String, Boolean> = emptyMap(),
    val ints: Map<String, Int> = emptyMap(),
    val longs: Map<String, Long> = emptyMap(),
    val floats: Map<String, Float> = emptyMap(),
    val stringSets: Map<String, List<String>> = emptyMap()
)

class AppPreferences internal constructor(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("gemini_assistant_prefs", Context.MODE_PRIVATE)
    )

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
        get() = prefs.getBoolean(KEY_SETTINGS_BACKUP_INCLUDE_SECRETS, true)
        set(value) = prefs.edit().putBoolean(KEY_SETTINGS_BACKUP_INCLUDE_SECRETS, value).apply()

    var deviceSyncName: String
        get() = prefs.getString(KEY_DEVICE_SYNC_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEVICE_SYNC_NAME, sanitizeDeviceName(value)).apply()

    fun effectiveDeviceSyncName(): String {
        val custom = sanitizeDeviceName(deviceSyncName)
        if (custom.isNotEmpty()) return custom
        val hwModel = runCatching { android.os.Build.MODEL }.getOrNull().orEmpty()
        return sanitizeDeviceName(hwModel).ifEmpty { "AndroidDevice" }
    }

    var keepDeviceLayoutOnRestore: Boolean
        get() = prefs.getBoolean(KEY_KEEP_DEVICE_LAYOUT_ON_RESTORE, false)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_DEVICE_LAYOUT_ON_RESTORE, value).apply()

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

    // --- Additional Cloud & Custom AI Providers (ChatGPT, Grok, Claude, DeepSeek, Perplexity, Mistral, Custom/Ollama) ---

    var openAiApiKey: String
        get() = prefs.getString(KEY_OPENAI_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OPENAI_API_KEY, value.trim()).apply()

    var openAiModel: String
        get() = prefs.getString(KEY_OPENAI_MODEL, DEFAULT_OPENAI_MODEL) ?: DEFAULT_OPENAI_MODEL
        set(value) = prefs.edit().putString(KEY_OPENAI_MODEL, value.trim().ifEmpty { DEFAULT_OPENAI_MODEL }).apply()

    var xaiApiKey: String
        get() = prefs.getString(KEY_XAI_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_XAI_API_KEY, value.trim()).apply()

    var xaiModel: String
        get() = prefs.getString(KEY_XAI_MODEL, DEFAULT_XAI_MODEL) ?: DEFAULT_XAI_MODEL
        set(value) = prefs.edit().putString(KEY_XAI_MODEL, value.trim().ifEmpty { DEFAULT_XAI_MODEL }).apply()

    var anthropicApiKey: String
        get() = prefs.getString(KEY_ANTHROPIC_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ANTHROPIC_API_KEY, value.trim()).apply()

    var anthropicModel: String
        get() = prefs.getString(KEY_ANTHROPIC_MODEL, DEFAULT_ANTHROPIC_MODEL) ?: DEFAULT_ANTHROPIC_MODEL
        set(value) = prefs.edit().putString(KEY_ANTHROPIC_MODEL, value.trim().ifEmpty { DEFAULT_ANTHROPIC_MODEL }).apply()

    var deepSeekApiKey: String
        get() = prefs.getString(KEY_DEEPSEEK_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEEPSEEK_API_KEY, value.trim()).apply()

    var deepSeekModel: String
        get() = prefs.getString(KEY_DEEPSEEK_MODEL, DEFAULT_DEEPSEEK_MODEL) ?: DEFAULT_DEEPSEEK_MODEL
        set(value) = prefs.edit().putString(KEY_DEEPSEEK_MODEL, value.trim().ifEmpty { DEFAULT_DEEPSEEK_MODEL }).apply()

    var perplexityApiKey: String
        get() = prefs.getString(KEY_PERPLEXITY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PERPLEXITY_API_KEY, value.trim()).apply()

    var perplexityModel: String
        get() = prefs.getString(KEY_PERPLEXITY_MODEL, DEFAULT_PERPLEXITY_MODEL) ?: DEFAULT_PERPLEXITY_MODEL
        set(value) = prefs.edit().putString(KEY_PERPLEXITY_MODEL, value.trim().ifEmpty { DEFAULT_PERPLEXITY_MODEL }).apply()

    var mistralApiKey: String
        get() = prefs.getString(KEY_MISTRAL_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MISTRAL_API_KEY, value.trim()).apply()

    var mistralModel: String
        get() = prefs.getString(KEY_MISTRAL_MODEL, DEFAULT_MISTRAL_MODEL) ?: DEFAULT_MISTRAL_MODEL
        set(value) = prefs.edit().putString(KEY_MISTRAL_MODEL, value.trim().ifEmpty { DEFAULT_MISTRAL_MODEL }).apply()

    var customOpenAiBaseUrl: String
        get() = prefs.getString(KEY_CUSTOM_OPENAI_URL, DEFAULT_CUSTOM_OPENAI_URL) ?: DEFAULT_CUSTOM_OPENAI_URL
        set(value) = prefs.edit().putString(KEY_CUSTOM_OPENAI_URL, value.trim()).apply()

    var customOpenAiApiKey: String
        get() = prefs.getString(KEY_CUSTOM_OPENAI_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_OPENAI_KEY, value.trim()).apply()

    var customOpenAiModel: String
        get() = prefs.getString(KEY_CUSTOM_OPENAI_MODEL, DEFAULT_CUSTOM_OPENAI_MODEL) ?: DEFAULT_CUSTOM_OPENAI_MODEL
        set(value) = prefs.edit().putString(KEY_CUSTOM_OPENAI_MODEL, value.trim().ifEmpty { DEFAULT_CUSTOM_OPENAI_MODEL }).apply()

    // --- Everyday-User Folder / Linked Google Drive File Memory Sync (Zero OAuth!) ---

    var memorySyncTreeUri: String
        get() = prefs.getString(KEY_MEMORY_SYNC_TREE_URI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MEMORY_SYNC_TREE_URI, value.trim()).apply()

    var memorySyncTreeLabel: String
        get() = prefs.getString(KEY_MEMORY_SYNC_TREE_LABEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MEMORY_SYNC_TREE_LABEL, value.trim()).apply()

    var memorySyncLinkedFileUri: String
        get() = prefs.getString(KEY_MEMORY_SYNC_LINKED_FILE_URI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MEMORY_SYNC_LINKED_FILE_URI, value.trim()).apply()

    var memorySyncLinkedFileLabel: String
        get() = prefs.getString(KEY_MEMORY_SYNC_LINKED_FILE_LABEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MEMORY_SYNC_LINKED_FILE_LABEL, value.trim()).apply()

    // --- Wake-On-Launch, Front-Camera Hand Gestures (Fast Charger Only) & Floating Bubbles ---

    var autoWakeOnAppLaunch: Boolean
        get() = prefs.getBoolean(KEY_AUTO_WAKE_ON_LAUNCH, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_WAKE_ON_LAUNCH, value).apply()

    var handGestureEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAND_GESTURE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_HAND_GESTURE_ENABLED, value).apply()

    var headGestureSensitivity: Float
        get() = prefs.getFloat(KEY_HEAD_GESTURE_SENSITIVITY, DEFAULT_GESTURE_SENSITIVITY).coerceIn(0.25f, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_HEAD_GESTURE_SENSITIVITY, value.coerceIn(0.25f, 2.0f)).apply()

    var handGestureSensitivity: Float
        get() = prefs.getFloat(KEY_HAND_GESTURE_SENSITIVITY, DEFAULT_GESTURE_SENSITIVITY).coerceIn(0.25f, 2.0f)
        set(value) = prefs.edit().putFloat(KEY_HAND_GESTURE_SENSITIVITY, value.coerceIn(0.25f, 2.0f)).apply()

    var gestureHelmetMode: Boolean
        get() = prefs.getBoolean(KEY_GESTURE_HELMET_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_GESTURE_HELMET_MODE, value).apply()

    var gestureGlovesMode: Boolean
        get() = prefs.getBoolean(KEY_GESTURE_GLOVES_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_GESTURE_GLOVES_MODE, value).apply()

    /** 0.0f = Off, 1.0f = Rough V-Twin, 1.45f = Motorcycle Off-Road, 2.0f = Extreme Off-Road / Whoops. */
    var gestureVibrationDamping: Float
        get() = prefs.getFloat(KEY_GESTURE_VIBRATION_DAMPING, DEFAULT_VIBRATION_DAMPING)
            .coerceIn(0.0f, com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIBRATION_DAMPING)
        set(value) = prefs.edit().putFloat(
            KEY_GESTURE_VIBRATION_DAMPING,
            value.coerceIn(0.0f, com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIBRATION_DAMPING)
        ).apply()

    var gestureViolentAutoPauseEnabled: Boolean
        get() = prefs.getBoolean(KEY_GESTURE_VIOLENT_AUTO_PAUSE, true)
        set(value) = prefs.edit().putBoolean(KEY_GESTURE_VIOLENT_AUTO_PAUSE, value).apply()

    var gestureViolentGyroThresholdDegS: Float
        get() = prefs.getFloat(
            KEY_GESTURE_VIOLENT_GYRO_DEG_S,
            com.assistant.gemini.gesture.RidingGestureProfile.DEFAULT_VIOLENT_GYRO_DEG_S
        ).coerceIn(
            com.assistant.gemini.gesture.RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S,
            com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S
        )
        set(value) = prefs.edit().putFloat(
            KEY_GESTURE_VIOLENT_GYRO_DEG_S,
            value.coerceIn(
                com.assistant.gemini.gesture.RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S,
                com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S
            )
        ).apply()

    var gestureViolentShockThresholdG: Float
        get() = prefs.getFloat(
            KEY_GESTURE_VIOLENT_SHOCK_G,
            com.assistant.gemini.gesture.RidingGestureProfile.DEFAULT_VIOLENT_SHOCK_G
        ).coerceIn(
            com.assistant.gemini.gesture.RidingGestureProfile.MIN_VIOLENT_SHOCK_G,
            com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIOLENT_SHOCK_G
        )
        set(value) = prefs.edit().putFloat(
            KEY_GESTURE_VIOLENT_SHOCK_G,
            value.coerceIn(
                com.assistant.gemini.gesture.RidingGestureProfile.MIN_VIOLENT_SHOCK_G,
                com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIOLENT_SHOCK_G
            )
        ).apply()

    var gestureViolentResumeDelaySec: Float
        get() = prefs.getFloat(
            KEY_GESTURE_VIOLENT_RESUME_SEC,
            com.assistant.gemini.gesture.RidingGestureProfile.DEFAULT_VIOLENT_RESUME_SEC
        ).coerceIn(
            com.assistant.gemini.gesture.RidingGestureProfile.MIN_VIOLENT_RESUME_SEC,
            com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIOLENT_RESUME_SEC
        )
        set(value) = prefs.edit().putFloat(
            KEY_GESTURE_VIOLENT_RESUME_SEC,
            value.coerceIn(
                com.assistant.gemini.gesture.RidingGestureProfile.MIN_VIOLENT_RESUME_SEC,
                com.assistant.gemini.gesture.RidingGestureProfile.MAX_VIOLENT_RESUME_SEC
            )
        ).apply()

    var gestureLastOffRoadCalibrationSummary: String
        get() = prefs.getString(KEY_GESTURE_OFFROAD_CALIB_SUMMARY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GESTURE_OFFROAD_CALIB_SUMMARY, value).apply()

    var gestureAdaptiveTerrainEnabled: Boolean
        get() = prefs.getBoolean(KEY_GESTURE_ADAPTIVE_TERRAIN, false)
        set(value) = prefs.edit().putBoolean(KEY_GESTURE_ADAPTIVE_TERRAIN, value).apply()

    var contextSensitiveAssistantEnabled: Boolean
        get() = prefs.getBoolean(KEY_CONTEXT_SENSITIVE_ASSISTANT, false)
        set(value) = prefs.edit().putBoolean(KEY_CONTEXT_SENSITIVE_ASSISTANT, value).apply()

    var motionTelemetrySource: com.assistant.gemini.gesture.MotionTelemetrySource
        get() {
            val raw = prefs.getString(
                KEY_MOTION_TELEMETRY_SOURCE,
                com.assistant.gemini.gesture.MotionTelemetrySource.PHONE_IMU.name
            )
            return runCatching {
                com.assistant.gemini.gesture.MotionTelemetrySource.valueOf(raw ?: "")
            }.getOrDefault(com.assistant.gemini.gesture.MotionTelemetrySource.PHONE_IMU)
        }
        set(value) = prefs.edit().putString(KEY_MOTION_TELEMETRY_SOURCE, value.name).apply()

    var activeVehicleProfileId: String
        get() = prefs.getString(KEY_ACTIVE_VEHICLE_PROFILE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ACTIVE_VEHICLE_PROFILE_ID, value.trim()).apply()

    var vehicleProfilesJson: String
        get() = prefs.getString(KEY_VEHICLE_PROFILES_JSON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_VEHICLE_PROFILES_JSON, value).apply()

    fun getVehicleProfiles(): List<com.assistant.gemini.gesture.VehicleRidingProfile> {
        val raw = vehicleProfilesJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<com.assistant.gemini.gesture.VehicleRidingProfile>>(raw)
        }.getOrDefault(emptyList())
    }

    fun saveVehicleProfiles(list: List<com.assistant.gemini.gesture.VehicleRidingProfile>) {
        vehicleProfilesJson = json.encodeToString(list)
    }

    fun upsertVehicleProfile(profile: com.assistant.gemini.gesture.VehicleRidingProfile): List<com.assistant.gemini.gesture.VehicleRidingProfile> {
        val current = getVehicleProfiles().toMutableList()
        val existingIdx = current.indexOfFirst { it.id == profile.id }
        if (existingIdx >= 0) {
            current[existingIdx] = profile
        } else {
            current.add(profile)
        }
        saveVehicleProfiles(current)
        return current
    }

    fun deleteVehicleProfile(profileId: String): List<com.assistant.gemini.gesture.VehicleRidingProfile> {
        val updated = getVehicleProfiles().filterNot { it.id == profileId }
        saveVehicleProfiles(updated)
        if (activeVehicleProfileId == profileId) {
            activeVehicleProfileId = ""
        }
        return updated
    }

    fun applyVehicleProfile(profile: com.assistant.gemini.gesture.VehicleRidingProfile) {
        gestureHelmetMode = profile.damping.helmetMode
        gestureGlovesMode = profile.damping.glovesMode
        gestureVibrationDamping = profile.damping.clampedDamping
        gestureAdaptiveTerrainEnabled = profile.damping.adaptiveTerrainEnabled
        gestureViolentAutoPauseEnabled = profile.violentProtection.enabled
        gestureViolentGyroThresholdDegS = profile.violentProtection.clampedGyroThresholdDegS
        gestureViolentShockThresholdG = profile.violentProtection.clampedShockThresholdG
        gestureViolentResumeDelaySec = profile.violentProtection.clampedResumeDelaySec
        motionTelemetrySource = profile.telemetrySource
        contextSensitiveAssistantEnabled = profile.contextSensitiveAssistantEnabled
        activeMountLocation = profile.mountLocation
        if (profile.lastCalibratedSummary.isNotBlank()) {
            gestureLastOffRoadCalibrationSummary = profile.lastCalibratedSummary
        }
        activeVehicleProfileId = profile.id
    }

    fun buildCurrentVehicleProfile(
        id: String,
        name: String,
        mountLocation: com.assistant.gemini.gesture.PhoneMountLocation,
        preferredTerrain: com.assistant.gemini.gesture.TerrainState? = null,
        nowMs: Long = System.currentTimeMillis()
    ): com.assistant.gemini.gesture.VehicleRidingProfile {
        val composite = currentRidingGestureProfile()
        return com.assistant.gemini.gesture.VehicleRidingProfile(
            id = id,
            name = name.trim(),
            mountLocation = mountLocation,
            damping = composite.damping,
            violentProtection = composite.violentProtection,
            telemetrySource = composite.telemetrySource,
            contextSensitiveAssistantEnabled = composite.contextSensitiveAssistantEnabled,
            preferredTerrain = preferredTerrain,
            lastCalibratedSummary = gestureLastOffRoadCalibrationSummary,
            updatedAtMs = nowMs
        )
    }

    var activeMountLocation: com.assistant.gemini.gesture.PhoneMountLocation
        get() {
            val raw = prefs.getString(
                KEY_ACTIVE_MOUNT_LOCATION,
                com.assistant.gemini.gesture.PhoneMountLocation.HANDLEBAR.name
            )
            return runCatching {
                com.assistant.gemini.gesture.PhoneMountLocation.valueOf(raw ?: "")
            }.getOrDefault(com.assistant.gemini.gesture.PhoneMountLocation.HANDLEBAR)
        }
        set(value) = prefs.edit().putString(KEY_ACTIVE_MOUNT_LOCATION, value.name).apply()

    var manualProfileOverride: Boolean
        get() = prefs.getBoolean(KEY_MANUAL_PROFILE_OVERRIDE, false)
        set(value) = prefs.edit().putBoolean(KEY_MANUAL_PROFILE_OVERRIDE, value).apply()

    var autoMatchProfileEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_MATCH_PROFILE, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_MATCH_PROFILE, value).apply()

    var telemetryAuthToken: String
        get() = prefs.getString(KEY_TELEMETRY_AUTH_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TELEMETRY_AUTH_TOKEN, value.trim()).apply()

    var telemetryAllowedSources: Set<String>
        get() {
            val raw = prefs.getString(KEY_TELEMETRY_ALLOWED_SOURCES, "") ?: ""
            return raw.split(",", "\n", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }
        set(value) {
            val joined = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
            prefs.edit().putString(KEY_TELEMETRY_ALLOWED_SOURCES, joined).apply()
        }

    var telemetryAllowedSourcesRaw: String
        get() = prefs.getString(KEY_TELEMETRY_ALLOWED_SOURCES, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TELEMETRY_ALLOWED_SOURCES, value.trim()).apply()

    var calibrationHistoryJson: String
        get() = prefs.getString(KEY_CALIBRATION_HISTORY_JSON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CALIBRATION_HISTORY_JSON, value).apply()

    fun getCalibrationHistory(): List<com.assistant.gemini.gesture.CalibrationHistoryEntry> {
        val raw = calibrationHistoryJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<com.assistant.gemini.gesture.CalibrationHistoryEntry>>(raw)
        }.getOrDefault(emptyList())
    }

    fun appendCalibrationHistory(
        entry: com.assistant.gemini.gesture.CalibrationHistoryEntry,
        maxEntries: Int = 30
    ): List<com.assistant.gemini.gesture.CalibrationHistoryEntry> {
        val updated = (listOf(entry) + getCalibrationHistory().filterNot { it.id == entry.id })
            .take(maxEntries.coerceAtLeast(1))
        calibrationHistoryJson = json.encodeToString(updated)
        return updated
    }

    fun deleteCalibrationHistoryEntry(entryId: String): List<com.assistant.gemini.gesture.CalibrationHistoryEntry> {
        val updated = getCalibrationHistory().filterNot { it.id == entryId }
        calibrationHistoryJson = json.encodeToString(updated)
        return updated
    }

    // --- Crash / Violent-Shock SOS Configuration ---

    var crashSosConfigJson: String
        get() = prefs.getString(KEY_CRASH_SOS_CONFIG_JSON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CRASH_SOS_CONFIG_JSON, value).apply()

    fun currentCrashSosConfig(): com.assistant.gemini.sos.CrashSosConfig {
        val raw = crashSosConfigJson
        if (raw.isBlank()) return com.assistant.gemini.sos.CrashSosConfig()
        return runCatching {
            json.decodeFromString<com.assistant.gemini.sos.CrashSosConfig>(raw)
        }.getOrDefault(com.assistant.gemini.sos.CrashSosConfig())
    }

    fun saveCrashSosConfig(config: com.assistant.gemini.sos.CrashSosConfig) {
        crashSosConfigJson = json.encodeToString(config)
    }

    var crashSosEnabled: Boolean
        get() = currentCrashSosConfig().enabled
        set(value) = saveCrashSosConfig(currentCrashSosConfig().copy(enabled = value))

    // --- Re-arrangeable Settings Section Order ---

    var settingsSectionOrderCsv: String
        get() = prefs.getString(KEY_SETTINGS_SECTION_ORDER, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SETTINGS_SECTION_ORDER, value.trim()).apply()

    fun getSettingsSectionOrderIds(): List<String> =
        settingsSectionOrderCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun saveSettingsSectionOrderIds(ids: List<String>) {
        settingsSectionOrderCsv = ids.joinToString(",")
    }

    fun currentRidingGestureProfile(): com.assistant.gemini.gesture.RidingGestureProfile =
        com.assistant.gemini.gesture.RidingGestureProfile(
            damping = com.assistant.gemini.gesture.VibrationDampingConfig(
                dampingLevel = gestureVibrationDamping,
                helmetMode = gestureHelmetMode,
                glovesMode = gestureGlovesMode,
                adaptiveTerrainEnabled = gestureAdaptiveTerrainEnabled
            ),
            violentProtection = com.assistant.gemini.gesture.ViolentMotionProtectionConfig(
                enabled = gestureViolentAutoPauseEnabled,
                gyroCutoffDegPerSec = gestureViolentGyroThresholdDegS,
                shockCutoffG = gestureViolentShockThresholdG,
                resumeDelaySec = gestureViolentResumeDelaySec
            ),
            telemetrySource = motionTelemetrySource,
            contextSensitiveAssistantEnabled = contextSensitiveAssistantEnabled,
            manualProfileOverride = manualProfileOverride,
            autoMatchProfileEnabled = autoMatchProfileEnabled,
            mountLocation = activeMountLocation
        )

    // --- Low-Battery Auto-Shutoff (Battery Guard) ---

    var batteryGuardEnabled: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_GUARD_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_BATTERY_GUARD_ENABLED, value).apply()

    var batteryGuardThresholdPercent: Int
        get() = prefs.getInt(KEY_BATTERY_GUARD_THRESHOLD_PCT, DEFAULT_BATTERY_GUARD_THRESHOLD_PCT).coerceIn(5, 60)
        set(value) = prefs.edit().putInt(KEY_BATTERY_GUARD_THRESHOLD_PCT, value.coerceIn(5, 60)).apply()

    var batteryGuardResumeOnCharge: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_GUARD_RESUME_ON_CHARGE, true)
        set(value) = prefs.edit().putBoolean(KEY_BATTERY_GUARD_RESUME_ON_CHARGE, value).apply()

    var batteryGuardFeatures: Set<String>
        get() = prefs.getStringSet(
            KEY_BATTERY_GUARD_FEATURES,
            com.assistant.gemini.power.BatteryDrainFeature.DEFAULT_SELECTED_IDS
        )?.toSet() ?: com.assistant.gemini.power.BatteryDrainFeature.DEFAULT_SELECTED_IDS
        set(value) = prefs.edit().putStringSet(KEY_BATTERY_GUARD_FEATURES, value.toSet()).apply()

    var customGesturesJson: String
        get() = prefs.getString(KEY_CUSTOM_GESTURES_JSON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_GESTURES_JSON, value).apply()

    fun getCustomGestures(): List<com.assistant.gemini.gesture.CustomGestureDefinition> {
        val raw = customGesturesJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<com.assistant.gemini.gesture.CustomGestureDefinition>>(raw)
        }.getOrDefault(emptyList())
    }

    fun saveCustomGestures(list: List<com.assistant.gemini.gesture.CustomGestureDefinition>) {
        customGesturesJson = json.encodeToString(list)
    }

    var knowledgePromptInjectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_KNOWLEDGE_PROMPT_INJECTION, true)
        set(value) = prefs.edit().putBoolean(KEY_KNOWLEDGE_PROMPT_INJECTION, value).apply()

    var disabledKnowledgeDocs: Set<String>
        get() = prefs.getStringSet(KEY_DISABLED_KNOWLEDGE_DOCS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_DISABLED_KNOWLEDGE_DOCS, value.toSet()).apply()

    var knowledgeFolderTreeUri: String
        get() = prefs.getString(KEY_KNOWLEDGE_FOLDER_TREE_URI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_KNOWLEDGE_FOLDER_TREE_URI, value.trim()).apply()

    var knowledgeFolderTreeLabel: String
        get() = prefs.getString(KEY_KNOWLEDGE_FOLDER_TREE_LABEL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_KNOWLEDGE_FOLDER_TREE_LABEL, value.trim()).apply()

    var gesturePowerMode: com.assistant.gemini.gesture.GesturePowerMode
        get() {
            val raw = prefs.getString(
                KEY_GESTURE_POWER_MODE,
                com.assistant.gemini.gesture.GesturePowerMode.FAST_CHARGING_ONLY.name
            )
            return runCatching { com.assistant.gemini.gesture.GesturePowerMode.valueOf(raw ?: "") }
                .getOrDefault(com.assistant.gemini.gesture.GesturePowerMode.FAST_CHARGING_ONLY)
        }
        set(value) = prefs.edit().putString(KEY_GESTURE_POWER_MODE, value.name).apply()

    var noseTouchAction: com.assistant.gemini.gesture.CameraGestureAction
        get() {
            val raw = prefs.getString(
                KEY_NOSE_TOUCH_ACTION,
                com.assistant.gemini.gesture.CameraGestureAction.PRIVACY_SHHH_MUTE.name
            )
            return runCatching { com.assistant.gemini.gesture.CameraGestureAction.valueOf(raw ?: "") }
                .getOrDefault(com.assistant.gemini.gesture.CameraGestureAction.PRIVACY_SHHH_MUTE)
        }
        set(value) = prefs.edit().putString(KEY_NOSE_TOUCH_ACTION, value.name).apply()

    var fingersAnswerMultipleChoice: Boolean
        get() = prefs.getBoolean(KEY_FINGERS_ANSWER_CHOICES, true)
        set(value) = prefs.edit().putBoolean(KEY_FINGERS_ANSWER_CHOICES, value).apply()

    fun getFingerGestureAction(fingerCount: Int): com.assistant.gemini.gesture.CameraGestureAction {
        val defaultAction = defaultFingerAction(fingerCount)
        val raw = prefs.getString("gesture_finger_action_$fingerCount", defaultAction.name)
        return runCatching { com.assistant.gemini.gesture.CameraGestureAction.valueOf(raw ?: "") }
            .getOrDefault(defaultAction)
    }

    fun setFingerGestureAction(
        fingerCount: Int,
        action: com.assistant.gemini.gesture.CameraGestureAction
    ) {
        prefs.edit().putString("gesture_finger_action_$fingerCount", action.name).apply()
    }

    var osmandFavoritesJson: String
        get() = prefs.getString(KEY_OSMAND_FAVORITES_JSON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OSMAND_FAVORITES_JSON, value).apply()

    var floatingBubblesEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOATING_BUBBLES_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_FLOATING_BUBBLES_ENABLED, value).apply()

    var enabledFloatingBubbles: Set<String>
        get() = prefs.getStringSet(KEY_ENABLED_FLOATING_BUBBLES, DEFAULT_FLOATING_BUBBLES)?.toSet()
            ?: DEFAULT_FLOATING_BUBBLES
        set(value) = prefs.edit().putStringSet(KEY_ENABLED_FLOATING_BUBBLES, value.toSet()).apply()

    fun getBubblePosition(bubbleId: String, defaultX: Int, defaultY: Int): Pair<Int, Int> {
        val x = prefs.getInt("bubble_pos_x_$bubbleId", defaultX)
        val y = prefs.getInt("bubble_pos_y_$bubbleId", defaultY)
        return x to y
    }

    fun saveBubblePosition(bubbleId: String, x: Int, y: Int) {
        prefs.edit()
            .putInt("bubble_pos_x_$bubbleId", x)
            .putInt("bubble_pos_y_$bubbleId", y)
            .apply()
    }

    // --- Curated OsmAnd Quick Favorites Order (long-press to replace slots) ---

    var osmandQuickFavoritesJson: String
        get() = prefs.getString(KEY_OSMAND_QUICK_FAVORITES_JSON, "") ?: ""
        set(value) = prefs.edit().putString(KEY_OSMAND_QUICK_FAVORITES_JSON, value).apply()

    // --- Navigation & Messaging App Disambiguation ---

    var askDisambiguationEnabled: Boolean
        get() = prefs.getBoolean(KEY_ASK_DISAMBIGUATION, true)
        set(value) = prefs.edit().putBoolean(KEY_ASK_DISAMBIGUATION, value).apply()

    // --- Background Voice Mode & Camera-Cutout Dynamic Waveform Pill ---

    var backgroundVoiceNoFocusSteal: Boolean
        get() = prefs.getBoolean(KEY_BG_VOICE_NO_FOCUS_STEAL, true)
        set(value) = prefs.edit().putBoolean(KEY_BG_VOICE_NO_FOCUS_STEAL, value).apply()

    var cutoutPillEnabled: Boolean
        get() = prefs.getBoolean(KEY_CUTOUT_PILL_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_CUTOUT_PILL_ENABLED, value).apply()

    /**
     * Assistant speaking waveform color inside the camera-cutout pill: "BLUE" (default), "RED", or "VIOLET".
     */
    var cutoutAssistantColor: String
        get() = prefs.getString(KEY_CUTOUT_ASSISTANT_COLOR, "BLUE") ?: "BLUE"
        set(value) = prefs.edit().putString(KEY_CUTOUT_ASSISTANT_COLOR, value.uppercase()).apply()

    var cutoutPillWidthDp: Int
        get() = prefs.getInt(KEY_CUTOUT_PILL_WIDTH_DP, DEFAULT_CUTOUT_PILL_WIDTH_DP).coerceIn(200, 360)
        set(value) = prefs.edit().putInt(KEY_CUTOUT_PILL_WIDTH_DP, value.coerceIn(200, 360)).apply()

    var cutoutPillHeightDp: Int
        get() = prefs.getInt(KEY_CUTOUT_PILL_HEIGHT_DP, DEFAULT_CUTOUT_PILL_HEIGHT_DP).coerceIn(36, 68)
        set(value) = prefs.edit().putInt(KEY_CUTOUT_PILL_HEIGHT_DP, value.coerceIn(36, 68)).apply()

    var cutoutPillTopOffsetDp: Int
        get() = prefs.getInt(KEY_CUTOUT_PILL_TOP_OFFSET_DP, DEFAULT_CUTOUT_PILL_TOP_OFFSET_DP).coerceIn(0, 120)
        set(value) = prefs.edit().putInt(KEY_CUTOUT_PILL_TOP_OFFSET_DP, value.coerceIn(0, 120)).apply()

    var cutoutPillCenterGapDp: Int
        get() = prefs.getInt(KEY_CUTOUT_PILL_CENTER_GAP_DP, DEFAULT_CUTOUT_PILL_CENTER_GAP_DP).coerceIn(0, 90)
        set(value) = prefs.edit().putInt(KEY_CUTOUT_PILL_CENTER_GAP_DP, value.coerceIn(0, 90)).apply()

    fun resetCutoutPillDimensions() {
        cutoutPillWidthDp = DEFAULT_CUTOUT_PILL_WIDTH_DP
        cutoutPillHeightDp = DEFAULT_CUTOUT_PILL_HEIGHT_DP
        cutoutPillTopOffsetDp = DEFAULT_CUTOUT_PILL_TOP_OFFSET_DP
        cutoutPillCenterGapDp = DEFAULT_CUTOUT_PILL_CENTER_GAP_DP
    }

    // --- Per-Bubble Individual Size, Color & Opacity ---

    fun getBubbleSizeDp(bubbleId: String): Int =
        prefs.getInt("bubble_size_dp_$bubbleId", DEFAULT_BUBBLE_SIZE_DP).coerceIn(MIN_BUBBLE_SIZE_DP, MAX_BUBBLE_SIZE_DP)

    fun saveBubbleSizeDp(bubbleId: String, sizeDp: Int) {
        prefs.edit().putInt("bubble_size_dp_$bubbleId", sizeDp.coerceIn(MIN_BUBBLE_SIZE_DP, MAX_BUBBLE_SIZE_DP)).apply()
    }

    fun getBubbleColorArgb(bubbleId: String): Int? {
        val key = "bubble_color_argb_$bubbleId"
        return if (prefs.contains(key)) prefs.getInt(key, 0) else null
    }

    fun saveBubbleColorArgb(bubbleId: String, argb: Int?) {
        val editor = prefs.edit()
        val key = "bubble_color_argb_$bubbleId"
        if (argb == null) editor.remove(key) else editor.putInt(key, argb)
        editor.apply()
    }

    fun getBubbleAlphaPercent(bubbleId: String): Int =
        prefs.getInt("bubble_alpha_pct_$bubbleId", DEFAULT_BUBBLE_ALPHA_PCT).coerceIn(45, 100)

    fun saveBubbleAlphaPercent(bubbleId: String, percent: Int) {
        prefs.edit().putInt("bubble_alpha_pct_$bubbleId", percent.coerceIn(45, 100)).apply()
    }

    fun resetBubbleCustomization(bubbleId: String) {
        prefs.edit()
            .remove("bubble_size_dp_$bubbleId")
            .remove("bubble_color_argb_$bubbleId")
            .remove("bubble_alpha_pct_$bubbleId")
            .apply()
    }

    // --- Pixel Watch / Wear OS Zero-Sideload Companion Bridge ---

    var wearCompanionEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEAR_COMPANION_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WEAR_COMPANION_ENABLED, value).apply()

    var wearSpeakRepliesOnPhone: Boolean
        get() = prefs.getBoolean(KEY_WEAR_SPEAK_ON_PHONE, false)
        set(value) = prefs.edit().putBoolean(KEY_WEAR_SPEAK_ON_PHONE, value).apply()

    fun hasActiveAiKey(): Boolean = when (aiProvider) {
        AiProvider.GEMINI -> geminiApiKey.isNotBlank()
        AiProvider.OPENAI -> openAiApiKey.isNotBlank()
        AiProvider.XAI -> xaiApiKey.isNotBlank()
        AiProvider.ANTHROPIC -> anthropicApiKey.isNotBlank()
        AiProvider.OPENROUTER -> openRouterApiKey.isNotBlank()
        AiProvider.DEEPSEEK -> deepSeekApiKey.isNotBlank()
        AiProvider.PERPLEXITY -> perplexityApiKey.isNotBlank()
        AiProvider.MISTRAL -> mistralApiKey.isNotBlank()
        AiProvider.CUSTOM_OPENAI -> customOpenAiBaseUrl.isNotBlank()
        AiProvider.GEMINI_NANO -> true
        AiProvider.LOCAL_OFFLINE -> true
    }

    fun activeAiLabel(): String = when (aiProvider) {
        AiProvider.GEMINI -> "Gemini"
        AiProvider.OPENAI -> "ChatGPT"
        AiProvider.XAI -> "Grok"
        AiProvider.ANTHROPIC -> "Claude"
        AiProvider.OPENROUTER -> "OpenRouter"
        AiProvider.DEEPSEEK -> "DeepSeek"
        AiProvider.PERPLEXITY -> "Perplexity"
        AiProvider.MISTRAL -> "Mistral"
        AiProvider.CUSTOM_OPENAI -> "Custom AI"
        AiProvider.GEMINI_NANO -> "Gemini Nano"
        AiProvider.LOCAL_OFFLINE -> "Offline LLM"
    }

    fun getAllFingerGestureActions(): Map<Int, String> =
        (1..5).associateWith { getFingerGestureAction(it).name }

    fun getAllBubbleSizesDp(): Map<String, Int> {
        val prefix = "bubble_size_dp_"
        val out = linkedMapOf<String, Int>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(prefix) && v is Int) {
                out[k.removePrefix(prefix)] = v
            }
        }
        return out
    }

    fun getAllBubbleColorsArgb(): Map<String, Int> {
        val prefix = "bubble_color_argb_"
        val out = linkedMapOf<String, Int>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(prefix) && v is Int) {
                out[k.removePrefix(prefix)] = v
            }
        }
        return out
    }

    fun getAllBubbleAlphasPct(): Map<String, Int> {
        val prefix = "bubble_alpha_pct_"
        val out = linkedMapOf<String, Int>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith(prefix) && v is Int) {
                out[k.removePrefix(prefix)] = v
            }
        }
        return out
    }

    fun getAllBubblePositions(): Map<String, List<Int>> {
        val xPrefix = "bubble_pos_x_"
        val yPrefix = "bubble_pos_y_"
        val ids = linkedSetOf<String>()
        prefs.all.keys.forEach { k ->
            when {
                k.startsWith(xPrefix) -> ids += k.removePrefix(xPrefix)
                k.startsWith(yPrefix) -> ids += k.removePrefix(yPrefix)
            }
        }
        val out = linkedMapOf<String, List<Int>>()
        ids.forEach { id ->
            val x = prefs.getInt("$xPrefix$id", Int.MIN_VALUE)
            val y = prefs.getInt("$yPrefix$id", Int.MIN_VALUE)
            if (x != Int.MIN_VALUE && y != Int.MIN_VALUE) {
                out[id] = listOf(x, y)
            }
        }
        return out
    }

    /**
     * Captures every persisted preference in `gemini_assistant_prefs` (excluding only
     * device-local SAF URI grants & transient backup status labels, and excluding secret keys
     * when [includeSecrets] is false).
     */
    fun exportRawPreferences(includeSecrets: Boolean): RawPreferencesSnapshot {
        val strings = linkedMapOf<String, String>()
        val booleans = linkedMapOf<String, Boolean>()
        val ints = linkedMapOf<String, Int>()
        val longs = linkedMapOf<String, Long>()
        val floats = linkedMapOf<String, Float>()
        val stringSets = linkedMapOf<String, List<String>>()

        prefs.all.toSortedMap().forEach { (key, value) ->
            if (key in DEVICE_LOCAL_TRANSIENT_KEYS) return@forEach
            if (!includeSecrets && key in SECRET_PREF_KEYS) return@forEach
            when (value) {
                is String -> strings[key] = value
                is Boolean -> booleans[key] = value
                is Int -> ints[key] = value
                is Long -> longs[key] = value
                is Float -> floats[key] = value
                is Set<*> -> stringSets[key] = value.filterIsInstance<String>().sorted()
            }
        }

        return RawPreferencesSnapshot(
            strings = strings,
            booleans = booleans,
            ints = ints,
            longs = longs,
            floats = floats,
            stringSets = stringSets
        )
    }

    /**
     * Restores all preferences from a [RawPreferencesSnapshot], always protecting
     * device-local SAF URI grants / device identity, skipping secret keys when [includeSecrets]
     * is false, and optionally preserving this device's screen-specific layout (cutout pill
     * dimensions & floating bubble sizes/positions) when migrating across different screen sizes.
     */
    fun importRawPreferences(
        snapshot: RawPreferencesSnapshot,
        includeSecrets: Boolean,
        preserveScreenLayout: Boolean = false
    ) {
        val editor = prefs.edit()
        fun allowed(key: String): Boolean =
            key !in DEVICE_LOCAL_TRANSIENT_KEYS &&
                (includeSecrets || key !in SECRET_PREF_KEYS) &&
                (!preserveScreenLayout || !isScreenLayoutPrefKey(key))

        snapshot.strings.forEach { (k, v) -> if (allowed(k)) editor.putString(k, v) }
        snapshot.booleans.forEach { (k, v) -> if (allowed(k)) editor.putBoolean(k, v) }
        snapshot.ints.forEach { (k, v) -> if (allowed(k)) editor.putInt(k, v) }
        snapshot.longs.forEach { (k, v) -> if (allowed(k)) editor.putLong(k, v) }
        snapshot.floats.forEach { (k, v) -> if (allowed(k)) editor.putFloat(k, v) }
        snapshot.stringSets.forEach { (k, v) -> if (allowed(k)) editor.putStringSet(k, v.toSet()) }
        editor.apply()
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val DEFAULT_OPENAI_MODEL = "gpt-5-mini"
        const val DEFAULT_XAI_MODEL = "grok-3-mini"
        const val DEFAULT_ANTHROPIC_MODEL = "claude-sonnet-4-5"
        const val DEFAULT_OPENROUTER_MODEL = "google/gemini-3.5-flash-lite"
        const val DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
        const val DEFAULT_PERPLEXITY_MODEL = "sonar"
        const val DEFAULT_MISTRAL_MODEL = "mistral-small-latest"
        const val DEFAULT_CUSTOM_OPENAI_URL = "http://127.0.0.1:11434/v1"
        const val DEFAULT_CUSTOM_OPENAI_MODEL = "llama3.2"
        const val DEFAULT_OFFLINE_MODEL_ID = "gemma_4_e4b_it"
        const val DEFAULT_GITHUB_REPO = "1ZachM/assistants-assistant"
        const val DEFAULT_WAKE_PHRASES = "okay friday, hey friday"
        const val DEFAULT_TTS_SPEECH_RATE = 1.0f
        const val DEFAULT_TTS_PITCH = 1.0f
        const val DEFAULT_CONVERSATION_TIMEOUT_SEC = 8
        const val MAX_CONVERSATION_TIMEOUT_SEC = 600
        const val CONVERSATION_TIMEOUT_CONTINUOUS = -1
        const val DEFAULT_ACCENT_COLOR_ARGB = 0xFF38BDF8L

        val DEFAULT_FLOATING_BUBBLES = setOf("BRING_FORWARD", "WAKE_TOGGLE", "GESTURE_TOGGLE", "QUICK_MIC")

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

        val OPENAI_MODELS = listOf(
            "gpt-5-mini",
            "gpt-5",
            "gpt-4.1-mini",
            "gpt-4.1",
            "gpt-4o",
            "o4-mini"
        )

        val XAI_MODELS = listOf(
            "grok-4",
            "grok-3",
            "grok-3-mini",
            "grok-3-fast"
        )

        val ANTHROPIC_MODELS = listOf(
            "claude-sonnet-4-5",
            "claude-opus-4-1",
            "claude-3-5-haiku-latest"
        )

        val OPENROUTER_PRESET_MODELS = listOf(
            "google/gemini-3.5-flash-lite",
            "google/gemini-3.6-flash",
            "openai/gpt-5-mini",
            "x-ai/grok-4",
            "anthropic/claude-sonnet-4.5",
            "deepseek/deepseek-chat",
            "meta-llama/llama-3.3-70b-instruct"
        )

        val DEEPSEEK_MODELS = listOf(
            "deepseek-chat",
            "deepseek-reasoner"
        )

        val PERPLEXITY_MODELS = listOf(
            "sonar",
            "sonar-pro",
            "sonar-reasoning-pro"
        )

        val MISTRAL_MODELS = listOf(
            "mistral-small-latest",
            "mistral-large-latest",
            "codestral-latest"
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
        private const val KEY_OPENAI_API_KEY = "openai_api_key"
        private const val KEY_OPENAI_MODEL = "openai_model"
        private const val KEY_XAI_API_KEY = "xai_api_key"
        private const val KEY_XAI_MODEL = "xai_model"
        private const val KEY_ANTHROPIC_API_KEY = "anthropic_api_key"
        private const val KEY_ANTHROPIC_MODEL = "anthropic_model"
        private const val KEY_OPENROUTER_API_KEY = "openrouter_api_key"
        private const val KEY_OPENROUTER_MODEL = "openrouter_model"
        private const val KEY_DEEPSEEK_API_KEY = "deepseek_api_key"
        private const val KEY_DEEPSEEK_MODEL = "deepseek_model"
        private const val KEY_PERPLEXITY_API_KEY = "perplexity_api_key"
        private const val KEY_PERPLEXITY_MODEL = "perplexity_model"
        private const val KEY_MISTRAL_API_KEY = "mistral_api_key"
        private const val KEY_MISTRAL_MODEL = "mistral_model"
        private const val KEY_CUSTOM_OPENAI_URL = "custom_openai_url"
        private const val KEY_CUSTOM_OPENAI_KEY = "custom_openai_key"
        private const val KEY_CUSTOM_OPENAI_MODEL = "custom_openai_model"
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
        private const val KEY_AUTO_WAKE_ON_LAUNCH = "auto_wake_on_launch"
        private const val KEY_WAKE_PHRASES = "wake_phrases"
        private const val KEY_TRIGGER_HAPTIC = "trigger_haptic"
        private const val KEY_HAND_GESTURE_ENABLED = "hand_gesture_enabled"
        private const val KEY_HEAD_GESTURE_SENSITIVITY = "head_gesture_sensitivity"
        private const val KEY_HAND_GESTURE_SENSITIVITY = "hand_gesture_sensitivity"
        private const val KEY_CUSTOM_GESTURES_JSON = "custom_gestures_json"
        private const val KEY_KNOWLEDGE_PROMPT_INJECTION = "knowledge_prompt_injection"
        private const val KEY_DISABLED_KNOWLEDGE_DOCS = "disabled_knowledge_docs"
        private const val KEY_KNOWLEDGE_FOLDER_TREE_URI = "knowledge_folder_tree_uri"
        private const val KEY_KNOWLEDGE_FOLDER_TREE_LABEL = "knowledge_folder_tree_label"
        private const val KEY_GESTURE_POWER_MODE = "gesture_power_mode"
        const val DEFAULT_GESTURE_SENSITIVITY = 1.0f
        private const val KEY_NOSE_TOUCH_ACTION = "nose_touch_action"
        private const val KEY_FINGERS_ANSWER_CHOICES = "fingers_answer_choices"
        private const val KEY_OSMAND_FAVORITES_JSON = "osmand_favorites_json"
        private const val KEY_FLOATING_BUBBLES_ENABLED = "floating_bubbles_enabled"

        fun defaultFingerAction(fingerCount: Int): com.assistant.gemini.gesture.CameraGestureAction =
            when (fingerCount) {
                1 -> com.assistant.gemini.gesture.CameraGestureAction.START_VOICE_MIC
                2 -> com.assistant.gemini.gesture.CameraGestureAction.ANSWER_NO
                3 -> com.assistant.gemini.gesture.CameraGestureAction.TOGGLE_FLASHLIGHT
                4 -> com.assistant.gemini.gesture.CameraGestureAction.BRING_APP_FORWARD
                5 -> com.assistant.gemini.gesture.CameraGestureAction.MUTE_STOP_SPEECH
                else -> com.assistant.gemini.gesture.CameraGestureAction.NONE
            }
        private const val KEY_ENABLED_FLOATING_BUBBLES = "enabled_floating_bubbles"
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
        private const val KEY_MEMORY_SYNC_TREE_URI = "memory_sync_tree_uri"
        private const val KEY_MEMORY_SYNC_TREE_LABEL = "memory_sync_tree_label"
        private const val KEY_MEMORY_SYNC_LINKED_FILE_URI = "memory_sync_linked_file_uri"
        private const val KEY_MEMORY_SYNC_LINKED_FILE_LABEL = "memory_sync_linked_file_label"
        private const val KEY_SETTINGS_BACKUP_SAF_URI = "settings_backup_saf_uri"
        private const val KEY_SETTINGS_BACKUP_INCLUDE_SECRETS = "settings_backup_include_secrets"
        private const val KEY_WEBDAV_URL = "webdav_url"
        private const val KEY_WEBDAV_USERNAME = "webdav_username"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"
        private const val KEY_WEBDAV_FOLDER_PATH = "webdav_folder_path"
        private const val KEY_LAST_SETTINGS_BACKUP_SUMMARY = "last_settings_backup_summary"
        private const val KEY_OSMAND_QUICK_FAVORITES_JSON = "osmand_quick_favorites_json"
        private const val KEY_ASK_DISAMBIGUATION = "ask_disambiguation_enabled"
        private const val KEY_BG_VOICE_NO_FOCUS_STEAL = "bg_voice_no_focus_steal"
        const val DEFAULT_CUTOUT_PILL_WIDTH_DP = 276
        const val DEFAULT_CUTOUT_PILL_HEIGHT_DP = 46
        const val DEFAULT_CUTOUT_PILL_TOP_OFFSET_DP = 38
        const val DEFAULT_CUTOUT_PILL_CENTER_GAP_DP = 34
        const val DEFAULT_BUBBLE_SIZE_DP = 56
        const val MIN_BUBBLE_SIZE_DP = 40
        const val MAX_BUBBLE_SIZE_DP = 96
        const val DEFAULT_BUBBLE_ALPHA_PCT = 92

        private const val KEY_CUTOUT_PILL_ENABLED = "cutout_pill_enabled"
        private const val KEY_CUTOUT_ASSISTANT_COLOR = "cutout_assistant_color"
        private const val KEY_CUTOUT_PILL_WIDTH_DP = "cutout_pill_width_dp"
        private const val KEY_CUTOUT_PILL_HEIGHT_DP = "cutout_pill_height_dp"
        private const val KEY_CUTOUT_PILL_TOP_OFFSET_DP = "cutout_pill_top_offset_dp"
        private const val KEY_CUTOUT_PILL_CENTER_GAP_DP = "cutout_pill_center_gap_dp"
        private const val KEY_WEAR_COMPANION_ENABLED = "wear_companion_enabled"
        private const val KEY_WEAR_SPEAK_ON_PHONE = "wear_speak_on_phone"
        private const val KEY_DEVICE_SYNC_NAME = "device_sync_name"
        private const val KEY_KEEP_DEVICE_LAYOUT_ON_RESTORE = "keep_device_layout_on_restore"
        private const val KEY_GESTURE_HELMET_MODE = "gesture_helmet_mode"
        private const val KEY_GESTURE_GLOVES_MODE = "gesture_gloves_mode"
        private const val KEY_GESTURE_VIBRATION_DAMPING = "gesture_vibration_damping"
        private const val KEY_GESTURE_VIOLENT_AUTO_PAUSE = "gesture_violent_auto_pause"
        private const val KEY_GESTURE_VIOLENT_GYRO_DEG_S = "gesture_violent_gyro_deg_s"
        private const val KEY_GESTURE_VIOLENT_SHOCK_G = "gesture_violent_shock_g"
        private const val KEY_GESTURE_VIOLENT_RESUME_SEC = "gesture_violent_resume_sec"
        private const val KEY_GESTURE_OFFROAD_CALIB_SUMMARY = "gesture_offroad_calib_summary"
        private const val KEY_GESTURE_ADAPTIVE_TERRAIN = "gesture_adaptive_terrain_enabled"
        private const val KEY_CONTEXT_SENSITIVE_ASSISTANT = "context_sensitive_assistant_enabled"
        private const val KEY_MOTION_TELEMETRY_SOURCE = "motion_telemetry_source"
        private const val KEY_ACTIVE_VEHICLE_PROFILE_ID = "active_vehicle_profile_id"
        private const val KEY_VEHICLE_PROFILES_JSON = "vehicle_profiles_json"
        private const val KEY_ACTIVE_MOUNT_LOCATION = "active_mount_location"
        private const val KEY_MANUAL_PROFILE_OVERRIDE = "manual_profile_override"
        private const val KEY_AUTO_MATCH_PROFILE = "auto_match_profile_enabled"
        private const val KEY_TELEMETRY_AUTH_TOKEN = "telemetry_auth_token"
        private const val KEY_TELEMETRY_ALLOWED_SOURCES = "telemetry_allowed_sources"
        private const val KEY_CALIBRATION_HISTORY_JSON = "calibration_history_json"
        private const val KEY_CRASH_SOS_CONFIG_JSON = "crash_sos_config_json"
        private const val KEY_SETTINGS_SECTION_ORDER = "settings_section_order"
        const val DEFAULT_VIBRATION_DAMPING = 0.0f
        val VIOLENT_RESUME_PRESETS_SEC = listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f, 5.0f)
        private const val KEY_BATTERY_GUARD_ENABLED = "battery_guard_enabled"
        private const val KEY_BATTERY_GUARD_THRESHOLD_PCT = "battery_guard_threshold_pct"
        private const val KEY_BATTERY_GUARD_RESUME_ON_CHARGE = "battery_guard_resume_on_charge"
        private const val KEY_BATTERY_GUARD_FEATURES = "battery_guard_features"
        const val DEFAULT_BATTERY_GUARD_THRESHOLD_PCT = 20
        val BATTERY_GUARD_PRESETS = listOf(10, 15, 20, 25, 30, 40, 50)

        fun sanitizeDeviceName(raw: String): String =
            raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .trim('_')
                .take(32)

        fun isScreenLayoutPrefKey(key: String): Boolean =
            key == KEY_CUTOUT_PILL_WIDTH_DP ||
                key == KEY_CUTOUT_PILL_HEIGHT_DP ||
                key == KEY_CUTOUT_PILL_TOP_OFFSET_DP ||
                key == KEY_CUTOUT_PILL_CENTER_GAP_DP ||
                key.startsWith("bubble_pos_x_") ||
                key.startsWith("bubble_pos_y_") ||
                key.startsWith("bubble_size_dp_")

        val SECRET_PREF_KEYS: Set<String> = setOf(
            KEY_GEMINI_API_KEY,
            KEY_OPENROUTER_API_KEY,
            KEY_OPENAI_API_KEY,
            KEY_XAI_API_KEY,
            KEY_ANTHROPIC_API_KEY,
            KEY_DEEPSEEK_API_KEY,
            KEY_PERPLEXITY_API_KEY,
            KEY_MISTRAL_API_KEY,
            KEY_CUSTOM_OPENAI_KEY,
            KEY_HUGGINGFACE_TOKEN,
            KEY_TELEGRAM_API_ID,
            KEY_TELEGRAM_API_HASH,
            KEY_WEBDAV_PASSWORD,
            KEY_TELEMETRY_AUTH_TOKEN
        )

        val DEVICE_LOCAL_TRANSIENT_KEYS: Set<String> = setOf(
            KEY_DEVICE_SYNC_NAME,
            KEY_DRIVE_MEMORY_SUBFOLDER,
            KEY_KEEP_DEVICE_LAYOUT_ON_RESTORE,
            KEY_SETTINGS_BACKUP_SAF_URI,
            KEY_MEMORY_SYNC_TREE_URI,
            KEY_MEMORY_SYNC_LINKED_FILE_URI,
            KEY_KNOWLEDGE_FOLDER_TREE_URI,
            KEY_LAST_SETTINGS_BACKUP_SUMMARY,
            KEY_DRIVE_LAST_MEMORY_BACKUP_MS,
            KEY_DRIVE_LAST_MEMORY_BACKUP_SUMMARY
        )
    }
}

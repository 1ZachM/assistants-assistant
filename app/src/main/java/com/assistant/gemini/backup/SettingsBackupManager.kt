package com.assistant.gemini.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.assistant.gemini.ai.AiProvider
import com.assistant.gemini.data.AppInteractionConfig
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.data.ButtonTriggerType
import com.assistant.gemini.data.RawPreferencesSnapshot
import com.assistant.gemini.data.TelegramDeliveryMode
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.sync.DriveMemorySyncManager
import com.assistant.gemini.ui.AppThemeMode
import com.assistant.gemini.ui.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class SettingsBackupPayload(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val createdAtIso: String,
    val sourceDeviceName: String = "",
    val includesSecrets: Boolean = true,
    val onboardingCompleted: Boolean = true,
    val settingsBackupIncludeSecrets: Boolean = true,
    val aiProvider: String = AiProvider.GEMINI.name,
    val geminiModel: String = AppPreferences.DEFAULT_GEMINI_MODEL,
    val openRouterModel: String = AppPreferences.DEFAULT_OPENROUTER_MODEL,
    val openAiModel: String = AppPreferences.DEFAULT_OPENAI_MODEL,
    val xaiModel: String = AppPreferences.DEFAULT_XAI_MODEL,
    val anthropicModel: String = AppPreferences.DEFAULT_ANTHROPIC_MODEL,
    val deepSeekModel: String = AppPreferences.DEFAULT_DEEPSEEK_MODEL,
    val perplexityModel: String = AppPreferences.DEFAULT_PERPLEXITY_MODEL,
    val mistralModel: String = AppPreferences.DEFAULT_MISTRAL_MODEL,
    val customOpenAiBaseUrl: String = AppPreferences.DEFAULT_CUSTOM_OPENAI_URL,
    val customOpenAiModel: String = AppPreferences.DEFAULT_CUSTOM_OPENAI_MODEL,
    val offlineSelectedModelId: String = AppPreferences.DEFAULT_OFFLINE_MODEL_ID,
    val offlineBackendPreference: String = "auto",
    val telegramMode: String = TelegramDeliveryMode.AUTO.name,
    val osmandDefaultProfile: String = "car",
    val autoListenForConfirmation: Boolean = true,
    val speakResponses: Boolean = true,
    val ttsSpeechRate: Float = AppPreferences.DEFAULT_TTS_SPEECH_RATE,
    val ttsPitch: Float = AppPreferences.DEFAULT_TTS_PITCH,
    val ttsVoiceName: String = "",
    val conversationModeEnabled: Boolean = true,
    val conversationFollowUpTimeoutSec: Int = AppPreferences.DEFAULT_CONVERSATION_TIMEOUT_SEC,
    val themeMode: String = AppThemeMode.DARK.name,
    val oledBlackEnabled: Boolean = false,
    val accentColorArgb: Long = AppPreferences.DEFAULT_ACCENT_COLOR_ARGB,
    val githubRepo: String = AppPreferences.DEFAULT_GITHUB_REPO,
    val buttonTriggerType: String = ButtonTriggerType.DOUBLE_TAP_VOLUME_UP.name,
    val wakeWordEnabled: Boolean = false,
    val autoWakeOnAppLaunch: Boolean = true,
    val wakePhrasesRaw: String = AppPreferences.DEFAULT_WAKE_PHRASES,
    val triggerHapticFeedback: Boolean = true,
    val handGestureEnabled: Boolean = false,
    val headGestureSensitivity: Float = AppPreferences.DEFAULT_GESTURE_SENSITIVITY,
    val handGestureSensitivity: Float = AppPreferences.DEFAULT_GESTURE_SENSITIVITY,
    val customGesturesJson: String = "",
    val fingerGestureActions: Map<Int, String> = emptyMap(),
    val knowledgePromptInjectionEnabled: Boolean = true,
    val disabledKnowledgeDocs: Set<String> = emptySet(),
    val gesturePowerMode: String = com.assistant.gemini.gesture.GesturePowerMode.FAST_CHARGING_ONLY.name,
    val noseTouchAction: String = com.assistant.gemini.gesture.CameraGestureAction.PRIVACY_SHHH_MUTE.name,
    val fingersAnswerMultipleChoice: Boolean = true,
    val osmandFavoritesJson: String = "",
    val osmandQuickFavoritesJson: String = "",
    val askDisambiguationEnabled: Boolean = true,
    val backgroundVoiceNoFocusSteal: Boolean = true,
    val cutoutPillEnabled: Boolean = true,
    val cutoutAssistantColor: String = "BLUE",
    val cutoutPillWidthDp: Int = AppPreferences.DEFAULT_CUTOUT_PILL_WIDTH_DP,
    val cutoutPillHeightDp: Int = AppPreferences.DEFAULT_CUTOUT_PILL_HEIGHT_DP,
    val cutoutPillTopOffsetDp: Int = AppPreferences.DEFAULT_CUTOUT_PILL_TOP_OFFSET_DP,
    val cutoutPillCenterGapDp: Int = AppPreferences.DEFAULT_CUTOUT_PILL_CENTER_GAP_DP,
    val wearCompanionEnabled: Boolean = false,
    val wearSpeakRepliesOnPhone: Boolean = false,
    val floatingBubblesEnabled: Boolean = false,
    val enabledFloatingBubbles: Set<String> = AppPreferences.DEFAULT_FLOATING_BUBBLES,
    val bubbleSizesDp: Map<String, Int> = emptyMap(),
    val bubbleColorsArgb: Map<String, Int> = emptyMap(),
    val bubbleAlphasPct: Map<String, Int> = emptyMap(),
    val bubblePositions: Map<String, List<Int>> = emptyMap(),
    val taskerEnabled: Boolean = true,
    val porterEnabled: Boolean = true,
    val porterAutoRunWithoutConfirmation: Boolean = true,
    val taskerAutoRunWithoutConfirmation: Boolean = true,
    val telegramAutoRunWithoutConfirmation: Boolean = false,
    val osmandAutoRunWithoutConfirmation: Boolean = true,
    val memoryAutoLearnEnabled: Boolean = true,
    val memoryPromptInjectionEnabled: Boolean = true,
    val driveAccountEmail: String = "",
    val driveMemorySubfolder: String = "",
    val driveAutoBackupMemory: Boolean = false,
    val webDavUrl: String = "",
    val webDavUsername: String = "",
    val webDavFolderPath: String = "AssistantBackups/Settings",
    val appConfigs: Map<String, AppInteractionConfig> = emptyMap(),
    // Complete SharedPreferences catch-all snapshot (excluding device-local SAF URI grants)
    val rawPreferences: RawPreferencesSnapshot? = null,
    // Optional secrets (included by default; omitted only if user turns off Include Secrets)
    val geminiApiKey: String? = null,
    val openRouterApiKey: String? = null,
    val openAiApiKey: String? = null,
    val xaiApiKey: String? = null,
    val anthropicApiKey: String? = null,
    val deepSeekApiKey: String? = null,
    val perplexityApiKey: String? = null,
    val mistralApiKey: String? = null,
    val customOpenAiApiKey: String? = null,
    val huggingFaceToken: String? = null,
    val telegramApiId: Int? = null,
    val telegramApiHash: String? = null,
    val webDavPassword: String? = null
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 2
    }
}

/**
 * Backup & restore manager for ALL App Settings and Per-App Configurations
 * (Telegram, OsmAnd + favorites, AI providers & keys, voice/TTS, triggers, gestures,
 * cutout pill, floating bubbles, Wear companion, WebDAV, and Apps-tab rules).
 *
 * Completely separate from the Room AI Learning Memory DB (`assistant_memory.db`).
 * Supports:
 * 1. Local Storage & Cloud Providers via Android Storage Access Framework (Google Drive,
 *    Nextcloud app, MEGA, OneDrive, Proton Drive, Syncthing, SD card, etc.).
 * 2. Persistent SAF backup folder for one-tap saves.
 * 3. Direct Nextcloud / WebDAV upload & download over HTTPS.
 * 4. Optional Google Drive upload to `AssistantBackups/SettingsBackups/`.
 */
class SettingsBackupManager(
    private val context: Context?,
    private val preferences: AppPreferences,
    private val onThemeRestored: (ThemeSettings) -> Unit = {},
    private val onSettingsRestored: () -> Unit = {}
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun buildPayload(includeSecrets: Boolean): SettingsBackupPayload {
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())
        return SettingsBackupPayload(
            formatVersion = SettingsBackupPayload.CURRENT_FORMAT_VERSION,
            createdAtIso = stamp,
            sourceDeviceName = preferences.effectiveDeviceSyncName(),
            includesSecrets = includeSecrets,
            onboardingCompleted = preferences.onboardingCompleted,
            settingsBackupIncludeSecrets = preferences.settingsBackupIncludeSecrets,
            aiProvider = preferences.aiProvider.name,
            geminiModel = preferences.geminiModel,
            openRouterModel = preferences.openRouterModel,
            openAiModel = preferences.openAiModel,
            xaiModel = preferences.xaiModel,
            anthropicModel = preferences.anthropicModel,
            deepSeekModel = preferences.deepSeekModel,
            perplexityModel = preferences.perplexityModel,
            mistralModel = preferences.mistralModel,
            customOpenAiBaseUrl = preferences.customOpenAiBaseUrl,
            customOpenAiModel = preferences.customOpenAiModel,
            offlineSelectedModelId = preferences.offlineSelectedModelId,
            offlineBackendPreference = preferences.offlineBackendPreference,
            telegramMode = preferences.telegramMode.name,
            osmandDefaultProfile = preferences.osmandDefaultProfile,
            autoListenForConfirmation = preferences.autoListenForConfirmation,
            speakResponses = preferences.speakResponses,
            ttsSpeechRate = preferences.ttsSpeechRate,
            ttsPitch = preferences.ttsPitch,
            ttsVoiceName = preferences.ttsVoiceName,
            conversationModeEnabled = preferences.conversationModeEnabled,
            conversationFollowUpTimeoutSec = preferences.conversationFollowUpTimeoutSec,
            themeMode = preferences.themeMode.name,
            oledBlackEnabled = preferences.oledBlackEnabled,
            accentColorArgb = preferences.accentColorArgb,
            githubRepo = preferences.githubRepo,
            buttonTriggerType = preferences.buttonTriggerType.name,
            wakeWordEnabled = preferences.wakeWordEnabled,
            autoWakeOnAppLaunch = preferences.autoWakeOnAppLaunch,
            wakePhrasesRaw = preferences.wakePhrasesRaw,
            triggerHapticFeedback = preferences.triggerHapticFeedback,
            handGestureEnabled = preferences.handGestureEnabled,
            headGestureSensitivity = preferences.headGestureSensitivity,
            handGestureSensitivity = preferences.handGestureSensitivity,
            customGesturesJson = preferences.customGesturesJson,
            fingerGestureActions = preferences.getAllFingerGestureActions(),
            knowledgePromptInjectionEnabled = preferences.knowledgePromptInjectionEnabled,
            disabledKnowledgeDocs = preferences.disabledKnowledgeDocs,
            gesturePowerMode = preferences.gesturePowerMode.name,
            noseTouchAction = preferences.noseTouchAction.name,
            fingersAnswerMultipleChoice = preferences.fingersAnswerMultipleChoice,
            osmandFavoritesJson = preferences.osmandFavoritesJson,
            osmandQuickFavoritesJson = preferences.osmandQuickFavoritesJson,
            askDisambiguationEnabled = preferences.askDisambiguationEnabled,
            backgroundVoiceNoFocusSteal = preferences.backgroundVoiceNoFocusSteal,
            cutoutPillEnabled = preferences.cutoutPillEnabled,
            cutoutAssistantColor = preferences.cutoutAssistantColor,
            cutoutPillWidthDp = preferences.cutoutPillWidthDp,
            cutoutPillHeightDp = preferences.cutoutPillHeightDp,
            cutoutPillTopOffsetDp = preferences.cutoutPillTopOffsetDp,
            cutoutPillCenterGapDp = preferences.cutoutPillCenterGapDp,
            wearCompanionEnabled = preferences.wearCompanionEnabled,
            wearSpeakRepliesOnPhone = preferences.wearSpeakRepliesOnPhone,
            floatingBubblesEnabled = preferences.floatingBubblesEnabled,
            enabledFloatingBubbles = preferences.enabledFloatingBubbles,
            bubbleSizesDp = preferences.getAllBubbleSizesDp(),
            bubbleColorsArgb = preferences.getAllBubbleColorsArgb(),
            bubbleAlphasPct = preferences.getAllBubbleAlphasPct(),
            bubblePositions = preferences.getAllBubblePositions(),
            taskerEnabled = preferences.taskerEnabled,
            porterEnabled = preferences.porterEnabled,
            porterAutoRunWithoutConfirmation = preferences.porterAutoRunWithoutConfirmation,
            taskerAutoRunWithoutConfirmation = preferences.taskerAutoRunWithoutConfirmation,
            telegramAutoRunWithoutConfirmation = preferences.telegramAutoRunWithoutConfirmation,
            osmandAutoRunWithoutConfirmation = preferences.osmandAutoRunWithoutConfirmation,
            memoryAutoLearnEnabled = preferences.memoryAutoLearnEnabled,
            memoryPromptInjectionEnabled = preferences.memoryPromptInjectionEnabled,
            driveAccountEmail = preferences.driveAccountEmail,
            driveMemorySubfolder = preferences.driveMemorySubfolder,
            driveAutoBackupMemory = preferences.driveAutoBackupMemory,
            webDavUrl = preferences.webDavUrl,
            webDavUsername = preferences.webDavUsername,
            webDavFolderPath = preferences.webDavFolderPath,
            appConfigs = preferences.getAppConfigs(),
            rawPreferences = preferences.exportRawPreferences(includeSecrets),
            geminiApiKey = if (includeSecrets) preferences.geminiApiKey else null,
            openRouterApiKey = if (includeSecrets) preferences.openRouterApiKey else null,
            openAiApiKey = if (includeSecrets) preferences.openAiApiKey else null,
            xaiApiKey = if (includeSecrets) preferences.xaiApiKey else null,
            anthropicApiKey = if (includeSecrets) preferences.anthropicApiKey else null,
            deepSeekApiKey = if (includeSecrets) preferences.deepSeekApiKey else null,
            perplexityApiKey = if (includeSecrets) preferences.perplexityApiKey else null,
            mistralApiKey = if (includeSecrets) preferences.mistralApiKey else null,
            customOpenAiApiKey = if (includeSecrets) preferences.customOpenAiApiKey else null,
            huggingFaceToken = if (includeSecrets) preferences.huggingFaceToken else null,
            telegramApiId = if (includeSecrets) preferences.telegramApiId else null,
            telegramApiHash = if (includeSecrets) preferences.telegramApiHash else null,
            webDavPassword = if (includeSecrets) preferences.webDavPassword else null
        )
    }

    fun serializeBackup(includeSecrets: Boolean, passphrase: String = ""): String {
        val rawJson = json.encodeToString(buildPayload(includeSecrets))
        return if (passphrase.isNotBlank()) {
            SettingsBackupCrypto.encrypt(rawJson, passphrase)
        } else {
            rawJson
        }
    }

    fun deserializeAndApply(
        rawContent: String,
        passphrase: String = "",
        preserveScreenLayout: Boolean = false
    ): Result<String> = runCatching {
        val decodedJson = if (SettingsBackupCrypto.isEncryptedPayload(rawContent)) {
            SettingsBackupCrypto.decrypt(rawContent, passphrase)
        } else {
            rawContent.trim()
        }
        val payload = json.decodeFromString<SettingsBackupPayload>(decodedJson)
        applyPayload(payload, preserveScreenLayout = preserveScreenLayout)
        val fromDevice = payload.sourceDeviceName.takeIf { it.isNotBlank() }?.let { " from $it" }.orEmpty()
        val layoutNote = if (preserveScreenLayout) "; kept this device's pill/bubble layout" else ""
        val secretNote = if (payload.includesSecrets) {
            "including Telegram credentials, OsmAnd settings, API keys & all app configs$layoutNote"
        } else {
            "including Telegram mode, OsmAnd settings & all app configs; existing API keys/credentials preserved$layoutNote"
        }
        "Restored backup$fromDevice (${payload.createdAtIso} — $secretNote)."
    }

    private fun applyPayload(p: SettingsBackupPayload, preserveScreenLayout: Boolean = false) {
        // 1. Apply complete raw preferences catch-all first (if present in formatVersion >= 2)
        //    so any dynamic or future keys are restored automatically, while protecting
        //    device-local keys (SAF grants, deviceSyncName, driveMemorySubfolder) and optional screen layout.
        p.rawPreferences?.let { snapshot ->
            preferences.importRawPreferences(
                snapshot = snapshot,
                includeSecrets = p.includesSecrets,
                preserveScreenLayout = preserveScreenLayout
            )
        }

        // 2. Apply all explicit typed fields (guarantees v1 compatibility and clean normalization)
        if (p.formatVersion >= 2) {
            preferences.onboardingCompleted = p.onboardingCompleted
            preferences.settingsBackupIncludeSecrets = p.settingsBackupIncludeSecrets
        }
        runCatching { AiProvider.valueOf(p.aiProvider) }.getOrNull()?.let { preferences.aiProvider = it }
        preferences.geminiModel = p.geminiModel
        preferences.openRouterModel = p.openRouterModel
        preferences.openAiModel = p.openAiModel
        preferences.xaiModel = p.xaiModel
        preferences.anthropicModel = p.anthropicModel
        preferences.deepSeekModel = p.deepSeekModel
        preferences.perplexityModel = p.perplexityModel
        preferences.mistralModel = p.mistralModel
        preferences.customOpenAiBaseUrl = p.customOpenAiBaseUrl
        preferences.customOpenAiModel = p.customOpenAiModel
        preferences.offlineSelectedModelId = p.offlineSelectedModelId
        preferences.offlineBackendPreference = p.offlineBackendPreference
        runCatching { TelegramDeliveryMode.valueOf(p.telegramMode) }.getOrNull()?.let { preferences.telegramMode = it }
        preferences.osmandDefaultProfile = p.osmandDefaultProfile
        preferences.autoListenForConfirmation = p.autoListenForConfirmation
        preferences.speakResponses = p.speakResponses
        preferences.ttsSpeechRate = p.ttsSpeechRate
        preferences.ttsPitch = p.ttsPitch
        preferences.ttsVoiceName = p.ttsVoiceName
        preferences.conversationModeEnabled = p.conversationModeEnabled
        preferences.conversationFollowUpTimeoutSec = p.conversationFollowUpTimeoutSec
        val themeMode = runCatching { AppThemeMode.valueOf(p.themeMode) }.getOrDefault(AppThemeMode.DARK)
        preferences.themeMode = themeMode
        preferences.oledBlackEnabled = p.oledBlackEnabled
        preferences.accentColorArgb = p.accentColorArgb
        preferences.githubRepo = p.githubRepo
        runCatching { ButtonTriggerType.valueOf(p.buttonTriggerType) }.getOrNull()?.let { preferences.buttonTriggerType = it }
        preferences.wakeWordEnabled = p.wakeWordEnabled
        preferences.autoWakeOnAppLaunch = p.autoWakeOnAppLaunch
        preferences.wakePhrasesRaw = p.wakePhrasesRaw
        preferences.triggerHapticFeedback = p.triggerHapticFeedback
        preferences.handGestureEnabled = p.handGestureEnabled
        preferences.headGestureSensitivity = p.headGestureSensitivity
        preferences.handGestureSensitivity = p.handGestureSensitivity
        if (p.formatVersion >= 2 || p.customGesturesJson.isNotBlank()) {
            preferences.customGesturesJson = p.customGesturesJson
        }
        p.fingerGestureActions.forEach { (fingerCount, actionName) ->
            runCatching { com.assistant.gemini.gesture.CameraGestureAction.valueOf(actionName) }
                .getOrNull()
                ?.let { preferences.setFingerGestureAction(fingerCount, it) }
        }
        preferences.knowledgePromptInjectionEnabled = p.knowledgePromptInjectionEnabled
        preferences.disabledKnowledgeDocs = p.disabledKnowledgeDocs
        runCatching { com.assistant.gemini.gesture.GesturePowerMode.valueOf(p.gesturePowerMode) }.getOrNull()?.let {
            preferences.gesturePowerMode = it
        }
        runCatching { com.assistant.gemini.gesture.CameraGestureAction.valueOf(p.noseTouchAction) }.getOrNull()?.let {
            preferences.noseTouchAction = it
        }
        preferences.fingersAnswerMultipleChoice = p.fingersAnswerMultipleChoice
        if (p.formatVersion >= 2 || p.osmandFavoritesJson.isNotBlank()) {
            preferences.osmandFavoritesJson = p.osmandFavoritesJson
        }
        if (p.formatVersion >= 2 || p.osmandQuickFavoritesJson.isNotBlank()) {
            preferences.osmandQuickFavoritesJson = p.osmandQuickFavoritesJson
        }
        preferences.askDisambiguationEnabled = p.askDisambiguationEnabled
        preferences.backgroundVoiceNoFocusSteal = p.backgroundVoiceNoFocusSteal
        preferences.cutoutPillEnabled = p.cutoutPillEnabled
        preferences.cutoutAssistantColor = p.cutoutAssistantColor
        if (!preserveScreenLayout) {
            preferences.cutoutPillWidthDp = p.cutoutPillWidthDp
            preferences.cutoutPillHeightDp = p.cutoutPillHeightDp
            preferences.cutoutPillTopOffsetDp = p.cutoutPillTopOffsetDp
            preferences.cutoutPillCenterGapDp = p.cutoutPillCenterGapDp
        }
        preferences.wearCompanionEnabled = p.wearCompanionEnabled
        preferences.wearSpeakRepliesOnPhone = p.wearSpeakRepliesOnPhone
        preferences.floatingBubblesEnabled = p.floatingBubblesEnabled
        preferences.enabledFloatingBubbles = p.enabledFloatingBubbles
        p.bubbleColorsArgb.forEach { (id, argb) -> preferences.saveBubbleColorArgb(id, argb) }
        p.bubbleAlphasPct.forEach { (id, pct) -> preferences.saveBubbleAlphaPercent(id, pct) }
        if (!preserveScreenLayout) {
            p.bubbleSizesDp.forEach { (id, sizeDp) -> preferences.saveBubbleSizeDp(id, sizeDp) }
            p.bubblePositions.forEach { (id, coords) ->
                if (coords.size >= 2) preferences.saveBubblePosition(id, coords[0], coords[1])
            }
        }
        preferences.taskerEnabled = p.taskerEnabled
        preferences.porterEnabled = p.porterEnabled
        preferences.porterAutoRunWithoutConfirmation = p.porterAutoRunWithoutConfirmation
        preferences.taskerAutoRunWithoutConfirmation = p.taskerAutoRunWithoutConfirmation
        preferences.telegramAutoRunWithoutConfirmation = p.telegramAutoRunWithoutConfirmation
        preferences.osmandAutoRunWithoutConfirmation = p.osmandAutoRunWithoutConfirmation
        preferences.memoryAutoLearnEnabled = p.memoryAutoLearnEnabled
        preferences.memoryPromptInjectionEnabled = p.memoryPromptInjectionEnabled
        if (p.formatVersion >= 2 || p.driveAccountEmail.isNotBlank()) {
            preferences.driveAccountEmail = p.driveAccountEmail
        }
        // Note: driveMemorySubfolder & deviceSyncName are intentionally kept device-local so
        // restoring Device A's backup onto Device B never hijacks Device B's own sync subfolder.
        preferences.driveAutoBackupMemory = p.driveAutoBackupMemory
        if (p.formatVersion >= 2 || p.webDavUrl.isNotBlank()) {
            preferences.webDavUrl = p.webDavUrl
        }
        if (p.formatVersion >= 2 || p.webDavUsername.isNotBlank()) {
            preferences.webDavUsername = p.webDavUsername
        }
        if (p.formatVersion >= 2 || p.webDavFolderPath.isNotBlank()) {
            preferences.webDavFolderPath = p.webDavFolderPath
        }
        preferences.replaceAllAppConfigs(p.appConfigs)

        if (p.includesSecrets) {
            p.geminiApiKey?.let { preferences.geminiApiKey = it }
            p.openRouterApiKey?.let { preferences.openRouterApiKey = it }
            p.openAiApiKey?.let { preferences.openAiApiKey = it }
            p.xaiApiKey?.let { preferences.xaiApiKey = it }
            p.anthropicApiKey?.let { preferences.anthropicApiKey = it }
            p.deepSeekApiKey?.let { preferences.deepSeekApiKey = it }
            p.perplexityApiKey?.let { preferences.perplexityApiKey = it }
            p.mistralApiKey?.let { preferences.mistralApiKey = it }
            p.customOpenAiApiKey?.let { preferences.customOpenAiApiKey = it }
            p.huggingFaceToken?.let { preferences.huggingFaceToken = it }
            p.telegramApiId?.let { preferences.telegramApiId = it }
            p.telegramApiHash?.let { preferences.telegramApiHash = it }
            p.webDavPassword?.let { preferences.webDavPassword = it }
        }

        // 3. Notify live UI, repositories, theme, TTS, Telegram TDLib, and background services
        onThemeRestored(ThemeSettings(themeMode, p.oledBlackEnabled, p.accentColorArgb))
        onSettingsRestored()
    }

    suspend fun exportToUri(
        uri: Uri,
        includeSecrets: Boolean,
        passphrase: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = requireNotNull(context) { "Android Context required for export." }
            val content = serializeBackup(includeSecrets, passphrase)
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IllegalStateException("Could not open selected destination for writing.")

            val encryptedLabel = if (passphrase.isNotBlank()) "AES-256 encrypted" else "plain JSON"
            val summary = "Saved $encryptedLabel settings backup (${content.length} bytes)."
            preferences.lastSettingsBackupSummary = summary
            AppLogger.info("SettingsBackup", summary)
            summary
        }.onFailure { err ->
            AppLogger.error("SettingsBackup", "Export failed: ${err.message}", err)
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        passphrase: String = "",
        preserveScreenLayout: Boolean = preferences.keepDeviceLayoutOnRestore
    ): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ctx = requireNotNull(context) { "Android Context required for import." }
                val raw = ctx.contentResolver.openInputStream(uri)?.use { input ->
                    input.readBytes().toString(Charsets.UTF_8)
                } ?: throw IllegalStateException("Could not read selected backup file.")
                val res = deserializeAndApply(
                    rawContent = raw,
                    passphrase = passphrase,
                    preserveScreenLayout = preserveScreenLayout
                ).getOrThrow()
                AppLogger.info("SettingsBackup", res)
                res
            }.onFailure { err ->
                AppLogger.error("SettingsBackup", "Import failed: ${err.message}", err)
            }
        }

    suspend fun quickBackupToSavedFolder(
        includeSecrets: Boolean,
        passphrase: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = requireNotNull(context) { "Android Context required for folder backup." }
            val treeStr = preferences.settingsBackupSafTreeUri
            require(treeStr.isNotBlank()) { "Choose a backup folder first." }
            val treeUri = Uri.parse(treeStr)
            val folder = DocumentFile.fromTreeUri(ctx, treeUri)
                ?: throw IllegalStateException("Saved backup folder is no longer accessible. Pick it again.")
            val fileName = defaultBackupFileName(
                encrypted = passphrase.isNotBlank(),
                deviceName = preferences.effectiveDeviceSyncName()
            )
            val mime = if (passphrase.isNotBlank()) "application/octet-stream" else "application/json"
            val created = folder.createFile(mime, fileName)
                ?: throw IllegalStateException("Could not create $fileName in selected folder.")
            exportToUri(created.uri, includeSecrets, passphrase).getOrThrow()
            val summary = "Saved $fileName to ${folder.name ?: "selected folder"}."
            preferences.lastSettingsBackupSummary = summary
            summary
        }
    }

    suspend fun uploadToNextcloudWebDav(
        includeSecrets: Boolean,
        passphrase: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = preferences.webDavUrl.trim().trimEnd('/')
            require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
                "Enter a valid Nextcloud / WebDAV URL (e.g. https://cloud.example.com/remote.php/dav/files/user)."
            }
            val user = preferences.webDavUsername.trim()
            val pass = preferences.webDavPassword
            require(user.isNotBlank() && pass.isNotBlank()) {
                "Enter your Nextcloud / WebDAV username and app password."
            }

            val authHeader = Credentials.basic(user, pass)
            val folderPath = preferences.webDavFolderPath.trim('/')
            // Ensure nested folder path exists via MKCOL (ignore 405 Method Not Allowed if already exists)
            if (folderPath.isNotEmpty()) {
                var running = baseUrl
                for (segment in folderPath.split('/').filter { it.isNotBlank() }) {
                    running = "$running/$segment"
                    val mkcol = Request.Builder()
                        .url(running)
                        .method("MKCOL", ByteArray(0).toRequestBody(null))
                        .header("Authorization", authHeader)
                        .build()
                    runCatching { httpClient.newCall(mkcol).execute().close() }
                }
            }

            val payloadBytes = serializeBackup(includeSecrets, passphrase).toByteArray(Charsets.UTF_8)
            val targetBase = if (folderPath.isNotEmpty()) "$baseUrl/$folderPath" else baseUrl
            val deviceTag = preferences.effectiveDeviceSyncName()
            val deviceFileName = "assistants_assistant_settings_${deviceTag}_latest.aabackup"

            // 1. Upload device-specific latest file so multiple devices never clobber each other
            val deviceReq = Request.Builder()
                .url("$targetBase/$deviceFileName")
                .put(payloadBytes.toRequestBody("application/octet-stream".toMediaType()))
                .header("Authorization", authHeader)
                .build()
            httpClient.newCall(deviceReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("WebDAV upload failed with HTTP ${resp.code}: ${resp.message}")
                }
            }

            // 2. Also update shared rolling latest for one-tap cross-device restore
            val latestReq = Request.Builder()
                .url("$targetBase/$WEBDAV_LATEST_NAME")
                .put(payloadBytes.toRequestBody("application/octet-stream".toMediaType()))
                .header("Authorization", authHeader)
                .build()
            runCatching { httpClient.newCall(latestReq).execute().close() }

            val summary = "Uploaded settings backup to Nextcloud/WebDAV ($folderPath/$deviceFileName + $WEBDAV_LATEST_NAME)."
            preferences.lastSettingsBackupSummary = summary
            AppLogger.info("SettingsBackup", summary)
            summary
        }.onFailure { err ->
            AppLogger.error("SettingsBackup", "WebDAV upload failed: ${err.message}", err)
        }
    }

    suspend fun downloadFromNextcloudWebDav(
        passphrase: String = "",
        preserveScreenLayout: Boolean = preferences.keepDeviceLayoutOnRestore
    ): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = preferences.webDavUrl.trim().trimEnd('/')
                require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
                    "Enter a valid Nextcloud / WebDAV URL first."
                }
                val user = preferences.webDavUsername.trim()
                val pass = preferences.webDavPassword
                require(user.isNotBlank() && pass.isNotBlank()) {
                    "Enter your Nextcloud / WebDAV username and password."
                }

                val folderPath = preferences.webDavFolderPath.trim('/')
                val targetUrl = if (folderPath.isNotEmpty()) {
                    "$baseUrl/$folderPath/$WEBDAV_LATEST_NAME"
                } else {
                    "$baseUrl/$WEBDAV_LATEST_NAME"
                }
                val req = Request.Builder()
                    .url(targetUrl)
                    .get()
                    .header("Authorization", Credentials.basic(user, pass))
                    .build()

                val raw = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("WebDAV download failed with HTTP ${resp.code}: ${resp.message}")
                    }
                    resp.body?.string().orEmpty()
                }
                val res = deserializeAndApply(
                    rawContent = raw,
                    passphrase = passphrase,
                    preserveScreenLayout = preserveScreenLayout
                ).getOrThrow()
                AppLogger.info("SettingsBackup", "WebDAV restore: $res")
                res
            }.onFailure { err ->
                AppLogger.error("SettingsBackup", "WebDAV restore failed: ${err.message}", err)
            }
        }

    suspend fun uploadToGoogleDrive(
        accountEmail: String,
        includeSecrets: Boolean,
        passphrase: String = ""
    ): Result<String> {
        val ctx = requireNotNull(context) { "Android Context required for Google Drive upload." }
        val fileName = defaultBackupFileName(
            encrypted = passphrase.isNotBlank(),
            deviceName = preferences.effectiveDeviceSyncName()
        )
        val bytes = serializeBackup(includeSecrets, passphrase).toByteArray(Charsets.UTF_8)
        val drive = DriveMemorySyncManager(ctx, accountEmail, preferences)
        return drive.uploadSettingsBackupFile(fileName, bytes).onSuccess { msg ->
            preferences.lastSettingsBackupSummary = msg
        }
    }

    companion object {
        const val WEBDAV_LATEST_NAME = "assistants_assistant_settings_latest.aabackup"

        fun defaultBackupFileName(encrypted: Boolean, deviceName: String = ""): String {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val ext = if (encrypted) "aabackup.enc" else "aabackup.json"
            val cleanDevice = AppPreferences.sanitizeDeviceName(deviceName)
            val prefix = if (cleanDevice.isNotEmpty()) {
                "assistants_assistant_settings_${cleanDevice}_"
            } else {
                "assistants_assistant_settings_"
            }
            return "$prefix$stamp.$ext"
        }
    }
}

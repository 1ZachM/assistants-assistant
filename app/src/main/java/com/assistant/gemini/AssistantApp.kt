package com.assistant.gemini

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.assistant.gemini.accessibility.TelegramAccessibilityAutomator
import com.assistant.gemini.ai.AssistantActionTools
import com.assistant.gemini.ai.AiRouterClient
import com.assistant.gemini.ai.GeminiNanoClient
import com.assistant.gemini.ai.LocalLiteRtClient
import com.assistant.gemini.ai.OfflineModelManager
import com.assistant.gemini.ai.OpenRouterClient
import com.assistant.gemini.apps.InstalledAppsRepository
import com.assistant.gemini.assistant.AssistantOrchestrator
import com.assistant.gemini.assistant.ToolExecutor
import com.assistant.gemini.backup.SettingsBackupManager
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.GeminiClient
import com.assistant.gemini.memory.MemoryRepository
import com.assistant.gemini.navigation.OsmAndController
import com.assistant.gemini.porter.PorterController
import com.assistant.gemini.tasker.TaskerController
import com.assistant.gemini.telegram.TdLibTelegramManager
import com.assistant.gemini.telegram.TelegramRouter
import com.assistant.gemini.trigger.WakeWordForegroundService
import com.assistant.gemini.update.UpdateChecker
import com.assistant.gemini.voice.SpeechRecognizerManager
import com.assistant.gemini.voice.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AssistantApp : Application() {
    lateinit var preferences: AppPreferences
        private set
    lateinit var ttsManager: TtsManager
        private set
    lateinit var speechManager: SpeechRecognizerManager
        private set
    lateinit var tdLibManager: TdLibTelegramManager
        private set
    lateinit var telegramAutomator: TelegramAccessibilityAutomator
        private set
    lateinit var telegramRouter: TelegramRouter
        private set
    lateinit var osmAndFavoritesRepository: com.assistant.gemini.navigation.OsmAndFavoritesRepository
        private set
    lateinit var osmAndController: OsmAndController
        private set
    lateinit var multiAppRouter: com.assistant.gemini.navigation.MultiAppRouter
        private set
    lateinit var taskerController: TaskerController
        private set
    lateinit var porterController: PorterController
        private set
    lateinit var installedAppsRepository: InstalledAppsRepository
        private set
    lateinit var memoryRepository: MemoryRepository
        private set
    lateinit var knowledgeBaseManager: com.assistant.gemini.memory.KnowledgeBaseManager
        private set
    lateinit var folderMemorySyncManager: com.assistant.gemini.sync.FolderMemorySyncManager
        private set
    lateinit var settingsBackupManager: SettingsBackupManager
        private set
    lateinit var fastChargerMonitor: com.assistant.gemini.gesture.FastChargerMonitor
        private set
    lateinit var batteryGuardManager: com.assistant.gemini.power.BatteryGuardManager
        private set
    lateinit var handLandmarkerModelManager: com.assistant.gemini.gesture.HandLandmarkerModelManager
        private set
    lateinit var geminiClient: GeminiClient
        private set
    lateinit var openRouterClient: OpenRouterClient
        private set
    lateinit var anthropicClient: com.assistant.gemini.ai.AnthropicClient
        private set
    lateinit var geminiNanoClient: GeminiNanoClient
        private set
    lateinit var offlineModelManager: OfflineModelManager
        private set
    lateinit var localLiteRtClient: LocalLiteRtClient
        private set
    lateinit var aiRouterClient: AiRouterClient
        private set
    lateinit var toolExecutor: ToolExecutor
        private set
    lateinit var orchestrator: AssistantOrchestrator
        private set
    lateinit var voiceController: com.assistant.gemini.voice.BackgroundVoiceController
        private set
    lateinit var wearCompanionManager: com.assistant.gemini.wear.WearCompanionManager
        private set
    lateinit var updateChecker: UpdateChecker
        private set
    lateinit var apkUpdateInstaller: com.assistant.gemini.update.ApkUpdateInstaller
        private set

    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _themeSettings = kotlinx.coroutines.flow.MutableStateFlow(com.assistant.gemini.ui.ThemeSettings())
    val themeSettings: kotlinx.coroutines.flow.StateFlow<com.assistant.gemini.ui.ThemeSettings> = _themeSettings

    private val _settingsRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val settingsRevision: kotlinx.coroutines.flow.StateFlow<Long> = _settingsRevision

    override fun onCreate() {
        super.onCreate()
        com.assistant.gemini.diagnostics.AppLogger.init(this)
        preferences = AppPreferences(this)
        _themeSettings.value = preferences.currentThemeSettings()
        ttsManager = TtsManager(this, preferences)
        speechManager = SpeechRecognizerManager(this)
        tdLibManager = TdLibTelegramManager(this)
        telegramAutomator = TelegramAccessibilityAutomator(this)
        telegramRouter = TelegramRouter(preferences, tdLibManager, telegramAutomator)
        osmAndFavoritesRepository = com.assistant.gemini.navigation.OsmAndFavoritesRepository(this, preferences)
        osmAndController = OsmAndController(this, osmAndFavoritesRepository)
        taskerController = TaskerController(this)
        porterController = PorterController(this)
        installedAppsRepository = InstalledAppsRepository(this, preferences)
        multiAppRouter = com.assistant.gemini.navigation.MultiAppRouter(
            context = this,
            osmAndController = osmAndController,
            osmAndFavoritesRepository = osmAndFavoritesRepository,
            telegramRouter = telegramRouter,
            installedAppsRepository = installedAppsRepository
        )
        memoryRepository = MemoryRepository(this, preferences)
        knowledgeBaseManager = com.assistant.gemini.memory.KnowledgeBaseManager(this, preferences)
        folderMemorySyncManager = com.assistant.gemini.sync.FolderMemorySyncManager(this, preferences, memoryRepository)
        fastChargerMonitor = com.assistant.gemini.gesture.FastChargerMonitor(this).also { it.start() }
        handLandmarkerModelManager = com.assistant.gemini.gesture.HandLandmarkerModelManager(this)
        settingsBackupManager = SettingsBackupManager(
            context = this,
            preferences = preferences,
            onThemeRestored = { restored -> _themeSettings.value = restored },
            onSettingsRestored = { onSettingsRestoredFromBackup() }
        )
        geminiClient = GeminiClient()
        openRouterClient = OpenRouterClient()
        anthropicClient = com.assistant.gemini.ai.AnthropicClient()
        geminiNanoClient = GeminiNanoClient(this)
        offlineModelManager = OfflineModelManager(this, preferences)
        val actionTools = AssistantActionTools(
            telegramRouter = telegramRouter,
            osmAndController = osmAndController,
            taskerController = taskerController,
            memoryRepository = memoryRepository,
            defaultOsmAndProfile = { preferences.osmandDefaultProfile }
        )
        localLiteRtClient = LocalLiteRtClient(preferences, offlineModelManager, actionTools)
        aiRouterClient = AiRouterClient(
            preferences = preferences,
            geminiClient = geminiClient,
            openRouterClient = openRouterClient,
            anthropicClient = anthropicClient,
            geminiNanoClient = geminiNanoClient,
            localLiteRtClient = localLiteRtClient
        )
        toolExecutor = ToolExecutor(
            context = this,
            preferences = preferences,
            telegramRouter = telegramRouter,
            osmAndController = osmAndController,
            taskerController = taskerController,
            porterController = porterController,
            installedAppsRepository = installedAppsRepository,
            memoryRepository = memoryRepository,
            osmAndFavoritesRepository = osmAndFavoritesRepository,
            knowledgeBaseManager = knowledgeBaseManager,
            multiAppRouter = multiAppRouter
        )
        orchestrator = AssistantOrchestrator(
            preferences = preferences,
            aiClient = aiRouterClient,
            toolExecutor = toolExecutor,
            ttsManager = ttsManager,
            taskerController = taskerController,
            porterController = porterController,
            installedAppsRepository = installedAppsRepository,
            memoryRepository = memoryRepository,
            osmAndFavoritesRepository = osmAndFavoritesRepository,
            knowledgeBaseManager = knowledgeBaseManager,
            multiAppRouter = multiAppRouter,
            isOsmAndInstalled = { osmAndController.isInstalled() },
            isTdLibReady = { tdLibManager.authState.value is com.assistant.gemini.telegram.TdAuthUiState.Ready }
        )
        voiceController = com.assistant.gemini.voice.BackgroundVoiceController(
            context = this,
            preferences = preferences,
            speechManager = speechManager,
            ttsManager = ttsManager,
            orchestrator = orchestrator
        )
        wearCompanionManager = com.assistant.gemini.wear.WearCompanionManager(this, preferences)
        batteryGuardManager = com.assistant.gemini.power.BatteryGuardManager(this).also { it.start() }
        updateChecker = UpdateChecker()
        apkUpdateInstaller = com.assistant.gemini.update.ApkUpdateInstaller(this)

        // Pre-warm Room memory list & seed editable AI Capability Knowledge guides in background
        appInitScope.launch {
            memoryRepository.refreshFacts()
            knowledgeBaseManager.ensureDefaultGuidesSeeded()
        }

        // Sync Pixel Watch / Wear OS companion notification if enabled
        if (preferences.wearCompanionEnabled &&
            !batteryGuardManager.isFeaturePaused(com.assistant.gemini.power.BatteryDrainFeature.WEAR_COMPANION)
        ) {
            wearCompanionManager.syncCompanionNotification()
        }

        // Auto-start TDLib if user already saved Telegram API credentials
        if (preferences.telegramApiId > 0 && preferences.telegramApiHash.isNotBlank()) {
            tdLibManager.start(preferences.telegramApiId, preferences.telegramApiHash)
        }
        // Note: WakeWordForegroundService and HandGestureCameraService are started from
        // MainActivity (foreground eligible state) so Android 14-17 never throws SecurityException.
    }

    fun updateThemeSettings(settings: com.assistant.gemini.ui.ThemeSettings) {
        preferences.themeMode = settings.themeMode
        preferences.oledBlackEnabled = settings.oledBlackEnabled
        preferences.accentColorArgb = settings.accentArgb
        _themeSettings.value = settings
    }

    fun syncWakeWordService() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val pausedByBattery = ::batteryGuardManager.isInitialized &&
            batteryGuardManager.isFeaturePaused(com.assistant.gemini.power.BatteryDrainFeature.WAKE_WORD)
        if (preferences.wakeWordEnabled && hasMic && !pausedByBattery) {
            runCatching { WakeWordForegroundService.start(this) }
        } else {
            runCatching { WakeWordForegroundService.stop(this) }
        }
    }

    fun syncHandGestureService() {
        com.assistant.gemini.gesture.HandGestureCameraService.updatePowerMode(preferences.gesturePowerMode)
        com.assistant.gemini.gesture.HandGestureCameraService.updateSensitivity(
            headSensitivity = preferences.headGestureSensitivity,
            handSensitivity = preferences.handGestureSensitivity
        )
        com.assistant.gemini.gesture.HandGestureCameraService.updateRidingProfile(
            preferences.currentRidingGestureProfile()
        )
        val hasCamera = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val pausedByBattery = ::batteryGuardManager.isInitialized &&
            batteryGuardManager.isFeaturePaused(com.assistant.gemini.power.BatteryDrainFeature.CAMERA_GESTURES)
        if (preferences.handGestureEnabled && hasCamera && !pausedByBattery) {
            runCatching { com.assistant.gemini.gesture.HandGestureCameraService.start(this) }
        } else {
            runCatching { com.assistant.gemini.gesture.HandGestureCameraService.stop(this) }
        }
    }

    fun syncFloatingBubbles() {
        val pausedByBattery = ::batteryGuardManager.isInitialized &&
            batteryGuardManager.isFeaturePaused(com.assistant.gemini.power.BatteryDrainFeature.FLOATING_BUBBLES)
        com.assistant.gemini.overlay.FloatingBubbleOverlayService.sync(
            context = this,
            enabled = preferences.floatingBubblesEnabled && !pausedByBattery,
            selectedBubbles = preferences.enabledFloatingBubbles
        )
    }

    /**
     * Immediately refreshes all in-memory repositories, services, overlays, TTS, Telegram TDLib,
     * and Compose UI screens after a Settings Backup is restored.
     */
    fun onSettingsRestoredFromBackup() {
        _themeSettings.value = preferences.currentThemeSettings()
        osmAndFavoritesRepository.reloadFromPreferences()
        _settingsRevision.value = _settingsRevision.value + 1L

        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                ttsManager.applySettings(
                    speechRate = preferences.ttsSpeechRate,
                    pitch = preferences.ttsPitch,
                    voiceName = preferences.ttsVoiceName
                )
            }
            runCatching { syncWakeWordService() }
            runCatching { syncHandGestureService() }
            runCatching { syncFloatingBubbles() }
            runCatching { batteryGuardManager.evaluateNow() }
            runCatching {
                com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(this)
            }
            runCatching {
                if (preferences.wearCompanionEnabled) {
                    wearCompanionManager.syncCompanionNotification()
                } else {
                    wearCompanionManager.dismissCompanionNotification()
                }
            }
            runCatching {
                if (preferences.telegramApiId > 0 && preferences.telegramApiHash.isNotBlank()) {
                    tdLibManager.start(preferences.telegramApiId, preferences.telegramApiHash)
                }
            }
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        fastChargerMonitor.stop()
        speechManager.destroy()
        ttsManager.shutdown()
        tdLibManager.stop()
        geminiNanoClient.close()
        localLiteRtClient.shutdown()
    }
}

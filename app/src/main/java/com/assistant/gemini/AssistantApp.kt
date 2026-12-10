package com.assistant.gemini

import android.app.Application
import com.assistant.gemini.accessibility.TelegramAccessibilityAutomator
import com.assistant.gemini.ai.AiRouterClient
import com.assistant.gemini.ai.OpenRouterClient
import com.assistant.gemini.assistant.AssistantOrchestrator
import com.assistant.gemini.assistant.ToolExecutor
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gemini.GeminiClient
import com.assistant.gemini.navigation.OsmAndController
import com.assistant.gemini.telegram.TdLibTelegramManager
import com.assistant.gemini.telegram.TelegramRouter
import com.assistant.gemini.update.UpdateChecker
import com.assistant.gemini.voice.SpeechRecognizerManager
import com.assistant.gemini.voice.TtsManager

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
    lateinit var osmAndController: OsmAndController
        private set
    lateinit var geminiClient: GeminiClient
        private set
    lateinit var openRouterClient: OpenRouterClient
        private set
    lateinit var aiRouterClient: AiRouterClient
        private set
    lateinit var toolExecutor: ToolExecutor
        private set
    lateinit var orchestrator: AssistantOrchestrator
        private set
    lateinit var updateChecker: UpdateChecker
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        ttsManager = TtsManager(this)
        speechManager = SpeechRecognizerManager(this)
        tdLibManager = TdLibTelegramManager(this)
        telegramAutomator = TelegramAccessibilityAutomator(this)
        telegramRouter = TelegramRouter(preferences, tdLibManager, telegramAutomator)
        osmAndController = OsmAndController(this)
        geminiClient = GeminiClient()
        openRouterClient = OpenRouterClient()
        aiRouterClient = AiRouterClient(preferences, geminiClient, openRouterClient)
        toolExecutor = ToolExecutor(this, preferences, telegramRouter, osmAndController)
        orchestrator = AssistantOrchestrator(preferences, aiRouterClient, toolExecutor, ttsManager)
        updateChecker = UpdateChecker()

        // Auto-start TDLib if user already saved Telegram API credentials
        if (preferences.telegramApiId > 0 && preferences.telegramApiHash.isNotBlank()) {
            tdLibManager.start(preferences.telegramApiId, preferences.telegramApiHash)
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        speechManager.destroy()
        ttsManager.shutdown()
        tdLibManager.stop()
    }
}

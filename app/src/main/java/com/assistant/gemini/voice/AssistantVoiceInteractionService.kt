package com.assistant.gemini.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.assistant.gemini.MainActivity
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.trigger.TriggerCoordinator

/**
 * Registers Assistant's Assistant as a full Android Default Digital Assistant app
 * (selectable in Settings -> Apps -> Default apps -> Digital assistant app).
 *
 * Note on Google Hardware DSP ("Hey Google"):
 * Android restricts low-power hardware DSP hotword detection (`AlwaysOnHotwordDetector` /
 * `CAPTURE_AUDIO_HOTWORD`) strictly to OEM system-signed apps. When Assistant's Assistant is
 * set as Default Digital Assistant, power-button long-press, corner swipe, and Bluetooth assist
 * triggers summon this app directly (with Volume triggers and software wake-word as secondary).
 * If the user prefers Google's hardware DSP "Hey Google" to remain active, keep Google/Gemini as
 * Default Assistant and invoke Assistant's Assistant via Google Routine / voice open + Volume trigger.
 */
class AssistantVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        AppLogger.info("DefaultAssist", "AssistantVoiceInteractionService ready as system Digital Assistant.")
    }
}

class AssistantVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        AssistantVoiceInteractionSession(this)
}

class AssistantVoiceInteractionSession(private val serviceContext: Context) :
    VoiceInteractionSession(serviceContext) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        AppLogger.info("DefaultAssist", "System Digital Assistant gesture triggered (flags=$showFlags).")
        val app = serviceContext.applicationContext as? com.assistant.gemini.AssistantApp
        if (app != null) {
            TriggerCoordinator.fireVoiceTrigger(
                context = serviceContext,
                preferences = app.preferences,
                source = "default_assist_gesture"
            )
        } else {
            val launchIntent = Intent(serviceContext, MainActivity::class.java).apply {
                action = TriggerCoordinator.ACTION_TRIGGER_VOICE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            runCatching { serviceContext.startActivity(launchIntent) }
        }
        // Close the transparent VoiceInteractionSession overlay immediately so underlying app keeps focus
        finish()
    }
}

object DefaultAssistantHelper {

    fun isDefaultAssistant(context: Context): Boolean {
        val pkg = context.packageName
        val assistant = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant")
        }.getOrNull().orEmpty()
        val voiceInteraction = runCatching {
            Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
        }.getOrNull().orEmpty()
        return assistant.contains(pkg, ignoreCase = true) ||
            voiceInteraction.contains(pkg, ignoreCase = true)
    }

    fun currentDefaultAssistantLabel(context: Context): String {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant")
                ?.takeIf { it.isNotBlank() }
                ?: Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
        }.getOrNull().orEmpty()
        if (raw.isBlank()) return "None"
        if (raw.contains(context.packageName, ignoreCase = true)) return "Assistant's Assistant"
        if (raw.contains("googlequicksearchbox", ignoreCase = true)) return "Google / Gemini"
        return raw.substringBefore('/').substringAfterLast('.')
    }

    fun openDefaultAssistantSettings(context: Context): Boolean {
        val intents = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }
}

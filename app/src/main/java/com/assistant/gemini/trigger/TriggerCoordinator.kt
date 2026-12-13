package com.assistant.gemini.trigger

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.assistant.gemini.MainActivity
import com.assistant.gemini.data.AppPreferences

object TriggerCoordinator {
    const val ACTION_TRIGGER_VOICE = "com.assistant.gemini.ACTION_TRIGGER_VOICE"
    const val ACTION_RUN_COMMAND = "com.assistant.gemini.ACTION_RUN_COMMAND"
    const val EXTRA_COMMAND = "command"
    const val EXTRA_TRIGGER_SOURCE = "trigger_source"

    fun fireVoiceTrigger(context: Context, preferences: AppPreferences, source: String) {
        if (preferences.triggerHapticFeedback) {
            vibrateBrief(context)
        }
        val app = context.applicationContext as? com.assistant.gemini.AssistantApp
        if (preferences.backgroundVoiceNoFocusSteal && app != null) {
            app.ttsManager.stop()
            app.voiceController.startVoiceCapture(
                isFollowUp = false,
                followUpTimeoutSec = 0,
                source = source
            )
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_TRIGGER_VOICE
            putExtra(EXTRA_TRIGGER_SOURCE, source)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching { context.startActivity(intent) }
    }

    fun fireDirectCommand(
        context: Context,
        preferences: AppPreferences,
        command: String,
        source: String
    ) {
        val cleaned = command.trim()
        if (cleaned.isEmpty()) {
            fireVoiceTrigger(context, preferences, source)
            return
        }
        if (preferences.triggerHapticFeedback) {
            vibrateBrief(context)
        }
        val app = context.applicationContext as? com.assistant.gemini.AssistantApp
        if (preferences.backgroundVoiceNoFocusSteal && app != null) {
            app.voiceController.runCommandInBackground(command = cleaned, source = source)
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_RUN_COMMAND
            putExtra(EXTRA_COMMAND, cleaned)
            putExtra(EXTRA_TRIGGER_SOURCE, source)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching { context.startActivity(intent) }
    }

    private fun vibrateBrief(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}

package com.assistant.gemini.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.core.app.RemoteInput
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.assistant.ChatRole
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.trigger.TriggerCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives voice dictation replies and quick-action taps sent from a Pixel Watch 3 / Wear OS watch
 * without needing any sideloaded Wear OS app installed on the watch.
 */
class WearReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? AssistantApp ?: return

        when (action) {
            ACTION_VOICE_REPLY -> {
                val results = RemoteInput.getResultsFromIntent(intent)
                val transcript = results?.getCharSequence(WearCompanionManager.KEY_WEAR_VOICE_INPUT)
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (transcript.isEmpty()) return

                AppLogger.info("WearBridge", "Received voice command from Pixel Watch: $transcript")
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val beforeCount = app.orchestrator.entries.value.size
                        app.orchestrator.handleUserInput(
                            transcript = transcript,
                            speakOverride = app.preferences.wearSpeakRepliesOnPhone
                        )
                        val newEntries = app.orchestrator.entries.value.drop(beforeCount)
                        val replyText = newEntries
                            .lastOrNull { it.role == ChatRole.ASSISTANT || it.role == ChatRole.TOOL || it.role == ChatRole.ERROR }
                            ?.text
                            ?: "Done."
                        app.wearCompanionManager.pushExchangeToWatch(
                            userText = transcript,
                            assistantReply = replyText,
                            alertWatch = true
                        )
                    } catch (e: Exception) {
                        AppLogger.error("WearBridge", "Watch command failed: ${e.message}", e)
                        app.wearCompanionManager.pushExchangeToWatch(
                            userText = transcript,
                            assistantReply = "Error: ${e.message ?: "Request failed"}",
                            alertWatch = true
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_LISTEN_PHONE -> {
                AppLogger.info("WearBridge", "Pixel Watch triggered phone background voice listening.")
                TriggerCoordinator.fireVoiceTrigger(
                    context = context,
                    preferences = app.preferences,
                    source = "pixel_watch_listen"
                )
            }

            ACTION_TOGGLE_TORCH -> {
                val stateLabel = toggleFlashlight(context)
                app.wearCompanionManager.pushExchangeToWatch(
                    userText = "Flashlight",
                    assistantReply = stateLabel,
                    alertWatch = true
                )
            }

            ACTION_STOP_VOICE -> {
                AppLogger.info("WearBridge", "Pixel Watch stopped active voice session.")
                app.voiceController.killActiveSession()
            }
        }
    }

    private fun toggleFlashlight(context: Context): String {
        return runCatching {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cid ->
                val chars = cm.getCameraCharacteristics(cid)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: return "No camera flashlight found."
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
            if (torchOn) "Flashlight turned ON." else "Flashlight turned OFF."
        }.getOrElse { "Flashlight error: ${it.message}" }
    }

    companion object {
        const val ACTION_VOICE_REPLY = "com.assistant.gemini.wear.ACTION_VOICE_REPLY"
        const val ACTION_LISTEN_PHONE = "com.assistant.gemini.wear.ACTION_LISTEN_PHONE"
        const val ACTION_TOGGLE_TORCH = "com.assistant.gemini.wear.ACTION_TOGGLE_TORCH"
        const val ACTION_STOP_VOICE = "com.assistant.gemini.wear.ACTION_STOP_VOICE"

        @Volatile
        private var torchOn = false
    }
}

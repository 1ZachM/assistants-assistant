package com.assistant.gemini.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.assistant.gemini.MainActivity
import com.assistant.gemini.assistant.AssistantOrchestrator
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.overlay.CutoutVoiceOverlayService
import com.assistant.gemini.trigger.TriggerCoordinator
import com.assistant.gemini.trigger.WakeWordForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

enum class VoiceSessionPhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    FOLLOW_UP
}

data class VoiceOverlayState(
    val active: Boolean = false,
    val phase: VoiceSessionPhase = VoiceSessionPhase.IDLE,
    val rmsDb: Float = 0f,
    val followUpRemainingSec: Int = 0,
    val isContinuousFollowUp: Boolean = false,
    val isPreview: Boolean = false
)

/**
 * Application-scoped voice & conversation controller.
 *
 * Unlike MainActivity's lifecycleScope, this controller stays alive across app switches so:
 * - Moving to another app during a 1-minute (or continuous) conversation window NEVER kills the mic.
 * - Wake word, floating bubble, volume trigger, camera gestures, and Digital Assistant triggers
 *   process speech and follow-up turns seamlessly in the background without calling
 *   `startActivity(MainActivity)` or stealing focus from whatever app is on screen.
 * - Drives the Camera-Cutout Dynamic Pill (`CutoutVoiceOverlayService`) with live listening
 *   (green waveform) and assistant speaking (blue/red waveform) states + instant X kill switch.
 */
class BackgroundVoiceController(
    private val context: Context,
    private val preferences: AppPreferences,
    private val speechManager: SpeechRecognizerManager,
    private val ttsManager: TtsManager,
    private val orchestrator: AssistantOrchestrator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive.asStateFlow()

    private val _previewMode = MutableStateFlow(false)
    private val _killedByUser = MutableStateFlow(false)

    private val _overlayState = MutableStateFlow(VoiceOverlayState())
    val overlayState: StateFlow<VoiceOverlayState> = _overlayState.asStateFlow()

    private var activeTurnJob: Job? = null

    init {
        // Combine live speech, TTS, orchestrator busy, and session/preview flags into one smooth state flow
        scope.launch {
            val baseFlow = combine(
                _sessionActive,
                _previewMode,
                _killedByUser
            ) { active, preview, killed -> Triple(active, preview, killed) }

            combine(
                baseFlow,
                speechManager.state,
                ttsManager.isSpeaking,
                orchestrator.isBusy
            ) { (active, preview, killed), speech, speaking, busy ->
                if (killed) {
                    return@combine VoiceOverlayState(active = false, phase = VoiceSessionPhase.IDLE)
                }
                val phase = when {
                    preview -> VoiceSessionPhase.LISTENING
                    speaking -> VoiceSessionPhase.SPEAKING
                    speech.isListening && speech.isFollowUpListening -> VoiceSessionPhase.FOLLOW_UP
                    speech.isListening -> VoiceSessionPhase.LISTENING
                    busy -> VoiceSessionPhase.THINKING
                    active -> VoiceSessionPhase.THINKING
                    else -> VoiceSessionPhase.IDLE
                }
                val isVisible = active || preview || speech.isListening || speaking || busy
                VoiceOverlayState(
                    active = isVisible,
                    phase = phase,
                    rmsDb = speech.rmsDb,
                    followUpRemainingSec = speech.followUpRemainingSec,
                    isContinuousFollowUp = speech.isFollowUpContinuous,
                    isPreview = preview
                )
            }.collect { st ->
                _overlayState.value = st
                if (st.active && !_killedByUser.value && preferences.cutoutPillEnabled) {
                    CutoutVoiceOverlayService.ensureShown(context)
                } else if (!st.active && !_previewMode.value) {
                    CutoutVoiceOverlayService.hide(context)
                }
            }
        }
    }

    fun hasMicPermission(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    /**
     * Starts listening for a voice command (or follow-up turn) without bringing MainActivity
     * to the foreground. If RECORD_AUDIO has not been granted yet, opens MainActivity to prompt.
     */
    fun startVoiceCapture(
        isFollowUp: Boolean = false,
        followUpTimeoutSec: Int = 0,
        source: String = "voice"
    ) {
        if (!hasMicPermission()) {
            AppLogger.warn("VoiceController", "RECORD_AUDIO missing; opening MainActivity to request permission.")
            openMainActivityForVoice(source)
            return
        }

        _killedByUser.value = false
        _previewMode.value = false
        _sessionActive.value = true
        if (preferences.cutoutPillEnabled) {
            CutoutVoiceOverlayService.ensureShown(context)
        }
        AppLogger.info(
            "VoiceController",
            "Starting ${if (isFollowUp) "follow-up (${followUpTimeoutSec}s)" else "active"} voice capture (source=$source)."
        )

        speechManager.startListening(
            onResult = { transcript ->
                if (_killedByUser.value) return@startListening
                activeTurnJob?.cancel()
                activeTurnJob = scope.launch {
                    try {
                        val outcome = orchestrator.handleUserInput(transcript)
                        if (!_killedByUser.value) {
                            handleTurnOutcome(outcome)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLogger.error("VoiceController", "Voice turn failed: ${e.message}", e)
                        endActiveSession()
                    }
                }
            },
            onError = { err ->
                AppLogger.warn("VoiceController", "Voice capture ended with error: $err")
                endActiveSession()
            },
            onSilentTimeout = {
                AppLogger.info("VoiceController", "Conversation follow-up window ended silently.")
                endActiveSession()
            },
            isFollowUp = isFollowUp,
            followUpTimeoutSec = followUpTimeoutSec
        )
    }

    /**
     * Runs a direct command in the background (from wake word inline command, camera gesture,
     * Tasker broadcast, or custom trigger) without stealing focus from the current app.
     */
    fun runCommandInBackground(command: String, source: String = "command") {
        val cleaned = command.trim()
        if (cleaned.isEmpty()) {
            startVoiceCapture(isFollowUp = false, followUpTimeoutSec = 0, source = source)
            return
        }
        _killedByUser.value = false
        _previewMode.value = false
        _sessionActive.value = true
        ttsManager.stop()
        speechManager.cancel()
        if (preferences.cutoutPillEnabled) {
            CutoutVoiceOverlayService.ensureShown(context)
        }
        AppLogger.info("VoiceController", "Running background command (source=$source): $cleaned")
        activeTurnJob?.cancel()
        activeTurnJob = scope.launch {
            try {
                val outcome = orchestrator.handleUserInput(cleaned)
                if (!_killedByUser.value) {
                    handleTurnOutcome(outcome)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.error("VoiceController", "Background command failed: ${e.message}", e)
                endActiveSession()
            }
        }
    }

    /**
     * Handles the assistant's [TurnOutcome] regardless of whether MainActivity is foreground or
     * in the background — keeping conversation mode alive across app switches!
     */
    fun handleTurnOutcome(outcome: TurnOutcome) {
        if (_killedByUser.value) return
        when (outcome.followUpMode) {
            TurnFollowUpMode.AWAIT_CONFIRMATION -> {
                if (hasMicPermission()) {
                    startVoiceCapture(
                        isFollowUp = false,
                        followUpTimeoutSec = 0,
                        source = "confirm_follow_up"
                    )
                } else {
                    endActiveSession()
                }
            }

            TurnFollowUpMode.CONVERSATION_FOLLOW_UP -> {
                val app = context.applicationContext as? com.assistant.gemini.AssistantApp
                val pausedByBattery = app?.batteryGuardManager?.isFeaturePaused(
                    com.assistant.gemini.power.BatteryDrainFeature.CONTINUOUS_CONVERSATION
                ) == true
                if (hasMicPermission() && !pausedByBattery) {
                    startVoiceCapture(
                        isFollowUp = true,
                        followUpTimeoutSec = outcome.timeoutSec,
                        source = "conversation_follow_up"
                    )
                } else {
                    endActiveSession()
                }
            }

            TurnFollowUpMode.NONE -> {
                endActiveSession()
            }
        }
    }

    /**
     * Called when the user taps the body of the camera-cutout pill: interrupts any ongoing TTS
     * and starts listening immediately.
     */
    fun interruptAndListen() {
        _killedByUser.value = false
        _previewMode.value = false
        ttsManager.stop()
        speechManager.cancel()
        startVoiceCapture(isFollowUp = false, followUpTimeoutSec = 0, source = "cutout_pill_tap")
    }

    /**
     * Shows a live interactive preview of the camera-cutout pill so the user can see how it wraps
     * their front camera cutout and test the waveform / X button from Settings.
     */
    fun togglePreviewPill() {
        val next = !_previewMode.value
        if (next) {
            _killedByUser.value = false
            _previewMode.value = true
            CutoutVoiceOverlayService.ensureShown(context)
        } else {
            _previewMode.value = false
            if (!_sessionActive.value) {
                CutoutVoiceOverlayService.dismissImmediately(context)
            }
        }
    }

    /**
     * Immediately kills the active voice session, stops TTS, cancels active mic capture,
     * removes the camera-cutout pill in <1ms, and resumes passive wake word listening if enabled.
     */
    fun killActiveSession() {
        AppLogger.info("VoiceController", "User killed active voice session / cutout pill.")
        _killedByUser.value = true
        _previewMode.value = false
        _sessionActive.value = false
        _overlayState.value = VoiceOverlayState(active = false, phase = VoiceSessionPhase.IDLE)
        // Detach the overlay view synchronously FIRST for instant 0ms response!
        CutoutVoiceOverlayService.dismissImmediately(context)
        activeTurnJob?.cancel()
        activeTurnJob = null
        ttsManager.stop()
        speechManager.cancel()
        WakeWordForegroundService.resumeAfterActiveSession()
    }

    private fun endActiveSession() {
        _sessionActive.value = false
        if (!_previewMode.value) {
            CutoutVoiceOverlayService.hide(context)
        }
        WakeWordForegroundService.resumeAfterActiveSession()
    }

    private fun openMainActivityForVoice(source: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = TriggerCoordinator.ACTION_TRIGGER_VOICE
            putExtra(TriggerCoordinator.EXTRA_TRIGGER_SOURCE, source)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching { context.startActivity(intent) }
    }
}

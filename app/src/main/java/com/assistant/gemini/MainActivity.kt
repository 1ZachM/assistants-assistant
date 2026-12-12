package com.assistant.gemini

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.trigger.HardwareTriggerDetector
import com.assistant.gemini.trigger.TriggerCoordinator
import com.assistant.gemini.trigger.WakeWordForegroundService
import com.assistant.gemini.ui.AssistantRootScreen
import com.assistant.gemini.ui.AssistantTheme
import com.assistant.gemini.voice.TurnFollowUpMode
import com.assistant.gemini.voice.TurnOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var app: AssistantApp
    private val hasMicPermission = MutableStateFlow(false)
    private val hasLocationPermission = MutableStateFlow(false)
    private val hasCameraPermission = MutableStateFlow(false)
    private val hasTaskerPermission = MutableStateFlow(false)
    private var listenAfterMicGrant = false
    private var enableWakeWordAfterMicGrant = false
    private var enableHandGestureAfterCameraGrant = false
    private var isActivityResumed = false
    private val localKeyTriggerDetector = HardwareTriggerDetector()

    private val recordAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission.value = granted
        if (granted && enableWakeWordAfterMicGrant) {
            enableWakeWordAfterMicGrant = false
            app.preferences.wakeWordEnabled = true
            requestNotificationPermissionIfNeeded()
            app.syncWakeWordService()
        } else {
            enableWakeWordAfterMicGrant = false
        }

        if (granted && listenAfterMicGrant) {
            listenAfterMicGrant = false
            startVoiceCapture(isFollowUp = false, followUpTimeoutSec = 0)
        } else {
            listenAfterMicGrant = false
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission.value = granted
        if (granted && enableHandGestureAfterCameraGrant) {
            enableHandGestureAfterCameraGrant = false
            app.preferences.handGestureEnabled = true
            requestNotificationPermissionIfNeeded()
            app.syncHandGestureService()
        } else {
            enableHandGestureAfterCameraGrant = false
        }
    }

    private val taskerPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasTaskerPermission.value = granted || app.taskerController.hasRunTasksPermission()
        com.assistant.gemini.diagnostics.AppLogger.info(
            "Tasker",
            "Tasker PERMISSION_RUN_TASKS runtime request result: granted=${hasTaskerPermission.value}"
        )
        if (!hasTaskerPermission.value) {
            // If Android didn't show a dialog for custom Tasker permission, open App Info -> Permissions -> Additional permissions
            com.assistant.gemini.ui.openAppInfoSettings(this)
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.any { it }
        hasLocationPermission.value = granted
        com.assistant.gemini.diagnostics.AppLogger.info(
            "Location",
            "Location permission prompt result: granted=$granted"
        )
        if (!granted) {
            val canAskAgain = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) ||
                shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
            if (!canAskAgain) {
                com.assistant.gemini.diagnostics.AppLogger.info(
                    "Location",
                    "Location permanently denied; opening App Info Settings."
                )
                com.assistant.gemini.ui.openAppInfoSettings(this)
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        app.syncWakeWordService()
        app.syncHandGestureService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app = application as AssistantApp
        refreshPermissionStates()

        // Always start in Wake On when the app is turned on (regardless of prior state)
        // when autoWakeOnAppLaunch is enabled and mic permission is already granted.
        if (app.preferences.autoWakeOnAppLaunch && hasMicPermission.value) {
            app.preferences.wakeWordEnabled = true
            app.syncWakeWordService()
        }

        setContent {
            val micGranted by hasMicPermission.collectAsState()
            val locGranted by hasLocationPermission.collectAsState()
            val taskerGranted by hasTaskerPermission.collectAsState()
            val themeSettings by app.themeSettings.collectAsState()

            AssistantTheme(settings = themeSettings) {
                AssistantRootScreen(
                    app = app,
                    hasMicPermission = micGranted,
                    hasLocationPermission = locGranted,
                    hasTaskerPermission = taskerGranted,
                    onRequestMicPermissionOnly = {
                        listenAfterMicGrant = false
                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onRequestMicAndListen = { ensureAudioPermissionAndListen() },
                    onStopListening = {
                        app.speechManager.cancel()
                        WakeWordForegroundService.resumeAfterActiveSession()
                    },
                    onHandleTurnOutcome = { outcome ->
                        handleTurnOutcome(outcome)
                    },
                    onRequestLocationPermission = {
                        refreshPermissionStates()
                        if (hasLocationPermission.value) {
                            com.assistant.gemini.diagnostics.AppLogger.info("Location", "GPS Bias permission already granted.")
                        } else {
                            com.assistant.gemini.diagnostics.AppLogger.info("Location", "Requesting GPS Bias location permission.")
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                )
                            )
                        }
                    },
                    onRequestTaskerPermission = {
                        refreshPermissionStates()
                        if (!hasTaskerPermission.value) {
                            taskerPermissionLauncher.launch(
                                com.assistant.gemini.tasker.TaskerIntentBuilder.PERMISSION_RUN_TASKS
                            )
                        }
                    },
                    onToggleWakeWord = { enabled ->
                        handleWakeWordToggle(enabled)
                    },
                    onToggleHandGestures = { enabled ->
                        handleHandGestureToggle(enabled)
                    },
                    onSelectGesturePowerMode = { mode ->
                        handleGesturePowerModeSelection(mode)
                    },
                    onToggleFloatingBubbles = { enabled ->
                        handleFloatingBubblesToggle(enabled)
                    }
                )
            }
        }

        handleIncomingIntent(intent)

        if (app.preferences.aiProvider == com.assistant.gemini.ai.AiProvider.GEMINI_NANO) {
            lifecycleScope.launch {
                app.geminiNanoClient.refreshStatus()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        refreshPermissionStates()
        app.porterController.refreshAvailability()
        app.fastChargerMonitor.refreshNow()
        if (app.preferences.wakeWordEnabled && !WakeWordForegroundService.isRunning.value) {
            app.syncWakeWordService()
        }
        if (app.preferences.handGestureEnabled && !com.assistant.gemini.gesture.HandGestureCameraService.state.value.isServiceEnabled) {
            app.syncHandGestureService()
        }
        if (app.preferences.floatingBubblesEnabled) {
            app.syncFloatingBubbles()
        }
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Fallback hardware key trigger inside the app if AccessibilityService is not connected
        if (!AssistantAccessibilityService.isConnected.value) {
            val triggered = localKeyTriggerDetector.onKeyEvent(
                triggerType = app.preferences.buttonTriggerType,
                keyCode = event.keyCode,
                action = event.action,
                repeatCount = event.repeatCount
            )
            if (triggered) {
                app.ttsManager.stop()
                ensureAudioPermissionAndListen()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_ASSIST -> {
                if (app.preferences.onboardingCompleted) {
                    app.ttsManager.stop()
                    ensureAudioPermissionAndListen()
                }
            }

            TriggerCoordinator.ACTION_TRIGGER_VOICE -> {
                app.ttsManager.stop()
                ensureAudioPermissionAndListen()
            }

            TriggerCoordinator.ACTION_RUN_COMMAND -> {
                val cmd = intent.getStringExtra(TriggerCoordinator.EXTRA_COMMAND).orEmpty().trim()
                if (cmd.isNotEmpty()) {
                    app.ttsManager.stop()
                    lifecycleScope.launch {
                        val outcome = app.orchestrator.handleUserInput(cmd)
                        handleTurnOutcome(outcome)
                    }
                }
            }
        }
    }

    private fun handleTurnOutcome(outcome: TurnOutcome) {
        when (outcome.followUpMode) {
            TurnFollowUpMode.AWAIT_CONFIRMATION -> {
                if (isActivityResumed) {
                    ensureAudioPermissionAndListen(isFollowUp = false, followUpTimeoutSec = 0)
                } else {
                    WakeWordForegroundService.resumeAfterActiveSession()
                }
            }

            TurnFollowUpMode.CONVERSATION_FOLLOW_UP -> {
                if (isActivityResumed) {
                    ensureAudioPermissionAndListen(
                        isFollowUp = true,
                        followUpTimeoutSec = outcome.timeoutSec
                    )
                } else {
                    WakeWordForegroundService.resumeAfterActiveSession()
                }
            }

            TurnFollowUpMode.NONE -> {
                WakeWordForegroundService.resumeAfterActiveSession()
            }
        }
    }

    private fun handleWakeWordToggle(enabled: Boolean) {
        if (!enabled) {
            app.preferences.wakeWordEnabled = false
            app.syncWakeWordService()
            return
        }
        refreshPermissionStates()
        if (hasMicPermission.value) {
            app.preferences.wakeWordEnabled = true
            requestNotificationPermissionIfNeeded()
            app.syncWakeWordService()
        } else {
            enableWakeWordAfterMicGrant = true
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun handleHandGestureToggle(enabled: Boolean) {
        if (!enabled) {
            app.preferences.handGestureEnabled = false
            app.syncHandGestureService()
            return
        }
        refreshPermissionStates()
        if (hasCameraPermission.value) {
            app.preferences.handGestureEnabled = true
            requestNotificationPermissionIfNeeded()
            app.syncHandGestureService()
        } else {
            enableHandGestureAfterCameraGrant = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun handleGesturePowerModeSelection(mode: com.assistant.gemini.gesture.GesturePowerMode?) {
        if (mode == null) {
            handleHandGestureToggle(false)
            return
        }
        app.preferences.gesturePowerMode = mode
        com.assistant.gemini.gesture.HandGestureCameraService.updatePowerMode(mode)
        handleHandGestureToggle(true)
    }

    private fun handleFloatingBubblesToggle(enabled: Boolean) {
        if (!enabled) {
            app.preferences.floatingBubblesEnabled = false
            app.syncFloatingBubbles()
            return
        }
        if (com.assistant.gemini.overlay.FloatingBubbleOverlayService.canDrawOverlays(this)) {
            app.preferences.floatingBubblesEnabled = true
            app.syncFloatingBubbles()
        } else {
            app.preferences.floatingBubblesEnabled = true
            com.assistant.gemini.overlay.FloatingBubbleOverlayService.openOverlayPermissionSettings(this)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun refreshPermissionStates() {
        hasMicPermission.value = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        hasCameraPermission.value = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        hasTaskerPermission.value = app.taskerController.hasRunTasksPermission()

        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        hasLocationPermission.value = fine || coarse
    }

    private fun ensureAudioPermissionAndListen(
        isFollowUp: Boolean = false,
        followUpTimeoutSec: Int = 0
    ) {
        refreshPermissionStates()
        if (hasMicPermission.value) {
            startVoiceCapture(isFollowUp = isFollowUp, followUpTimeoutSec = followUpTimeoutSec)
        } else {
            listenAfterMicGrant = true
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceCapture(
        isFollowUp: Boolean,
        followUpTimeoutSec: Int
    ) {
        app.speechManager.startListening(
            onResult = { transcript ->
                lifecycleScope.launch {
                    try {
                        val outcome = app.orchestrator.handleUserInput(transcript)
                        handleTurnOutcome(outcome)
                    } catch (e: Exception) {
                        WakeWordForegroundService.resumeAfterActiveSession()
                    }
                }
            },
            onError = {
                WakeWordForegroundService.resumeAfterActiveSession()
            },
            onSilentTimeout = {
                WakeWordForegroundService.resumeAfterActiveSession()
            },
            isFollowUp = isFollowUp,
            followUpTimeoutSec = followUpTimeoutSec
        )
    }
}

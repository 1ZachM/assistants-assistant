package com.assistant.gemini.power

import com.assistant.gemini.AssistantApp
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.gesture.FastChargerStatus
import com.assistant.gemini.gesture.HandGestureCameraService
import com.assistant.gemini.overlay.FloatingBubbleOverlayService
import com.assistant.gemini.trigger.WakeWordForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * High-power background features that can be selectively shut off by [BatteryGuardManager]
 * whenever battery level drops below the user's chosen threshold while unplugged.
 */
enum class BatteryDrainFeature(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    WAKE_WORD(
        id = "WAKE_WORD",
        label = "Hotword Wake Listening",
        shortLabel = "Wake Word",
        description = "Stops continuous microphone hotword detection ('Hey Friday')."
    ),
    CAMERA_GESTURES(
        id = "CAMERA_GESTURES",
        label = "Front-Camera Head & Hand Gestures",
        shortLabel = "Camera Gestures",
        description = "Stops front-facing camera gesture tracking."
    ),
    FLOATING_BUBBLES(
        id = "FLOATING_BUBBLES",
        label = "Floating Overlay Bubbles",
        shortLabel = "Floating Bubbles",
        description = "Hides floating overlay control bubbles."
    ),
    CONTINUOUS_CONVERSATION(
        id = "CONTINUOUS_CONVERSATION",
        label = "Extended / Continuous Follow-Up Mic",
        shortLabel = "Follow-Up Mic",
        description = "Pauses automatic post-reply follow-up listening windows."
    ),
    WEAR_COMPANION(
        id = "WEAR_COMPANION",
        label = "Pixel Watch / Wear Companion Bridge",
        shortLabel = "Watch Bridge",
        description = "Dismisses persistent Wear OS reply bridge notification."
    ),
    AUTO_MEMORY_BACKUP(
        id = "AUTO_MEMORY_BACKUP",
        label = "Auto Cloud Memory Backups",
        shortLabel = "Auto Backup",
        description = "Defers automatic background memory database uploads until charged."
    );

    companion object {
        val DEFAULT_SELECTED_IDS: Set<String> = setOf(
            WAKE_WORD.id,
            CAMERA_GESTURES.id,
            FLOATING_BUBBLES.id,
            CONTINUOUS_CONVERSATION.id
        )

        fun fromId(id: String): BatteryDrainFeature? = entries.firstOrNull { it.id == id }
    }
}

data class BatteryGuardUiState(
    val enabled: Boolean = true,
    val isActive: Boolean = false,
    val batteryPercent: Int = 100,
    val isPluggedIn: Boolean = false,
    val thresholdPercent: Int = AppPreferences.DEFAULT_BATTERY_GUARD_THRESHOLD_PCT,
    val pausedFeatures: Set<BatteryDrainFeature> = emptySet(),
    val statusSummary: String = "Monitoring battery"
)

/**
 * Monitors [FastChargerMonitor.status] and automatically shuts off selected high-drain features
 * when unplugged battery drops at or below `batteryGuardThresholdPercent`.
 *
 * Uses a 5% charge hysteresis (or immediate resume on plugging in) when `batteryGuardResumeOnCharge`
 * is enabled so services never rapidly flap on/off around the threshold.
 */
class BatteryGuardManager(
    private val app: AssistantApp
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(
        BatteryGuardUiState(
            enabled = app.preferences.batteryGuardEnabled,
            thresholdPercent = app.preferences.batteryGuardThresholdPercent
        )
    )
    val state: StateFlow<BatteryGuardUiState> = _state.asStateFlow()

    private val pausedByGuard = linkedSetOf<BatteryDrainFeature>()

    fun start() {
        scope.launch {
            app.fastChargerMonitor.status.collect { chg ->
                evaluateNow(chg)
            }
        }
    }

    fun isFeaturePaused(feature: BatteryDrainFeature): Boolean =
        _state.value.isActive && feature in _state.value.pausedFeatures

    fun evaluateNow(status: FastChargerStatus = app.fastChargerMonitor.status.value) {
        val prefs = app.preferences
        val enabled = prefs.batteryGuardEnabled
        val threshold = prefs.batteryGuardThresholdPercent
        val selectedFeatures = prefs.batteryGuardFeatures
            .mapNotNull { BatteryDrainFeature.fromId(it) }
            .toSet()

        val wasActive = _state.value.isActive
        val shouldBeActive = shouldActivateBatteryGuard(
            enabled = enabled,
            batteryPercent = status.batteryPercent,
            isPluggedIn = status.isPluggedIn,
            thresholdPercent = threshold,
            currentlyActive = wasActive
        )

        if (shouldBeActive) {
            enforceShutoff(selectedFeatures, status.batteryPercent, threshold)
        } else if (wasActive) {
            releaseShutoff(status)
        } else {
            val summary = when {
                !enabled -> "Battery Guard off (${status.batteryPercent}%)"
                status.isPluggedIn -> "Charging (${status.batteryPercent}%) — all features allowed"
                else -> "Standby (${status.batteryPercent}% > ${threshold}% cutoff)"
            }
            _state.value = BatteryGuardUiState(
                enabled = enabled,
                isActive = false,
                batteryPercent = status.batteryPercent,
                isPluggedIn = status.isPluggedIn,
                thresholdPercent = threshold,
                pausedFeatures = emptySet(),
                statusSummary = summary
            )
        }
    }

    private fun enforceShutoff(
        selectedFeatures: Set<BatteryDrainFeature>,
        batteryPercent: Int,
        threshold: Int
    ) {
        val prefs = app.preferences
        val newlyPaused = mutableListOf<BatteryDrainFeature>()

        if (BatteryDrainFeature.WAKE_WORD in selectedFeatures) {
            if (WakeWordForegroundService.isRunning.value || prefs.wakeWordEnabled) {
                if (pausedByGuard.add(BatteryDrainFeature.WAKE_WORD)) {
                    newlyPaused += BatteryDrainFeature.WAKE_WORD
                }
                runCatching { WakeWordForegroundService.stop(app) }
            }
        }

        if (BatteryDrainFeature.CAMERA_GESTURES in selectedFeatures) {
            if (HandGestureCameraService.state.value.isServiceEnabled || prefs.handGestureEnabled) {
                if (pausedByGuard.add(BatteryDrainFeature.CAMERA_GESTURES)) {
                    newlyPaused += BatteryDrainFeature.CAMERA_GESTURES
                }
                runCatching { HandGestureCameraService.stop(app) }
            }
        }

        if (BatteryDrainFeature.FLOATING_BUBBLES in selectedFeatures) {
            if (FloatingBubbleOverlayService.isRunning.value || prefs.floatingBubblesEnabled) {
                if (pausedByGuard.add(BatteryDrainFeature.FLOATING_BUBBLES)) {
                    newlyPaused += BatteryDrainFeature.FLOATING_BUBBLES
                }
                runCatching { FloatingBubbleOverlayService.sync(app, enabled = false, selectedBubbles = emptySet()) }
            }
        }

        if (BatteryDrainFeature.CONTINUOUS_CONVERSATION in selectedFeatures) {
            if (pausedByGuard.add(BatteryDrainFeature.CONTINUOUS_CONVERSATION)) {
                newlyPaused += BatteryDrainFeature.CONTINUOUS_CONVERSATION
            }
            if (app.speechManager.state.value.isFollowUpListening) {
                runCatching { app.voiceController.killActiveSession() }
            }
        }

        if (BatteryDrainFeature.WEAR_COMPANION in selectedFeatures) {
            if (prefs.wearCompanionEnabled) {
                if (pausedByGuard.add(BatteryDrainFeature.WEAR_COMPANION)) {
                    newlyPaused += BatteryDrainFeature.WEAR_COMPANION
                }
                runCatching { app.wearCompanionManager.dismissCompanionNotification() }
            }
        }

        if (BatteryDrainFeature.AUTO_MEMORY_BACKUP in selectedFeatures) {
            if (prefs.driveAutoBackupMemory) {
                if (pausedByGuard.add(BatteryDrainFeature.AUTO_MEMORY_BACKUP)) {
                    newlyPaused += BatteryDrainFeature.AUTO_MEMORY_BACKUP
                }
            }
        }

        if (newlyPaused.isNotEmpty()) {
            val names = newlyPaused.joinToString(", ") { it.shortLabel }
            AppLogger.warn(
                "BatteryGuard",
                "Battery at $batteryPercent% (<= $threshold% cutoff) — paused: $names"
            )
        }

        val activePaused = selectedFeatures.filter { it in pausedByGuard }.toSet()
        val pausedNames = activePaused.joinToString(", ") { it.shortLabel }.ifBlank { "none active" }
        _state.value = BatteryGuardUiState(
            enabled = true,
            isActive = true,
            batteryPercent = batteryPercent,
            isPluggedIn = false,
            thresholdPercent = threshold,
            pausedFeatures = activePaused,
            statusSummary = "Active at $batteryPercent% (<= $threshold%) · Paused: $pausedNames"
        )
    }

    private fun releaseShutoff(status: FastChargerStatus) {
        val prefs = app.preferences
        val toRestore = pausedByGuard.toSet()
        pausedByGuard.clear()

        if (prefs.batteryGuardResumeOnCharge && toRestore.isNotEmpty()) {
            if (BatteryDrainFeature.WAKE_WORD in toRestore && prefs.wakeWordEnabled) {
                runCatching { app.syncWakeWordService() }
            }
            if (BatteryDrainFeature.CAMERA_GESTURES in toRestore && prefs.handGestureEnabled) {
                runCatching { app.syncHandGestureService() }
            }
            if (BatteryDrainFeature.FLOATING_BUBBLES in toRestore && prefs.floatingBubblesEnabled) {
                runCatching { app.syncFloatingBubbles() }
            }
            if (BatteryDrainFeature.WEAR_COMPANION in toRestore && prefs.wearCompanionEnabled) {
                runCatching { app.wearCompanionManager.syncCompanionNotification() }
            }
            AppLogger.info(
                "BatteryGuard",
                "Battery recovered (${status.batteryPercent}%, plugged=${status.isPluggedIn}) — resumed ${toRestore.size} feature(s)."
            )
        }

        val reason = if (status.isPluggedIn) "Charging (${status.batteryPercent}%)" else "Recovered (${status.batteryPercent}%)"
        _state.value = BatteryGuardUiState(
            enabled = prefs.batteryGuardEnabled,
            isActive = false,
            batteryPercent = status.batteryPercent,
            isPluggedIn = status.isPluggedIn,
            thresholdPercent = prefs.batteryGuardThresholdPercent,
            pausedFeatures = emptySet(),
            statusSummary = "$reason — Battery Guard standby"
        )
    }

    companion object {
        const val HYSTERESIS_PERCENT = 5

        /**
         * Pure evaluation function (unit-testable) for Low-Battery Auto-Shutoff with hysteresis.
         */
        fun shouldActivateBatteryGuard(
            enabled: Boolean,
            batteryPercent: Int,
            isPluggedIn: Boolean,
            thresholdPercent: Int,
            currentlyActive: Boolean,
            hysteresisPercent: Int = HYSTERESIS_PERCENT
        ): Boolean {
            if (!enabled || isPluggedIn) return false
            val pct = batteryPercent.coerceIn(0, 100)
            val cutoff = thresholdPercent.coerceIn(5, 60)
            return if (!currentlyActive) {
                pct <= cutoff
            } else {
                pct < (cutoff + hysteresisPercent).coerceAtMost(95)
            }
        }
    }
}

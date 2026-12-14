package com.assistant.gemini.gesture

import kotlinx.serialization.Serializable

@Serializable
enum class CustomGestureKind(val label: String) {
    HAND_SYMBOL("Hand Symbol (Finger Sign)"),
    HAND_MOTION("Hand Motion (Swipe Sequence)")
}

@Serializable
enum class MotionDirection(val label: String, val arrow: String) {
    UP("Swipe Up", "↑"),
    DOWN("Swipe Down", "↓"),
    LEFT("Swipe Left", "←"),
    RIGHT("Swipe Right", "→"),
    WAVE("Wave", "👋")
}

@Serializable
enum class CustomGestureTriggerType(val label: String) {
    BUILTIN_ACTION("Built-in Action"),
    AI_COMMAND("Run AI Command"),
    TASKER_TASK("Run Tasker Task"),
    LAUNCH_APP("Launch App")
}

@Serializable
data class CustomGestureDefinition(
    val id: String,
    val name: String,
    val kind: CustomGestureKind,
    val enabled: Boolean = true,
    // Hand symbol finger mask (used when kind == HAND_SYMBOL)
    val thumb: Boolean = false,
    val index: Boolean = false,
    val middle: Boolean = false,
    val ring: Boolean = false,
    val pinky: Boolean = false,
    val nearNose: Boolean = false,
    // Hand motion sequence (1 or 2 steps, used when kind == HAND_MOTION)
    val motionSequence: List<MotionDirection> = emptyList(),
    // What to run when triggered
    val triggerType: CustomGestureTriggerType = CustomGestureTriggerType.BUILTIN_ACTION,
    val builtinActionName: String = CameraGestureAction.START_VOICE_MIC.name,
    val commandText: String = ""
) {
    fun patternSummary(): String = when (kind) {
        CustomGestureKind.HAND_SYMBOL -> {
            val active = buildList {
                if (thumb) add("Thumb")
                if (index) add("Index")
                if (middle) add("Middle")
                if (ring) add("Ring")
                if (pinky) add("Pinky")
            }
            val base = if (active.isEmpty()) "Closed Fist (0 fingers)" else active.joinToString(" + ")
            if (nearNose) "$base (Near Nose)" else base
        }

        CustomGestureKind.HAND_MOTION -> {
            if (motionSequence.isEmpty()) {
                "No motion steps"
            } else {
                motionSequence.joinToString(" → ") { "${it.arrow} ${it.label}" }
            }
        }
    }

    fun actionSummary(): String = when (triggerType) {
        CustomGestureTriggerType.BUILTIN_ACTION -> {
            val act = runCatching { CameraGestureAction.valueOf(builtinActionName) }
                .getOrDefault(CameraGestureAction.START_VOICE_MIC)
            act.label
        }
        CustomGestureTriggerType.AI_COMMAND -> "AI: \"$commandText\""
        CustomGestureTriggerType.TASKER_TASK -> "Tasker: $commandText"
        CustomGestureTriggerType.LAUNCH_APP -> "Open App: $commandText"
    }
}

/**
 * Pure, unit-testable matcher for user-built Custom Hand Symbols (any 5-finger combination,
 * e.g. Thumbs Up, Rock/Horns, Shaka, Finger Gun, Closed Fist) and Custom Hand Motion Sequences
 * (e.g. Left → Right, Up → Down).
 */
class CustomGestureMatcher(
    private val baseHoldFrames: Int = 3,
    private val sequenceWindowMs: Long = 1700L,
    private val cooldownMs: Long = 2000L
) {
    private var lastSymbolId: String? = null
    private var symbolHoldCount: Int = 0
    private var lastSymbolTriggerMs: Long? = null

    private data class TimedDirection(val direction: MotionDirection, val timestampMs: Long)
    private val motionHistory = ArrayDeque<TimedDirection>()
    private var lastMotionTriggerMs: Long? = null

    fun reset() {
        lastSymbolId = null
        symbolHoldCount = 0
        motionHistory.clear()
    }

    /**
     * Checks whether the current hand pose matches any enabled `HAND_SYMBOL` custom gesture.
     * Returns the matched [CustomGestureDefinition] once held steadily across sensitivity-adjusted frames.
     */
    fun matchHandSymbol(
        landmarks: List<NormalizedPoint>,
        noseAnchor: NoseFaceAnchor?,
        definitions: List<CustomGestureDefinition>,
        timestampMs: Long,
        sensitivity: Float = 1.0f,
        ridingProfile: RidingGestureProfile = RidingGestureProfile()
    ): CustomGestureDefinition? {
        val enabledSymbols = definitions.filter { it.enabled && it.kind == CustomGestureKind.HAND_SYMBOL }
        if (enabledSymbols.isEmpty() || landmarks.size < 21) {
            lastSymbolId = null
            symbolHoldCount = 0
            return null
        }

        val lastTrig = lastSymbolTriggerMs
        if (lastTrig != null && timestampMs - lastTrig < cooldownMs) {
            lastSymbolId = null
            symbolHoldCount = 0
            return null
        }

        val pose = FingerCountAndNoseClassifier.extractFingerPoseMask(
            landmarks = landmarks,
            noseAnchor = noseAnchor,
            sensitivity = sensitivity,
            glovesMode = ridingProfile.glovesMode,
            helmetMode = ridingProfile.helmetMode
        )
        // Prefer nearNose-specific definitions first if multiple share the same finger mask
        val matched = enabledSymbols
            .sortedByDescending { it.nearNose }
            .firstOrNull { def ->
                def.thumb == pose.thumb &&
                    def.index == pose.index &&
                    def.middle == pose.middle &&
                    def.ring == pose.ring &&
                    def.pinky == pose.pinky &&
                    (!def.nearNose || pose.nearNose)
            }

        if (matched == null) {
            lastSymbolId = null
            symbolHoldCount = 0
            return null
        }

        if (matched.id == lastSymbolId) {
            symbolHoldCount++
        } else {
            lastSymbolId = matched.id
            symbolHoldCount = 1
        }

        val requiredFrames = FingerCountAndNoseClassifier.effectiveHoldFramesFor(
            baseFrames = baseHoldFrames,
            sensitivity = sensitivity,
            vibrationDamping = ridingProfile.clampedDamping
        )
        if (symbolHoldCount >= requiredFrames) {
            lastSymbolTriggerMs = timestampMs
            lastSymbolId = null
            symbolHoldCount = 0
            return matched
        }
        return null
    }

    /**
     * Records a detected directional motion and checks if it completes any enabled `HAND_MOTION`
     * sequence (prioritizing longer 2-step sequences over 1-step sequences).
     */
    fun recordMotionDirection(
        direction: MotionDirection,
        definitions: List<CustomGestureDefinition>,
        timestampMs: Long
    ): CustomGestureDefinition? {
        val enabledMotions = definitions
            .filter { it.enabled && it.kind == CustomGestureKind.HAND_MOTION && it.motionSequence.isNotEmpty() }
            .sortedByDescending { it.motionSequence.size }
        if (enabledMotions.isEmpty()) return null

        val lastTrig = lastMotionTriggerMs
        if (lastTrig != null && timestampMs - lastTrig < cooldownMs) {
            return null
        }

        while (motionHistory.isNotEmpty() && timestampMs - motionHistory.first().timestampMs > sequenceWindowMs) {
            motionHistory.removeFirst()
        }
        motionHistory.addLast(TimedDirection(direction, timestampMs))
        while (motionHistory.size > 4) {
            motionHistory.removeFirst()
        }

        val recentDirs = motionHistory.map { it.direction }
        val match = enabledMotions.firstOrNull { def ->
            val seq = def.motionSequence
            recentDirs.size >= seq.size && recentDirs.takeLast(seq.size) == seq
        }
        if (match != null) {
            lastMotionTriggerMs = timestampMs
            motionHistory.clear()
        }
        return match
    }
}

object CustomGesturePresets {
    fun all(): List<CustomGestureDefinition> = listOf(
        CustomGestureDefinition(
            id = "preset_thumbs_up",
            name = "Thumbs Up (Yes)",
            kind = CustomGestureKind.HAND_SYMBOL,
            thumb = true,
            triggerType = CustomGestureTriggerType.BUILTIN_ACTION,
            builtinActionName = CameraGestureAction.ANSWER_YES.name
        ),
        CustomGestureDefinition(
            id = "preset_rock_horns",
            name = "Rock / Horns (Flashlight)",
            kind = CustomGestureKind.HAND_SYMBOL,
            index = true,
            pinky = true,
            triggerType = CustomGestureTriggerType.BUILTIN_ACTION,
            builtinActionName = CameraGestureAction.TOGGLE_FLASHLIGHT.name
        ),
        CustomGestureDefinition(
            id = "preset_shaka",
            name = "Shaka / Hang Loose (Voice Mic)",
            kind = CustomGestureKind.HAND_SYMBOL,
            thumb = true,
            pinky = true,
            triggerType = CustomGestureTriggerType.BUILTIN_ACTION,
            builtinActionName = CameraGestureAction.START_VOICE_MIC.name
        ),
        CustomGestureDefinition(
            id = "preset_finger_gun",
            name = "Finger Gun (Bring Forward)",
            kind = CustomGestureKind.HAND_SYMBOL,
            thumb = true,
            index = true,
            triggerType = CustomGestureTriggerType.BUILTIN_ACTION,
            builtinActionName = CameraGestureAction.BRING_APP_FORWARD.name
        ),
        CustomGestureDefinition(
            id = "preset_closed_fist",
            name = "Closed Fist Hold (Mute / Stop)",
            kind = CustomGestureKind.HAND_SYMBOL,
            triggerType = CustomGestureTriggerType.BUILTIN_ACTION,
            builtinActionName = CameraGestureAction.MUTE_STOP_SPEECH.name
        ),
        CustomGestureDefinition(
            id = "preset_motion_lr",
            name = "Swipe Left → Right (Navigate Home)",
            kind = CustomGestureKind.HAND_MOTION,
            motionSequence = listOf(MotionDirection.LEFT, MotionDirection.RIGHT),
            triggerType = CustomGestureTriggerType.AI_COMMAND,
            commandText = "Navigate to Home with OsmAnd"
        ),
        CustomGestureDefinition(
            id = "preset_motion_ud",
            name = "Swipe Up → Down (Toggle Flashlight)",
            kind = CustomGestureKind.HAND_MOTION,
            motionSequence = listOf(MotionDirection.UP, MotionDirection.DOWN),
            triggerType = CustomGestureTriggerType.BUILTIN_ACTION,
            builtinActionName = CameraGestureAction.TOGGLE_FLASHLIGHT.name
        )
    )
}

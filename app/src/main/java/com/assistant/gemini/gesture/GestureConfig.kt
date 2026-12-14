package com.assistant.gemini.gesture

import kotlinx.serialization.Serializable

/**
 * Controls when the front-facing camera gesture engine is allowed to run.
 */
enum class GesturePowerMode(
    val shortLabel: String,
    val label: String,
    val description: String
) {
    FAST_CHARGING_ONLY(
        shortLabel = "FastChg",
        label = "Fast Charging Only",
        description = "Safest for battery. Camera only runs on USB-PD / Fast Wireless (10W+)."
    ),
    SLOW_OR_FAST_CHARGING(
        shortLabel = "AnyChg",
        label = "Slow + Fast Charging",
        description = "Camera runs whenever plugged into any charger (USB, AC, or Wireless)."
    ),
    NO_CHARGING_REQUIRED(
        shortLabel = "Battery",
        label = "No Charging Needed (Battery)",
        description = "Camera runs even unplugged on battery. Uses noticeably more battery."
    )
}

/**
 * Configurable action that can be bound to camera gestures (especially Nose Touch & 1–5 Fingers).
 */
enum class CameraGestureAction(
    val label: String,
    val shortLabel: String
) {
    ANSWER_YES("Answer AI \"Yes\" (Confirm)", "Answer Yes"),
    ANSWER_NO("Answer AI \"No\" (Cancel)", "Answer No"),
    START_VOICE_MIC("Start Voice Listening (Mic)", "Voice Mic"),
    PRIVACY_SHHH_MUTE("Shhh! Stop AI & Toggle Privacy Mute", "Shhh / Mute"),
    BOOKMARK_TO_MEMORY("Remember That (Save to AI Memory)", "Save Memory"),
    TOGGLE_FLASHLIGHT("Toggle Flashlight", "Flashlight"),
    BRING_APP_FORWARD("Bring Assistant Forward", "Bring Forward"),
    MUTE_STOP_SPEECH("Stop Speaking / Cancel Mic", "Stop / Mute"),
    SEND_NUMBER_CHOICE("Send Finger Count (\"1\"–\"5\") to AI", "Send #"),
    NONE("Disabled (Do Nothing)", "Off")
}

/**
 * All front-camera gestures recognized by the combined Vision pipeline:
 * - ML Kit Face Detection (Head Nod Yes, Head Shake No, Nose Landmark)
 * - MediaPipe Hand Landmarker (1–5 Fingers Held Up, 1-Finger Nose Touch)
 * - Optical Flow Fallback (Wave, Swipe Up/Down/Left/Right)
 */
enum class HandGestureType(val label: String) {
    WAVE_TRIGGER("Wave (Listen)"),
    SWIPE_UP("Swipe Up (Bring Forward)"),
    SWIPE_DOWN("Swipe Down (Stop)"),
    SWIPE_LEFT("Swipe Left (Mute/Cancel)"),
    SWIPE_RIGHT("Swipe Right (Mute/Cancel)"),
    HEAD_NOD_YES("Head Nod Up/Down (Yes)"),
    HEAD_SHAKE_NO("Head Shake Side-to-Side (No)"),
    NOSE_TOUCH_BOOP("1-Finger Nose Touch (Boop)"),
    FINGERS_1("1 Finger Held Up"),
    FINGERS_2("2 Fingers Held Up"),
    FINGERS_3("3 Fingers Held Up"),
    FINGERS_4("4 Fingers Held Up"),
    FINGERS_5("5 Fingers (Open Palm)")
}

/**
 * Explicit 4-state measurement semantics so missing, stale, or invalid sensor data can never be
 * silently mistaken for a valid `0.0` ("smooth riding") reading.
 */
@Serializable
enum class MeasurementStatus(val label: String) {
    VALID("Valid"),
    MISSING("Missing"),
    STALE("Stale"),
    INVALID("Invalid")
}

data class SensorChannelHealth(
    val status: MeasurementStatus = MeasurementStatus.MISSING,
    val label: String = "",
    val lastValidMs: Long = 0L,
    val detail: String = ""
)

data class SensorHealthSummary(
    val phoneGyro: SensorChannelHealth = SensorChannelHealth(MeasurementStatus.MISSING, "Phone Gyro"),
    val phoneShock: SensorChannelHealth = SensorChannelHealth(MeasurementStatus.MISSING, "Phone Shock"),
    val vehicleComputer: SensorChannelHealth = SensorChannelHealth(MeasurementStatus.MISSING, "Vehicle Computer"),
    val rejectedPacketCount: Int = 0,
    val lastRejectionReason: String = ""
)

/**
 * Calibration session quality grade distinguishing reliable dual-sensor rides from partial or
 * insufficient data captures.
 */
@Serializable
enum class CalibrationQuality(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    INSUFFICIENT("Insufficient")
}

/**
 * Phone mounting location on a motorcycle or off-road vehicle — used for mount-specific learning
 * and organizing saved [VehicleRidingProfile] calibration profiles.
 *
 * [mountHarmonicFactor] accounts for typical mounting-point resonance differences
 * (handlebars & triple clamps transmit sharper high-frequency engine/fork harmonics than
 * damped tank bags or fairing rally towers).
 */
@Serializable
enum class PhoneMountLocation(
    val label: String,
    val shortLabel: String,
    val mountHarmonicFactor: Float = 1.0f
) {
    HANDLEBAR("Handlebar Mount", "Handlebar", 1.08f),
    TRIPLE_CLAMP("Triple Clamp / Stem", "Triple Clamp", 1.06f),
    FAIRING_TOWER("Fairing / Rally Tower", "Rally Tower", 0.96f),
    TANK_BAG("Tank Bag / Top Mount", "Tank Bag", 0.92f),
    DASH_BAR("Dash / GPS Bar", "Dash Bar", 1.04f),
    OTHER("Other Mount", "Other", 1.00f)
}

/**
 * Selects where motion telemetry comes from for terrain classification, calibration, and
 * violent-motion protection.
 */
@Serializable
enum class MotionTelemetrySource(val label: String, val shortLabel: String) {
    PHONE_IMU("Phone IMU Sensors Only", "Phone IMU"),
    VEHICLE_COMPUTER_WITH_FALLBACK("Vehicle Computer + Phone IMU Fallback", "Bike + IMU"),
    VEHICLE_COMPUTER_ONLY("Vehicle Computer Only", "Bike Only")
}

/**
 * Live terrain classification produced by the bounded streaming [TerrainClassifier].
 * Distinguishes smooth cruising from gravel, washboard chatter, rough trail, and single-track.
 */
@Serializable
enum class TerrainState(
    val label: String,
    val adaptiveDampingBoost: Float,
    val minimumSuggestedDamping: Float,
    val roughnessRank: Int
) {
    STATIONARY("Stationary", 0.0f, 0.0f, 0),
    HIGHWAY_CRUISE("Highway / Street", 0.0f, 0.45f, 1),
    GRAVEL_ROAD("Gravel Road", 0.15f, 0.90f, 2),
    WASHBOARD("Washboard", 0.30f, 1.25f, 3),
    ROUGH_TRAIL("Rough Trail", 0.45f, 1.50f, 4),
    AGGRESSIVE_SINGLE_TRACK("Aggressive Single-Track", 0.60f, 1.80f, 5)
}

/**
 * High-level riding context used by the Context-Sensitive Assistant to adapt voice reply length
 * and interaction safety automatically based on motion & terrain.
 */
@Serializable
enum class RideAssistantContext(
    val label: String,
    val promptGuidance: String
) {
    STATIONARY(
        label = "Stationary",
        promptGuidance = "The rider is stationary. Normal, full-detail responses and interactive confirmations are safe."
    ),
    CRUISING(
        label = "Cruising",
        promptGuidance = "The rider is actively cruising on a motorcycle. Keep spoken responses concise (1–2 short sentences), eyes-free, and direct; avoid long lists."
    ),
    ROUGH_TERRAIN(
        label = "Rough Terrain",
        promptGuidance = "The rider is on rough off-road terrain or washboard. Reply in ONE ultra-brief safety-first sentence (under ~15 words), execute clear actions immediately without verbose explanations, and defer non-urgent follow-up questions until they stop."
    )
}

/**
 * **Vibration Damping Configuration** (architecturally separated from Violent-Motion Protection).
 *
 * Controls how aggressively ordinary riding vibration and visual jitter are filtered *while
 * gesture recognition remains active* (helmet tracking, gloved-hand thresholds, median filtering,
 * and optional terrain-aware adaptive damping).
 */
@Serializable
data class VibrationDampingConfig(
    /**
     * Baseline vibration damping level from `0.0f` (Off) up to `2.0f` (200% Extreme Off-Road):
     * - `0.00..0.35`: Light
     * - `0.36..0.75`: Motorcycle Street
     * - `0.76..1.15`: Rough Pavement / V-Twin
     * - `1.16..1.60`: Motorcycle Off-Road / Gravel
     * - `1.61..2.00`: Extreme Off-Road / Single-Track & Whoops
     */
    val dampingLevel: Float = 0.0f,
    val helmetMode: Boolean = false,
    val glovesMode: Boolean = false,
    /** Dynamically adjusts effective damping up/down based on live [TerrainState]. */
    val adaptiveTerrainEnabled: Boolean = false
) {
    val clampedDamping: Float
        get() = dampingLevel.coerceIn(0f, RidingGestureProfile.MAX_VIBRATION_DAMPING)
}

/**
 * **Violent-Motion Protection Configuration** (architecturally separated from Vibration Damping).
 *
 * Controls *when gesture recognition temporarily stops altogether* during severe impacts or rapid
 * handlebar rotation, and how quickly it auto-resumes once motion settles.
 */
@Serializable
data class ViolentMotionProtectionConfig(
    /** Automatically cancel & pause gesture recognition during violent gyro/shock events. */
    val enabled: Boolean = true,
    /** Gyroscope rotational velocity cutoff (deg/s) that triggers auto-pause (`60..360 deg/s`). */
    val gyroCutoffDegPerSec: Float = RidingGestureProfile.DEFAULT_VIOLENT_GYRO_DEG_S,
    /** Linear shock acceleration cutoff (G) that triggers auto-pause (`0.6..3.5 G`). */
    val shockCutoffG: Float = RidingGestureProfile.DEFAULT_VIOLENT_SHOCK_G,
    /** Seconds of calm motion required before gestures auto-resume (`0.5..10.0s`). */
    val resumeDelaySec: Float = RidingGestureProfile.DEFAULT_VIOLENT_RESUME_SEC
) {
    val clampedGyroThresholdDegS: Float
        get() = gyroCutoffDegPerSec.coerceIn(
            RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S,
            RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S
        )

    val clampedShockThresholdG: Float
        get() = shockCutoffG.coerceIn(
            RidingGestureProfile.MIN_VIOLENT_SHOCK_G,
            RidingGestureProfile.MAX_VIOLENT_SHOCK_G
        )

    val clampedResumeDelaySec: Float
        get() = resumeDelaySec.coerceIn(
            RidingGestureProfile.MIN_VIOLENT_RESUME_SEC,
            RidingGestureProfile.MAX_VIOLENT_RESUME_SEC
        )
}

/**
 * Persisted record of a completed calibration ride so the rider can compare Highway, Gravel,
 * Washboard, Technical Single-Track, Touring, and mount-specific runs over time or re-apply them.
 */
@Serializable
data class CalibrationHistoryEntry(
    val id: String,
    val timestampMs: Long,
    val label: String,
    val mountLocation: PhoneMountLocation = PhoneMountLocation.HANDLEBAR,
    val detectedTerrain: TerrainState = TerrainState.HIGHWAY_CRUISE,
    val quality: CalibrationQuality = CalibrationQuality.GOOD,
    val qualityReason: String = "",
    val durationSec: Float = 0f,
    val sampleCount: Int = 0,
    val validGyroSamples: Int = 0,
    val validShockSamples: Int = 0,
    val rmsGyroDegS: Float = 0f,
    val rmsShockG: Float = 0f,
    val p90GyroDegS: Float = 0f,
    val p90ShockG: Float = 0f,
    val maxGyroDegS: Float = 0f,
    val maxShockG: Float = 0f,
    val recommendedDamping: Float = 0.65f,
    val recommendedGyroCutoffDegS: Float = RidingGestureProfile.DEFAULT_VIOLENT_GYRO_DEG_S,
    val recommendedShockCutoffG: Float = RidingGestureProfile.DEFAULT_VIOLENT_SHOCK_G,
    val recommendedResumeDelaySec: Float = RidingGestureProfile.DEFAULT_VIOLENT_RESUME_SEC,
    val summaryText: String = ""
)

/**
 * Saved calibration & riding configuration profile for an individual motorcycle, mount location,
 * and riding setup (e.g., "KTM 890 Adv · Rally Tower", "Road Glide · Handlebar").
 */
@Serializable
data class VehicleRidingProfile(
    val id: String,
    val name: String,
    val mountLocation: PhoneMountLocation = PhoneMountLocation.HANDLEBAR,
    val damping: VibrationDampingConfig = VibrationDampingConfig(),
    val violentProtection: ViolentMotionProtectionConfig = ViolentMotionProtectionConfig(),
    val telemetrySource: MotionTelemetrySource = MotionTelemetrySource.PHONE_IMU,
    val contextSensitiveAssistantEnabled: Boolean = false,
    val preferredTerrain: TerrainState? = null,
    val lastCalibratedSummary: String = "",
    val updatedAtMs: Long = 0L
) {
    fun toRidingGestureProfile(
        manualProfileOverride: Boolean = false,
        autoMatchProfileEnabled: Boolean = false
    ): RidingGestureProfile = RidingGestureProfile(
        damping = damping,
        violentProtection = violentProtection,
        telemetrySource = telemetrySource,
        contextSensitiveAssistantEnabled = contextSensitiveAssistantEnabled,
        manualProfileOverride = manualProfileOverride,
        autoMatchProfileEnabled = autoMatchProfileEnabled,
        mountLocation = mountLocation
    )
}

/**
 * Active composite riding profile applied across head, hand-landmark, optical-flow, terrain,
 * telemetry, and violent-motion protection subsystems.
 *
 * Explicitly keeps [damping] (filtering ordinary vibration while active) separated from
 * [violentProtection] (temporarily stopping recognition altogether during violent jolts).
 */
@Serializable
data class RidingGestureProfile(
    val damping: VibrationDampingConfig = VibrationDampingConfig(),
    val violentProtection: ViolentMotionProtectionConfig = ViolentMotionProtectionConfig(),
    val telemetrySource: MotionTelemetrySource = MotionTelemetrySource.PHONE_IMU,
    val contextSensitiveAssistantEnabled: Boolean = false,
    /** When true, prevents automatic terrain adaptation or condition matching from overriding rider settings. */
    val manualProfileOverride: Boolean = false,
    /** When true (and [manualProfileOverride] is false), matches live terrain against saved vehicle profiles. */
    val autoMatchProfileEnabled: Boolean = false,
    val mountLocation: PhoneMountLocation = PhoneMountLocation.HANDLEBAR
) {
    /** Compatibility constructor preserving direct parameter call sites. */
    constructor(
        helmetMode: Boolean = false,
        glovesMode: Boolean = false,
        vibrationDamping: Float = 0.0f,
        violentMotionAutoPauseEnabled: Boolean = true,
        violentGyroThresholdDegPerSec: Float = DEFAULT_VIOLENT_GYRO_DEG_S,
        violentShockThresholdG: Float = DEFAULT_VIOLENT_SHOCK_G,
        violentMotionResumeDelaySec: Float = DEFAULT_VIOLENT_RESUME_SEC,
        adaptiveTerrainEnabled: Boolean = false,
        telemetrySource: MotionTelemetrySource = MotionTelemetrySource.PHONE_IMU,
        contextSensitiveAssistantEnabled: Boolean = false,
        manualProfileOverride: Boolean = false,
        autoMatchProfileEnabled: Boolean = false,
        mountLocation: PhoneMountLocation = PhoneMountLocation.HANDLEBAR
    ) : this(
        damping = VibrationDampingConfig(
            dampingLevel = vibrationDamping,
            helmetMode = helmetMode,
            glovesMode = glovesMode,
            adaptiveTerrainEnabled = adaptiveTerrainEnabled
        ),
        violentProtection = ViolentMotionProtectionConfig(
            enabled = violentMotionAutoPauseEnabled,
            gyroCutoffDegPerSec = violentGyroThresholdDegPerSec,
            shockCutoffG = violentShockThresholdG,
            resumeDelaySec = violentMotionResumeDelaySec
        ),
        telemetrySource = telemetrySource,
        contextSensitiveAssistantEnabled = contextSensitiveAssistantEnabled,
        manualProfileOverride = manualProfileOverride,
        autoMatchProfileEnabled = autoMatchProfileEnabled,
        mountLocation = mountLocation
    )

    // Delegating properties for vibration damping
    val helmetMode: Boolean get() = damping.helmetMode
    val glovesMode: Boolean get() = damping.glovesMode
    val vibrationDamping: Float get() = damping.dampingLevel
    val adaptiveTerrainEnabled: Boolean get() = damping.adaptiveTerrainEnabled
    val clampedDamping: Float get() = damping.clampedDamping

    // Delegating properties for violent-motion protection
    val violentMotionAutoPauseEnabled: Boolean get() = violentProtection.enabled
    val violentGyroThresholdDegPerSec: Float get() = violentProtection.gyroCutoffDegPerSec
    val violentShockThresholdG: Float get() = violentProtection.shockCutoffG
    val violentMotionResumeDelaySec: Float get() = violentProtection.resumeDelaySec
    val clampedGyroThresholdDegS: Float get() = violentProtection.clampedGyroThresholdDegS
    val clampedShockThresholdG: Float get() = violentProtection.clampedShockThresholdG
    val clampedResumeDelaySec: Float get() = violentProtection.clampedResumeDelaySec

    /** Returns a copy with adjusted effective damping (e.g., from live terrain adaptation). */
    fun withEffectiveDamping(effectiveDamping: Float): RidingGestureProfile =
        copy(damping = damping.copy(dampingLevel = effectiveDamping.coerceIn(0f, MAX_VIBRATION_DAMPING)))

    companion object {
        const val MAX_VIBRATION_DAMPING = 2.0f
        const val MIN_VIOLENT_GYRO_DEG_S = 60f
        const val MAX_VIOLENT_GYRO_DEG_S = 360f
        const val DEFAULT_VIOLENT_GYRO_DEG_S = 140f
        const val MIN_VIOLENT_SHOCK_G = 0.6f
        const val MAX_VIOLENT_SHOCK_G = 3.5f
        const val DEFAULT_VIOLENT_SHOCK_G = 1.6f
        const val MIN_VIOLENT_RESUME_SEC = 0.5f
        const val MAX_VIOLENT_RESUME_SEC = 10.0f
        const val DEFAULT_VIOLENT_RESUME_SEC = 1.5f
    }
}


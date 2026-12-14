package com.assistant.gemini.gesture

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
 * Motorcycle & rough-mount adaptation profile applied across head, hand-landmark,
 * optical-flow, and IMU gyro/shock gesture guard subsystems.
 */
data class RidingGestureProfile(
    val helmetMode: Boolean = false,
    val glovesMode: Boolean = false,
    /**
     * Vibration damping level from `0.0f` (Off) up to `2.0f` (200% Extreme Off-Road / Whoops):
     * - `0.00..0.35`: Light
     * - `0.36..0.75`: Motorcycle Street
     * - `0.76..1.15`: Rough Pavement / V-Twin
     * - `1.16..1.60`: Motorcycle Off-Road / Gravel
     * - `1.61..2.00`: Extreme Off-Road / Single-Track & Whoops
     */
    val vibrationDamping: Float = 0.0f,
    /** Automatically cancel & pause gesture recognition during violent IMU gyro/shock events. */
    val violentMotionAutoPauseEnabled: Boolean = true,
    /** Gyroscope rotational velocity cutoff (deg/s) that triggers auto-pause (`60..360 deg/s`). */
    val violentGyroThresholdDegPerSec: Float = DEFAULT_VIOLENT_GYRO_DEG_S,
    /** Linear shock acceleration cutoff (G) that triggers auto-pause (`0.6..3.5 G`). */
    val violentShockThresholdG: Float = DEFAULT_VIOLENT_SHOCK_G,
    /** Seconds of calm IMU motion required before gestures auto-resume (`0.5..10.0s`). */
    val violentMotionResumeDelaySec: Float = DEFAULT_VIOLENT_RESUME_SEC
) {
    val clampedDamping: Float
        get() = vibrationDamping.coerceIn(0f, MAX_VIBRATION_DAMPING)

    val clampedGyroThresholdDegS: Float
        get() = violentGyroThresholdDegPerSec.coerceIn(MIN_VIOLENT_GYRO_DEG_S, MAX_VIOLENT_GYRO_DEG_S)

    val clampedShockThresholdG: Float
        get() = violentShockThresholdG.coerceIn(MIN_VIOLENT_SHOCK_G, MAX_VIOLENT_SHOCK_G)

    val clampedResumeDelaySec: Float
        get() = violentMotionResumeDelaySec.coerceIn(MIN_VIOLENT_RESUME_SEC, MAX_VIOLENT_RESUME_SEC)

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

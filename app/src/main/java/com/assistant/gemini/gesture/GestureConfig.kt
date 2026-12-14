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
 * and optical-flow gesture classifiers.
 */
data class RidingGestureProfile(
    val helmetMode: Boolean = false,
    val glovesMode: Boolean = false,
    /** 0.0f = Off, 1.0f = Maximum motorcycle handlebar vibration damping. */
    val vibrationDamping: Float = 0.0f
) {
    val clampedDamping: Float
        get() = vibrationDamping.coerceIn(0f, 1f)
}

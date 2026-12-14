package com.assistant.gemini.sos

import kotlinx.serialization.Serializable

/**
 * Alarm sound choices for the escalating Crash / Violent-Shock SOS alert screen.
 * Supports built-in synthesized loud sirens/horns, device default alarm ringtone, and
 * user-supplied custom audio files (MP3 / WAV / OGG).
 */
@Serializable
enum class SosAlarmSound(val label: String, val shortLabel: String) {
    SIREN_SWEEP("Emergency Siren Sweep (Built-in)", "Siren Sweep"),
    RAPID_STROBE_BEEP("High-Pitch Rapid Strobe Beep", "Rapid Beep"),
    EMERGENCY_HORN("Dual-Tone Emergency Horn", "Air Horn"),
    SYSTEM_ALARM("Device Default Alarm Sound", "System Alarm"),
    CUSTOM_AUDIO("Custom User Audio (MP3 / WAV)", "Custom MP3")
}

/**
 * Configuration for Motorcycle Crash / Violent-Shock SOS Detection & Alerting.
 */
@Serializable
data class CrashSosConfig(
    val enabled: Boolean = false,
    /** Single-impact linear shock threshold (G) considered a possible crash (`2.0..8.0 G`). */
    val impactShockThresholdG: Float = DEFAULT_IMPACT_SHOCK_G,
    /** Single-impact rotational velocity threshold (`deg/s`) considered a possible crash (`160..600 deg/s`). */
    val impactGyroThresholdDegS: Float = DEFAULT_IMPACT_GYRO_DEG_S,
    /** Seconds of complete stillness (and optional silence) after impact before triggering SOS (`4..30s`). */
    val stillnessDurationSec: Int = DEFAULT_STILLNESS_SEC,
    /** Require ambient silence in addition to stillness (gracefully bypassed if mic is unavailable/busy). */
    val requireSilence: Boolean = false,
    /** Adjustable SOS countdown duration (`15..120s`) during which the flashing red screen & alarm escalate. */
    val countdownDurationSec: Int = DEFAULT_COUNTDOWN_SEC,
    val alarmSound: SosAlarmSound = SosAlarmSound.SIREN_SWEEP,
    /** Absolute path in app-private storage to an imported user MP3/WAV/OGG file. */
    val customAlarmPath: String = "",
    val customAlarmLabel: String = "",
    val emergencyPhoneNumber: String = "",
    val emergencyTelegramContact: String = "",
    val emergencyTaskerTask: String = "",
    val customSosMessage: String = DEFAULT_SOS_MESSAGE
) {
    val clampedShockG: Float get() = impactShockThresholdG.coerceIn(MIN_IMPACT_SHOCK_G, MAX_IMPACT_SHOCK_G)
    val clampedGyroDegS: Float get() = impactGyroThresholdDegS.coerceIn(MIN_IMPACT_GYRO_DEG_S, MAX_IMPACT_GYRO_DEG_S)
    val clampedStillnessSec: Int get() = stillnessDurationSec.coerceIn(MIN_STILLNESS_SEC, MAX_STILLNESS_SEC)
    val clampedCountdownSec: Int get() = countdownDurationSec.coerceIn(MIN_COUNTDOWN_SEC, MAX_COUNTDOWN_SEC)

    companion object {
        const val MIN_IMPACT_SHOCK_G = 2.0f
        const val MAX_IMPACT_SHOCK_G = 8.0f
        const val DEFAULT_IMPACT_SHOCK_G = 3.2f

        const val MIN_IMPACT_GYRO_DEG_S = 160f
        const val MAX_IMPACT_GYRO_DEG_S = 600f
        const val DEFAULT_IMPACT_GYRO_DEG_S = 260f

        const val MIN_STILLNESS_SEC = 4
        const val MAX_STILLNESS_SEC = 30
        const val DEFAULT_STILLNESS_SEC = 8

        const val MIN_COUNTDOWN_SEC = 15
        const val MAX_COUNTDOWN_SEC = 120
        const val DEFAULT_COUNTDOWN_SEC = 30

        val COUNTDOWN_PRESETS_SEC = listOf(15, 20, 30, 45, 60, 90, 120)
        val STILLNESS_PRESETS_SEC = listOf(5, 8, 10, 15, 20)

        const val DEFAULT_SOS_MESSAGE =
            "EMERGENCY SOS: Possible motorcycle crash detected and rider did not respond. Please check on me immediately."
    }
}

data class CrashSosTriggerEvent(
    val peakShockG: Float,
    val peakGyroDegS: Float,
    val stillnessDurationSec: Float,
    val impactCount: Int,
    val sourceLabel: String,
    val timestampMs: Long,
    val isTestDrill: Boolean = false
)

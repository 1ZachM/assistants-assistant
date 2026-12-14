package com.assistant.gemini.sos

import com.assistant.gemini.gesture.MeasurementStatus
import java.util.Locale

enum class CrashSosPhase {
    IDLE,
    IMPACT_WAITING_STILLNESS,
    SOS_TRIGGERED
}

data class CrashSosEvaluation(
    val phase: CrashSosPhase = CrashSosPhase.IDLE,
    val justTriggeredSos: Boolean = false,
    val triggerEvent: CrashSosTriggerEvent? = null,
    val peakShockG: Float = 0f,
    val peakGyroDegS: Float = 0f,
    val stillnessProgressSec: Float = 0f,
    val requiredStillnessSec: Int = CrashSosConfig.DEFAULT_STILLNESS_SEC,
    val statusDetail: String = "Armed"
)

/**
 * Pure, unit-testable **Crash / Violent-Shock + Stillness & Silence SOS Detector**.
 *
 * Detection logic:
 * 1. Ignores `MISSING`, `STALE`, or `INVALID` measurements so bad or spoofed telemetry can never
 *    cause false emergencies.
 * 2. Arms impact monitoring upon either:
 *    - A single severe violent shock (`shockG >= config.clampedShockG`) or rotational snap
 *      (`gyroDegPerSec >= config.clampedGyroDegS`), OR
 *    - A rapid sequence of violent hits (`>= 3` hard impacts >= 75% of threshold within `2.5s`,
 *      e.g. tumbling/sliding).
 * 3. Following the impact, monitors for **complete stillness** (`gyro <= 12°/s` AND `shock <= 0.22G`)
 *    and optional **silence** (`ambientDb == null || ambientDb <= 58 dB` when `requireSilence` is on).
 * 4. If the rider rides away normally (sustained non-still motion for >= 2.0s or window timeout),
 *    automatically resets back to [CrashSosPhase.IDLE] with zero false alarms.
 * 5. Once uninterrupted stillness holds for `config.clampedStillnessSec`, emits
 *    [CrashSosEvaluation.justTriggeredSos] with full impact telemetry!
 */
class CrashSosDetector {

    private var phase: CrashSosPhase = CrashSosPhase.IDLE
    private var peakShockG: Float = 0f
    private var peakGyroDegS: Float = 0f
    private var impactStartMs: Long = 0L
    private var lastImpactMs: Long = 0L
    private var stillnessStartMs: Long? = null
    private var activeMotionStartMs: Long? = null
    private var cooldownUntilMs: Long = 0L

    // Bounded ring of recent hard-hit timestamps for multi-impact violent cluster detection
    private val recentHardHitsMs = LongArray(6)
    private var hardHitWriteIdx = 0
    private var hardHitCount = 0
    private var lastHardHitMs: Long = Long.MIN_VALUE

    fun reset() {
        phase = CrashSosPhase.IDLE
        peakShockG = 0f
        peakGyroDegS = 0f
        impactStartMs = 0L
        lastImpactMs = 0L
        stillnessStartMs = null
        activeMotionStartMs = null
        recentHardHitsMs.fill(0L)
        hardHitWriteIdx = 0
        hardHitCount = 0
        lastHardHitMs = Long.MIN_VALUE
    }

    /** Call after rider cancels or SOS finishes to avoid re-triggering on residual movement. */
    fun acknowledgeAndCooldown(nowMs: Long, cooldownMs: Long = 20_000L) {
        reset()
        cooldownUntilMs = nowMs + cooldownMs
    }

    fun evaluateSample(
        gyroDegPerSec: Float?,
        gyroStatus: MeasurementStatus,
        shockG: Float?,
        shockStatus: MeasurementStatus,
        timestampMs: Long,
        config: CrashSosConfig,
        sourceLabel: String = "Phone IMU",
        ambientDb: Float? = null
    ): CrashSosEvaluation {
        if (!config.enabled) {
            if (phase != CrashSosPhase.IDLE) reset()
            return CrashSosEvaluation(phase = CrashSosPhase.IDLE, statusDetail = "Disabled")
        }

        if (timestampMs < cooldownUntilMs) {
            return CrashSosEvaluation(phase = CrashSosPhase.IDLE, statusDetail = "Cooldown")
        }

        val hasValidGyro = gyroStatus == MeasurementStatus.VALID && gyroDegPerSec != null && gyroDegPerSec.isFinite() && gyroDegPerSec >= 0f
        val hasValidShock = shockStatus == MeasurementStatus.VALID && shockG != null && shockG.isFinite() && shockG >= 0f
        if (!hasValidGyro && !hasValidShock) {
            return CrashSosEvaluation(
                phase = phase,
                peakShockG = peakShockG,
                peakGyroDegS = peakGyroDegS,
                requiredStillnessSec = config.clampedStillnessSec,
                statusDetail = "Waiting for valid sensors"
            )
        }

        val g = if (hasValidGyro) gyroDegPerSec!! else 0f
        val s = if (hasValidShock) shockG!! else 0f

        val severeSingleImpact =
            (hasValidShock && s >= config.clampedShockG) ||
                (hasValidGyro && g >= config.clampedGyroDegS)

        val clusterHit =
            (hasValidShock && s >= config.clampedShockG * 0.75f) ||
                (hasValidGyro && g >= config.clampedGyroDegS * 0.75f)

        var multiImpactBurst = false
        if (clusterHit && (lastHardHitMs == Long.MIN_VALUE || timestampMs - lastHardHitMs >= 180L)) {
            lastHardHitMs = timestampMs
            recentHardHitsMs[hardHitWriteIdx] = timestampMs
            hardHitWriteIdx = (hardHitWriteIdx + 1) % recentHardHitsMs.size
            if (hardHitCount < recentHardHitsMs.size) hardHitCount++
            var hitsInWindow = 0
            for (i in 0 until hardHitCount) {
                if (timestampMs - recentHardHitsMs[i] <= MULTI_IMPACT_WINDOW_MS) {
                    hitsInWindow++
                }
            }
            if (hitsInWindow >= 3) {
                multiImpactBurst = true
            }
        }

        when (phase) {
            CrashSosPhase.IDLE -> {
                if (severeSingleImpact || multiImpactBurst) {
                    phase = CrashSosPhase.IMPACT_WAITING_STILLNESS
                    impactStartMs = timestampMs
                    lastImpactMs = timestampMs
                    peakShockG = s
                    peakGyroDegS = g
                    stillnessStartMs = null
                    activeMotionStartMs = null
                    return CrashSosEvaluation(
                        phase = phase,
                        peakShockG = peakShockG,
                        peakGyroDegS = peakGyroDegS,
                        stillnessProgressSec = 0f,
                        requiredStillnessSec = config.clampedStillnessSec,
                        statusDetail = String.format(
                            Locale.US,
                            "Impact detected (%.1fG / %.0f°/s) — checking for stillness...",
                            peakShockG,
                            peakGyroDegS
                        )
                    )
                }
                return CrashSosEvaluation(
                    phase = CrashSosPhase.IDLE,
                    requiredStillnessSec = config.clampedStillnessSec,
                    statusDetail = "Armed"
                )
            }

            CrashSosPhase.IMPACT_WAITING_STILLNESS -> {
                if (s > peakShockG) peakShockG = s
                if (g > peakGyroDegS) peakGyroDegS = g

                // Additional impacts during tumble extend the impact window cleanly
                if (severeSingleImpact || clusterHit) {
                    lastImpactMs = timestampMs
                    stillnessStartMs = null
                    activeMotionStartMs = null
                }

                // Check for complete stillness (only on valid channels) & optional silence
                val gyroStill = !hasValidGyro || g <= STILL_GYRO_MAX_DEG_S
                val shockStill = !hasValidShock || s <= STILL_SHOCK_MAX_G
                val silenceOk = !config.requireSilence || ambientDb == null || ambientDb <= SILENCE_MAX_DB
                val isStillAndQuiet = gyroStill && shockStill && silenceOk

                if (isStillAndQuiet) {
                    activeMotionStartMs = null
                    if (stillnessStartMs == null) {
                        stillnessStartMs = timestampMs
                    }
                    val stillMs = (timestampMs - stillnessStartMs!!).coerceAtLeast(0L)
                    val requiredMs = config.clampedStillnessSec * 1000L
                    if (stillMs >= requiredMs) {
                        phase = CrashSosPhase.SOS_TRIGGERED
                        val event = CrashSosTriggerEvent(
                            peakShockG = peakShockG,
                            peakGyroDegS = peakGyroDegS,
                            stillnessDurationSec = stillMs / 1000f,
                            impactCount = hardHitCount.coerceAtLeast(1),
                            sourceLabel = sourceLabel,
                            timestampMs = timestampMs
                        )
                        return CrashSosEvaluation(
                            phase = CrashSosPhase.SOS_TRIGGERED,
                            justTriggeredSos = true,
                            triggerEvent = event,
                            peakShockG = peakShockG,
                            peakGyroDegS = peakGyroDegS,
                            stillnessProgressSec = stillMs / 1000f,
                            requiredStillnessSec = config.clampedStillnessSec,
                            statusDetail = "SOS TRIGGERED"
                        )
                    }
                    return CrashSosEvaluation(
                        phase = phase,
                        peakShockG = peakShockG,
                        peakGyroDegS = peakGyroDegS,
                        stillnessProgressSec = stillMs / 1000f,
                        requiredStillnessSec = config.clampedStillnessSec,
                        statusDetail = String.format(
                            Locale.US,
                            "Stillness %.1f/%ds after %.1fG impact",
                            stillMs / 1000f,
                            config.clampedStillnessSec,
                            peakShockG
                        )
                    )
                } else {
                    stillnessStartMs = null
                    val ridingNormally = (hasValidGyro && g >= NORMAL_MOTION_GYRO_DEG_S) ||
                        (hasValidShock && s >= NORMAL_MOTION_SHOCK_G)
                    if (ridingNormally && !severeSingleImpact && !clusterHit) {
                        if (activeMotionStartMs == null) activeMotionStartMs = timestampMs
                        if (timestampMs - activeMotionStartMs!! >= RIDER_RECOVERED_MOTION_MS) {
                            reset()
                            return CrashSosEvaluation(
                                phase = CrashSosPhase.IDLE,
                                requiredStillnessSec = config.clampedStillnessSec,
                                statusDetail = "Rider active — cleared impact watch"
                            )
                        }
                    } else {
                        activeMotionStartMs = null
                    }

                    // If >20s have passed since the last impact without entering stillness, clear watch
                    if (timestampMs - lastImpactMs >= MAX_POST_IMPACT_WATCH_MS) {
                        reset()
                        return CrashSosEvaluation(
                            phase = CrashSosPhase.IDLE,
                            requiredStillnessSec = config.clampedStillnessSec,
                            statusDetail = "Armed"
                        )
                    }

                    return CrashSosEvaluation(
                        phase = phase,
                        peakShockG = peakShockG,
                        peakGyroDegS = peakGyroDegS,
                        stillnessProgressSec = 0f,
                        requiredStillnessSec = config.clampedStillnessSec,
                        statusDetail = "Monitoring post-impact motion..."
                    )
                }
            }

            CrashSosPhase.SOS_TRIGGERED -> {
                return CrashSosEvaluation(
                    phase = CrashSosPhase.SOS_TRIGGERED,
                    peakShockG = peakShockG,
                    peakGyroDegS = peakGyroDegS,
                    requiredStillnessSec = config.clampedStillnessSec,
                    statusDetail = "SOS Active"
                )
            }
        }
    }

    companion object {
        const val MULTI_IMPACT_WINDOW_MS = 2_500L
        const val STILL_GYRO_MAX_DEG_S = 12f
        const val STILL_SHOCK_MAX_G = 0.22f
        const val SILENCE_MAX_DB = 58f
        const val NORMAL_MOTION_GYRO_DEG_S = 24f
        const val NORMAL_MOTION_SHOCK_G = 0.42f
        const val RIDER_RECOVERED_MOTION_MS = 2_000L
        const val MAX_POST_IMPACT_WATCH_MS = 20_000L
    }
}

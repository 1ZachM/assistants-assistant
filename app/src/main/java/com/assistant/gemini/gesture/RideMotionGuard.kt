package com.assistant.gemini.gesture

import kotlin.math.roundToInt
import kotlin.math.sqrt

data class RideMotionGuardStatus(
    val isPaused: Boolean = false,
    val justEnteredPause: Boolean = false,
    val justResumed: Boolean = false,
    val remainingResumeSec: Float = 0f,
    val liveGyroDegPerSec: Float = 0f,
    val liveShockG: Float = 0f,
    val pauseReason: String = "",
    val pauseCount: Int = 0
)

/**
 * Pure, unit-testable IMU Gyroscope + Linear Acceleration guard that immediately cancels and
 * pauses gesture recognition during violent motorcycle off-road movements (handlebar slams,
 * ruts, whoops, wheelies, sudden jolts) and rapidly auto-resumes after calm motion persists for
 * `profile.clampedResumeDelaySec`.
 */
class RideMotionGuard {

    private var isCurrentlyPaused = false
    private var lastViolentMs: Long = Long.MIN_VALUE
    private var lastReason: String = ""
    private var totalPauses: Int = 0

    // Low-pass gravity vector fallback when hardware TYPE_LINEAR_ACCELERATION is unavailable
    private val gravity = FloatArray(3)
    private var gravityInitialized = false

    fun reset() {
        isCurrentlyPaused = false
        lastViolentMs = Long.MIN_VALUE
        lastReason = ""
        gravityInitialized = false
        gravity[0] = 0f
        gravity[1] = 0f
        gravity[2] = 0f
    }

    /**
     * Converts raw 3-axis gyroscope values (`rad/s`) to total angular speed in `deg/s`.
     */
    fun gyroRadPerSecToDegPerSec(gx: Float, gy: Float, gz: Float): Float {
        val magRad = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
        return (magRad * RAD_TO_DEG).coerceAtLeast(0f)
    }

    /**
     * Converts raw 3-axis linear acceleration (`m/s²`, gravity already removed) to G-force magnitude.
     */
    fun linearAccelMps2ToG(ax: Float, ay: Float, az: Float): Float {
        val mag = sqrt((ax * ax + ay * ay + az * az).toDouble()).toFloat()
        return (mag / GRAVITY_MPS2).coerceAtLeast(0f)
    }

    /**
     * High-pass gravity-removal fallback when only raw `TYPE_ACCELEROMETER` is present.
     */
    fun rawAccelMps2ToLinearG(ax: Float, ay: Float, az: Float): Float {
        if (!gravityInitialized) {
            gravity[0] = ax
            gravity[1] = ay
            gravity[2] = az
            gravityInitialized = true
            return 0f
        }
        val alpha = 0.85f
        gravity[0] = alpha * gravity[0] + (1f - alpha) * ax
        gravity[1] = alpha * gravity[1] + (1f - alpha) * ay
        gravity[2] = alpha * gravity[2] + (1f - alpha) * az
        val lx = ax - gravity[0]
        val ly = ay - gravity[1]
        val lz = az - gravity[2]
        return linearAccelMps2ToG(lx, ly, lz)
    }

    /**
     * Evaluates the latest IMU rotational speed (`deg/s`) and shock G-force against [profile].
     */
    fun evaluateSample(
        gyroDegPerSec: Float,
        shockG: Float,
        timestampMs: Long,
        profile: RidingGestureProfile
    ): RideMotionGuardStatus {
        val cleanGyro = gyroDegPerSec.coerceAtLeast(0f)
        val cleanShock = shockG.coerceAtLeast(0f)

        if (!profile.violentMotionAutoPauseEnabled) {
            val resumed = isCurrentlyPaused
            isCurrentlyPaused = false
            return RideMotionGuardStatus(
                isPaused = false,
                justResumed = resumed,
                liveGyroDegPerSec = cleanGyro,
                liveShockG = cleanShock,
                pauseCount = totalPauses
            )
        }

        val gyroCutoff = profile.clampedGyroThresholdDegS
        val shockCutoff = profile.clampedShockThresholdG
        val resumeDelayMs = (profile.clampedResumeDelaySec * 1000f).toLong().coerceAtLeast(500L)

        val gyroViolent = cleanGyro >= gyroCutoff
        val shockViolent = cleanShock >= shockCutoff

        if (gyroViolent || shockViolent) {
            val entered = !isCurrentlyPaused
            isCurrentlyPaused = true
            lastViolentMs = timestampMs
            if (entered) totalPauses++
            lastReason = when {
                gyroViolent && shockViolent -> "Violent gyro & impact"
                gyroViolent -> "Violent gyro (${cleanGyro.roundToInt()}°/s)"
                else -> String.format(java.util.Locale.US, "Hard impact (%.1fG)", cleanShock)
            }
            return RideMotionGuardStatus(
                isPaused = true,
                justEnteredPause = entered,
                remainingResumeSec = resumeDelayMs / 1000f,
                liveGyroDegPerSec = cleanGyro,
                liveShockG = cleanShock,
                pauseReason = lastReason,
                pauseCount = totalPauses
            )
        }

        if (isCurrentlyPaused) {
            val elapsedCalm = (timestampMs - lastViolentMs).coerceAtLeast(0L)
            if (elapsedCalm >= resumeDelayMs) {
                isCurrentlyPaused = false
                return RideMotionGuardStatus(
                    isPaused = false,
                    justResumed = true,
                    remainingResumeSec = 0f,
                    liveGyroDegPerSec = cleanGyro,
                    liveShockG = cleanShock,
                    pauseReason = "",
                    pauseCount = totalPauses
                )
            } else {
                val remainSec = ((resumeDelayMs - elapsedCalm).toFloat() / 1000f).coerceAtLeast(0.1f)
                return RideMotionGuardStatus(
                    isPaused = true,
                    remainingResumeSec = remainSec,
                    liveGyroDegPerSec = cleanGyro,
                    liveShockG = cleanShock,
                    pauseReason = lastReason,
                    pauseCount = totalPauses
                )
            }
        }

        return RideMotionGuardStatus(
            isPaused = false,
            liveGyroDegPerSec = cleanGyro,
            liveShockG = cleanShock,
            pauseCount = totalPauses
        )
    }

    companion object {
        const val GRAVITY_MPS2 = 9.80665f
        const val RAD_TO_DEG = 57.29578f
    }
}

data class OffRoadCalibrationRecommendation(
    val terrainLabel: String,
    val sampleCount: Int,
    val durationSec: Float,
    val p50GyroDegS: Float,
    val p90GyroDegS: Float,
    val maxGyroDegS: Float,
    val p50ShockG: Float,
    val p90ShockG: Float,
    val maxShockG: Float,
    val violentBurstCount: Int,
    val recommendedDamping: Float,
    val recommendedGyroThresholdDegS: Float,
    val recommendedShockThresholdG: Float,
    val recommendedResumeDelaySec: Float,
    val summaryText: String
)

/**
 * Pure, unit-testable Off-Road Vibration & Gyro Learning Engine.
 *
 * Collects live gyroscope (`deg/s`) and shock (`G`) telemetry while riding, computes percentile
 * vibration energy and violent-burst density, and calculates tailored Off-Road Damping (0–200%),
 * Violent Gyro/Shock Pause cutoffs, and Auto-Resume Quiet Delay for the user's specific bike,
 * handlebar mount, and terrain.
 */
class OffRoadRideCalibrator {

    private val gyroSamples = mutableListOf<Float>()
    private val shockSamples = mutableListOf<Float>()
    private var firstSampleMs: Long? = null
    private var lastSampleMs: Long = 0L
    private var violentBursts = 0
    private var lastBurstMs: Long = Long.MIN_VALUE

    fun reset() {
        gyroSamples.clear()
        shockSamples.clear()
        firstSampleMs = null
        lastSampleMs = 0L
        violentBursts = 0
        lastBurstMs = Long.MIN_VALUE
    }

    fun recordSample(gyroDegPerSec: Float, shockG: Float, timestampMs: Long) {
        val g = gyroDegPerSec.coerceAtLeast(0f)
        val s = shockG.coerceAtLeast(0f)
        if (firstSampleMs == null) firstSampleMs = timestampMs
        lastSampleMs = timestampMs
        gyroSamples += g
        shockSamples += s

        // Count distinct rough-terrain bursts separated by at least 600ms
        if ((g >= 110f || s >= 1.25f) && (lastBurstMs == Long.MIN_VALUE || timestampMs - lastBurstMs >= 600L)) {
            violentBursts++
            lastBurstMs = timestampMs
        }
    }

    fun sampleCount(): Int = gyroSamples.size

    fun calculateRecommendation(): OffRoadCalibrationRecommendation {
        if (gyroSamples.isEmpty()) {
            return OffRoadCalibrationRecommendation(
                terrainLabel = "No IMU data captured",
                sampleCount = 0,
                durationSec = 0f,
                p50GyroDegS = 0f,
                p90GyroDegS = 0f,
                maxGyroDegS = 0f,
                p50ShockG = 0f,
                p90ShockG = 0f,
                maxShockG = 0f,
                violentBurstCount = 0,
                recommendedDamping = 1.40f,
                recommendedGyroThresholdDegS = 130f,
                recommendedShockThresholdG = 1.4f,
                recommendedResumeDelaySec = 2.0f,
                summaryText = "No motion samples recorded — applied default Motorcycle Off-Road baseline (140% damping)."
            )
        }

        val sortedGyro = gyroSamples.sorted()
        val sortedShock = shockSamples.sorted()
        val p50Gyro = percentile(sortedGyro, 0.50f)
        val p90Gyro = percentile(sortedGyro, 0.90f)
        val p98Gyro = percentile(sortedGyro, 0.98f)
        val maxGyro = sortedGyro.last()

        val p50Shock = percentile(sortedShock, 0.50f)
        val p90Shock = percentile(sortedShock, 0.90f)
        val p98Shock = percentile(sortedShock, 0.98f)
        val maxShock = sortedShock.last()

        val durationSec = (((lastSampleMs - (firstSampleMs ?: lastSampleMs)).coerceAtLeast(1000L)) / 1000f)

        // Normalized roughness score across sustained (p90) + violent peaks (p98)
        val gyroScore = (p90Gyro / 95f) * 0.65f + (p98Gyro / 180f) * 0.35f
        val shockScore = (p90Shock / 0.95f) * 0.65f + (p98Shock / 2.0f) * 0.35f
        val combinedRoughness = maxOf(gyroScore, shockScore)

        // Map combined roughness cleanly onto 0.0..2.0 damping scale (rounded to nearest 0.05)
        val rawDamping = when {
            combinedRoughness <= 0.20f -> 0.25f
            combinedRoughness <= 0.55f -> 0.40f + (combinedRoughness - 0.20f) * 1.0f // 40%..75% Street
            combinedRoughness <= 0.95f -> 0.75f + (combinedRoughness - 0.55f) * 1.15f // 75%..120% Rough V-Twin
            combinedRoughness <= 1.45f -> 1.20f + (combinedRoughness - 0.95f) * 0.95f // 120%..168% Off-Road
            else -> 1.68f + ((combinedRoughness - 1.45f) * 0.55f).coerceAtMost(0.32f) // 168%..200% Extreme Off-Road
        }
        val recDamping = ((rawDamping.coerceIn(0.20f, RidingGestureProfile.MAX_VIBRATION_DAMPING) * 20f).roundToInt() / 20f)

        // Violent gyro cutoff: sit safely above normal cruising chatter (p90) so normal rides keep
        // working, while violent off-road hits (> ~p95/p98) trigger instant auto-cancel!
        val rawGyroCutoff = maxOf(p90Gyro * 1.45f, minOf(p98Gyro * 0.92f, 220f)).coerceIn(85f, 260f)
        val recGyroCutoff = ((rawGyroCutoff / 5f).roundToInt() * 5f).coerceIn(
            RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S,
            RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S
        )

        val rawShockCutoff = maxOf(p90Shock * 1.40f, minOf(p98Shock * 0.92f, 2.4f)).coerceIn(0.9f, 2.8f)
        val recShockCutoff = ((rawShockCutoff * 10f).roundToInt() / 10f).coerceIn(
            RidingGestureProfile.MIN_VIOLENT_SHOCK_G,
            RidingGestureProfile.MAX_VIOLENT_SHOCK_G
        )

        val burstsPer10s = (violentBursts / durationSec) * 10f
        val recResumeSec = when {
            burstsPer10s >= 4.0f || recDamping >= 1.60f -> 2.5f
            burstsPer10s >= 2.0f || recDamping >= 1.15f -> 2.0f
            recDamping >= 0.75f -> 1.5f
            else -> 1.0f
        }

        val terrainLabel = when {
            recDamping >= 1.60f -> "Extreme Off-Road / Single-Track"
            recDamping >= 1.15f -> "Motorcycle Off-Road / Gravel"
            recDamping >= 0.75f -> "Rough Pavement / Heavy V-Twin"
            recDamping >= 0.40f -> "Motorcycle Street / Highway"
            else -> "Smooth Pavement"
        }

        val dampingPct = (recDamping * 100f).roundToInt()
        val summary = String.format(
            java.util.Locale.US,
            "%s (%.0fs · typical %.0f°/s / %.2fG · peaks %.0f°/s / %.1fG) → Damping %d%%, Auto-Pause >%.0f°/s or %.1fG, Resume %.1fs",
            terrainLabel,
            durationSec,
            p50Gyro,
            p50Shock,
            maxGyro,
            maxShock,
            dampingPct,
            recGyroCutoff,
            recShockCutoff,
            recResumeSec
        )

        return OffRoadCalibrationRecommendation(
            terrainLabel = terrainLabel,
            sampleCount = gyroSamples.size,
            durationSec = durationSec,
            p50GyroDegS = p50Gyro,
            p90GyroDegS = p90Gyro,
            maxGyroDegS = maxGyro,
            p50ShockG = p50Shock,
            p90ShockG = p90Shock,
            maxShockG = maxShock,
            violentBurstCount = violentBursts,
            recommendedDamping = recDamping,
            recommendedGyroThresholdDegS = recGyroCutoff,
            recommendedShockThresholdG = recShockCutoff,
            recommendedResumeDelaySec = recResumeSec,
            summaryText = summary
        )
    }

    private fun percentile(sorted: List<Float>, p: Float): Float {
        if (sorted.isEmpty()) return 0f
        val idx = ((sorted.size - 1) * p.coerceIn(0f, 1f)).roundToInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}

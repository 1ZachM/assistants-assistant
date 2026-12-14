package com.assistant.gemini.gesture

import kotlin.math.abs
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
 * Pure, unit-testable **Violent-Motion Protection** engine (architecturally separated from
 * Vibration Damping).
 *
 * Immediately cancels and pauses gesture recognition during violent gyro/shock events (handlebar
 * slams, ruts, whoops, sudden jolts) and rapidly auto-resumes after calm motion persists for
 * `protection.clampedResumeDelaySec`.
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
     * Compatibility overload forwarding [profile.violentProtection] to [evaluateSample].
     */
    fun evaluateSample(
        gyroDegPerSec: Float,
        shockG: Float,
        timestampMs: Long,
        profile: RidingGestureProfile
    ): RideMotionGuardStatus = evaluateSample(
        gyroDegPerSec = gyroDegPerSec,
        shockG = shockG,
        timestampMs = timestampMs,
        protection = profile.violentProtection
    )

    /**
     * Evaluates the latest rotational speed (`deg/s`) and shock G-force strictly against the
     * separated [ViolentMotionProtectionConfig].
     */
    fun evaluateSample(
        gyroDegPerSec: Float,
        shockG: Float,
        timestampMs: Long,
        protection: ViolentMotionProtectionConfig
    ): RideMotionGuardStatus {
        val cleanGyro = gyroDegPerSec.coerceAtLeast(0f)
        val cleanShock = shockG.coerceAtLeast(0f)

        if (!protection.enabled) {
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

        val gyroCutoff = protection.clampedGyroThresholdDegS
        val shockCutoff = protection.clampedShockThresholdG
        val resumeDelayMs = (protection.clampedResumeDelaySec * 1000f).toLong().coerceAtLeast(500L)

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

/**
 * Constant-memory **O(1) Streaming Statistical Accumulator** combining Welford's online
 * mean/variance/RMS algorithm with a fixed-size linear histogram for accurate quantile estimation
 * (`p50`, `p90`, `p95`, `p98`) across arbitrarily long free-ride calibration sessions without ever
 * retaining raw per-sample lists in RAM.
 */
class StreamingQuantileStats(
    private val maxTrackedValue: Float,
    private val bucketCount: Int = 160
) {
    private val buckets = LongArray(bucketCount + 1) // final bucket tracks overflow >= maxTrackedValue
    private val bucketWidth: Float = maxTrackedValue / bucketCount.toFloat()

    var count: Long = 0L
        private set
    var min: Float = Float.POSITIVE_INFINITY
        private set
    var max: Float = 0f
        private set
    private var meanAcc: Double = 0.0
    private var m2Acc: Double = 0.0
    private var sumSquares: Double = 0.0

    fun reset() {
        buckets.fill(0L)
        count = 0L
        min = Float.POSITIVE_INFINITY
        max = 0f
        meanAcc = 0.0
        m2Acc = 0.0
        sumSquares = 0.0
    }

    fun add(rawValue: Float) {
        val v = rawValue.coerceAtLeast(0f)
        count++
        if (v < min) min = v
        if (v > max) max = v

        // Welford's numerically stable online mean & variance
        val d = v.toDouble()
        val delta = d - meanAcc
        meanAcc += delta / count.toDouble()
        val delta2 = d - meanAcc
        m2Acc += delta * delta2
        sumSquares += d * d

        val idx = if (v >= maxTrackedValue) {
            bucketCount
        } else {
            (v / bucketWidth).toInt().coerceIn(0, bucketCount - 1)
        }
        buckets[idx]++
    }

    val mean: Float
        get() = if (count == 0L) 0f else meanAcc.toFloat()

    val stdDev: Float
        get() = if (count < 2L) 0f else sqrt((m2Acc / (count - 1L).toDouble()).coerceAtLeast(0.0)).toFloat()

    val rms: Float
        get() = if (count == 0L) 0f else sqrt((sumSquares / count.toDouble()).coerceAtLeast(0.0)).toFloat()

    /**
     * Estimates the [p]-th quantile (`0.0..1.0`) in O(bucketCount) time using linear intra-bucket
     * interpolation, capped cleanly by the exact observed [max].
     */
    fun percentile(p: Float): Float {
        if (count == 0L) return 0f
        val clampedP = p.coerceIn(0f, 1f).toDouble()
        val targetRank = (clampedP * count.toDouble()).coerceAtLeast(1.0)
        var cumulative = 0L
        for (i in 0..bucketCount) {
            val c = buckets[i]
            if (c == 0L) continue
            val prevCum = cumulative
            cumulative += c
            if (cumulative.toDouble() >= targetRank) {
                if (i == bucketCount) {
                    // Interpolate between maxTrackedValue and exact observed max
                    val frac = ((targetRank - prevCum.toDouble()) / c.toDouble()).coerceIn(0.0, 1.0)
                    val span = (max - maxTrackedValue).coerceAtLeast(0f)
                    return (maxTrackedValue + span * frac.toFloat()).coerceAtMost(max)
                }
                val low = i * bucketWidth
                val frac = ((targetRank - prevCum.toDouble()) / c.toDouble()).coerceIn(0.0, 1.0)
                val est = low + bucketWidth * frac.toFloat()
                return est.coerceIn(min.coerceAtMost(max), max)
            }
        }
        return max
    }
}

data class TerrainClassificationSnapshot(
    val terrain: TerrainState = TerrainState.STATIONARY,
    val rawCandidateTerrain: TerrainState = TerrainState.STATIONARY,
    val assistantContext: RideAssistantContext = RideAssistantContext.STATIONARY,
    val windowP90GyroDegS: Float = 0f,
    val windowP90ShockG: Float = 0f,
    val chatterRateHz: Float = 0f,
    val sampleCountInWindow: Int = 0,
    val validGyroCountInWindow: Int = 0,
    val validShockCountInWindow: Int = 0,
    val isDegradedSensorData: Boolean = false
)

/**
 * Fixed-memory bounded rolling-window **Terrain Classifier** (`windowCapacity = 96` samples,
 * O(1) memory) with **asymmetric terrain hysteresis** (fast upshift to rougher terrain, steady
 * downshift to calmer terrain to prevent flicker) and explicit 4-state measurement semantics
 * (`VALID`, `MISSING`, `STALE`, `INVALID`) so missing sensors never masquerade as smooth riding.
 */
class TerrainClassifier(
    private val windowCapacity: Int = 96,
    private val upshiftHoldMs: Long = 800L,
    private val downshiftHoldMs: Long = 2_400L
) {

    private val gyroRing = FloatArray(windowCapacity) { Float.NaN }
    private val shockRing = FloatArray(windowCapacity) { Float.NaN }
    private val timeRing = LongArray(windowCapacity)
    private var writeIndex = 0
    private var filledCount = 0

    private var committedTerrain: TerrainState = TerrainState.STATIONARY
    private var hasInitialCommit: Boolean = false
    private var pendingCandidate: TerrainState? = null
    private var pendingSinceMs: Long = 0L

    fun reset() {
        gyroRing.fill(Float.NaN)
        shockRing.fill(Float.NaN)
        timeRing.fill(0L)
        writeIndex = 0
        filledCount = 0
        committedTerrain = TerrainState.STATIONARY
        hasInitialCommit = false
        pendingCandidate = null
        pendingSinceMs = 0L
    }

    /** Compatibility overload assuming both axes are VALID measurements. */
    fun recordAndClassify(
        gyroDegPerSec: Float,
        shockG: Float,
        timestampMs: Long,
        speedKph: Float? = null
    ): TerrainClassificationSnapshot = recordAndClassify(
        gyroDegPerSec = gyroDegPerSec,
        shockG = shockG,
        timestampMs = timestampMs,
        speedKph = speedKph,
        gyroStatus = if (gyroDegPerSec.isFinite() && gyroDegPerSec >= 0f) MeasurementStatus.VALID else MeasurementStatus.INVALID,
        shockStatus = if (shockG.isFinite() && shockG >= 0f) MeasurementStatus.VALID else MeasurementStatus.INVALID
    )

    fun recordAndClassify(
        gyroDegPerSec: Float?,
        shockG: Float?,
        timestampMs: Long,
        speedKph: Float? = null,
        gyroStatus: MeasurementStatus = MeasurementStatus.VALID,
        shockStatus: MeasurementStatus = MeasurementStatus.VALID
    ): TerrainClassificationSnapshot {
        val validGyro = if (gyroStatus == MeasurementStatus.VALID && gyroDegPerSec != null && gyroDegPerSec.isFinite() && gyroDegPerSec >= 0f) {
            gyroDegPerSec
        } else {
            Float.NaN
        }
        val validShock = if (shockStatus == MeasurementStatus.VALID && shockG != null && shockG.isFinite() && shockG >= 0f) {
            shockG
        } else {
            Float.NaN
        }

        // If BOTH motion axes are missing/stale/invalid, do NOT inject synthetic zeros into the
        // window — preserve last committed terrain and flag degraded sensor status!
        if (validGyro.isNaN() && validShock.isNaN()) {
            val fallbackTerrain = if (!hasInitialCommit && speedKph != null && speedKph >= 12f) {
                TerrainState.HIGHWAY_CRUISE
            } else {
                committedTerrain
            }
            return TerrainClassificationSnapshot(
                terrain = fallbackTerrain,
                rawCandidateTerrain = fallbackTerrain,
                assistantContext = deriveAssistantContext(fallbackTerrain, speedKph),
                sampleCountInWindow = filledCount,
                isDegradedSensorData = true
            )
        }

        gyroRing[writeIndex] = validGyro
        shockRing[writeIndex] = validShock
        timeRing[writeIndex] = timestampMs
        writeIndex = (writeIndex + 1) % windowCapacity
        if (filledCount < windowCapacity) filledCount++

        if (filledCount < 6) {
            val earlyTerrain = if (speedKph != null && speedKph >= 12f) TerrainState.HIGHWAY_CRUISE else TerrainState.STATIONARY
            return TerrainClassificationSnapshot(
                terrain = earlyTerrain,
                rawCandidateTerrain = earlyTerrain,
                assistantContext = deriveAssistantContext(earlyTerrain, speedKph),
                sampleCountInWindow = filledCount
            )
        }

        // Extract only genuinely VALID samples from the bounded ring buffer (<= 96 entries)
        val n = filledCount
        val gyros = FloatArray(n)
        val shocks = FloatArray(n)
        var gyroCount = 0
        var shockCount = 0
        var minTs = Long.MAX_VALUE
        var maxTs = Long.MIN_VALUE
        var highShockCount = 0
        var violentSpikeCount = 0
        var chatterTransitions = 0

        val startIdx = if (filledCount < windowCapacity) 0 else writeIndex
        var prevAboveChatter = false
        var hasPrevChatter = false
        for (i in 0 until n) {
            val idx = (startIdx + i) % windowCapacity
            val g = gyroRing[idx]
            val s = shockRing[idx]
            val ts = timeRing[idx]
            if (ts < minTs) minTs = ts
            if (ts > maxTs) maxTs = ts

            val gOk = !g.isNaN()
            val sOk = !s.isNaN()
            if (gOk) gyros[gyroCount++] = g
            if (sOk) {
                shocks[shockCount++] = s
                if (s >= 0.65f) highShockCount++
                val above = s >= 0.55f
                if (hasPrevChatter && above != prevAboveChatter) {
                    chatterTransitions++
                }
                prevAboveChatter = above
                hasPrevChatter = true
            }
            if ((gOk && g >= 145f) || (sOk && s >= 1.65f)) {
                violentSpikeCount++
            }
        }

        val p50Gyro = if (gyroCount > 0) {
            gyros.sort(0, gyroCount)
            gyros[((gyroCount - 1) * 0.50f).roundToInt()]
        } else {
            0f
        }
        val p90Gyro = if (gyroCount > 0) {
            gyros[((gyroCount - 1) * 0.90f).roundToInt()]
        } else {
            0f
        }
        val p90Shock = if (shockCount > 0) {
            shocks.sort(0, shockCount)
            shocks[((shockCount - 1) * 0.90f).roundToInt()]
        } else {
            0f
        }
        val maxShock = if (shockCount > 0) shocks[shockCount - 1] else 0f

        val windowSec = ((maxTs - minTs).coerceAtLeast(500L)) / 1000f
        val chatterRateHz = (chatterTransitions / 2f) / windowSec
        val validAnyCount = maxOf(gyroCount, shockCount, 1)
        val violentDensity = violentSpikeCount.toFloat() / validAnyCount.toFloat()
        val highShockDensity = if (shockCount > 0) highShockCount.toFloat() / shockCount.toFloat() else 0f

        val rawCandidate = classifyMetrics(
            p50Gyro = p50Gyro,
            p90Gyro = p90Gyro,
            p90Shock = p90Shock,
            maxShock = maxShock,
            chatterRateHz = chatterRateHz,
            highShockDensity = highShockDensity,
            violentDensity = violentDensity,
            speedKph = speedKph,
            hasGyro = gyroCount > 0,
            hasShock = shockCount > 0
        )

        val effectiveTerrain = applyHysteresis(rawCandidate, timestampMs)

        return TerrainClassificationSnapshot(
            terrain = effectiveTerrain,
            rawCandidateTerrain = rawCandidate,
            assistantContext = deriveAssistantContext(effectiveTerrain, speedKph),
            windowP90GyroDegS = p90Gyro,
            windowP90ShockG = p90Shock,
            chatterRateHz = chatterRateHz,
            sampleCountInWindow = n,
            validGyroCountInWindow = gyroCount,
            validShockCountInWindow = shockCount,
            isDegradedSensorData = gyroCount == 0 || shockCount == 0
        )
    }

    private fun applyHysteresis(candidate: TerrainState, timestampMs: Long): TerrainState {
        if (!hasInitialCommit) {
            committedTerrain = candidate
            hasInitialCommit = true
            pendingCandidate = null
            return committedTerrain
        }
        if (candidate == committedTerrain) {
            pendingCandidate = null
            return committedTerrain
        }
        if (pendingCandidate != candidate) {
            pendingCandidate = candidate
            pendingSinceMs = timestampMs
            return committedTerrain
        }
        val requiredHoldMs = if (candidate.roughnessRank > committedTerrain.roughnessRank) {
            upshiftHoldMs
        } else {
            downshiftHoldMs
        }
        if (timestampMs - pendingSinceMs >= requiredHoldMs) {
            committedTerrain = candidate
            pendingCandidate = null
        }
        return committedTerrain
    }

    companion object {
        fun classifyMetrics(
            p50Gyro: Float,
            p90Gyro: Float,
            p90Shock: Float,
            maxShock: Float,
            chatterRateHz: Float,
            highShockDensity: Float,
            violentDensity: Float,
            speedKph: Float? = null,
            hasGyro: Boolean = true,
            hasShock: Boolean = true
        ): TerrainState {
            // 1. Stationary check — only when available axes are genuinely quiet
            val gyroQuiet = !hasGyro || p90Gyro < 10f
            val shockQuiet = !hasShock || (p90Shock < 0.14f && maxShock < 0.30f)
            if ((hasGyro || hasShock) && gyroQuiet && shockQuiet && (speedKph == null || speedKph < 3f)) {
                return TerrainState.STATIONARY
            }

            // 2. Aggressive Single-Track: severe combined gyro + shock + frequent violent bursts
            if (
                (hasGyro && hasShock && p90Gyro >= 115f && p90Shock >= 1.25f) ||
                (hasShock && p90Shock >= 1.55f && violentDensity >= 0.12f) ||
                (hasGyro && p90Gyro >= 145f && violentDensity >= 0.15f)
            ) {
                return TerrainState.AGGRESSIVE_SINGLE_TRACK
            }

            // 3. Rough Trail: big rocks/ruts (high p90 shock or gyro, lower rhythmic frequency than washboard)
            if ((hasShock && p90Shock >= 1.00f) || (hasGyro && p90Gyro >= 90f) || (hasShock && maxShock >= 1.85f && violentDensity >= 0.05f)) {
                return TerrainState.ROUGH_TRAIL
            }

            // 4. Washboard: rhythmic high-frequency suspension chatter in the 0.60–1.05G band
            if (hasShock && chatterRateHz >= 1.8f && p90Shock >= 0.62f && highShockDensity >= 0.25f && (!hasGyro || p90Gyro < 95f)) {
                return TerrainState.WASHBOARD
            }

            // 5. Gravel Road: steady moderate chatter above highway smoothness
            if ((hasShock && p90Shock >= 0.42f) || (hasGyro && (p90Gyro >= 42f || p50Gyro >= 28f))) {
                return TerrainState.GRAVEL_ROAD
            }

            // 6. Highway / Street cruising
            return TerrainState.HIGHWAY_CRUISE
        }

        /**
         * Computes effective **Vibration Damping** when Terrain-Aware Adaptive Damping is active.
         * Strictly honors [manualProfileOverride]: when enabled, returns the rider's exact
         * configured baseline damping without automatic adjustment.
         */
        fun computeEffectiveDamping(
            dampingConfig: VibrationDampingConfig,
            terrain: TerrainState,
            manualProfileOverride: Boolean = false
        ): Float {
            val base = dampingConfig.clampedDamping
            if (manualProfileOverride || !dampingConfig.adaptiveTerrainEnabled) return base
            return when (terrain) {
                TerrainState.STATIONARY -> (base * 0.50f).coerceAtMost(0.45f)
                TerrainState.HIGHWAY_CRUISE -> base
                TerrainState.GRAVEL_ROAD,
                TerrainState.WASHBOARD,
                TerrainState.ROUGH_TRAIL,
                TerrainState.AGGRESSIVE_SINGLE_TRACK -> {
                    maxOf(
                        base + terrain.adaptiveDampingBoost,
                        terrain.minimumSuggestedDamping
                    ).coerceIn(0f, RidingGestureProfile.MAX_VIBRATION_DAMPING)
                }
            }
        }

        /**
         * Matches live terrain & mount location against saved [VehicleRidingProfile] entries
         * so the motorcycle can automatically suggest or select a matching learned profile when
         * `autoMatchProfileEnabled && !manualProfileOverride`.
         */
        fun matchBestVehicleProfile(
            terrain: TerrainState,
            mountLocation: PhoneMountLocation,
            profiles: List<VehicleRidingProfile>
        ): VehicleRidingProfile? {
            if (profiles.isEmpty() || terrain == TerrainState.STATIONARY) return null
            // Prefer exact terrain + mount match, then exact terrain match
            val exactBoth = profiles.firstOrNull {
                it.preferredTerrain == terrain && it.mountLocation == mountLocation
            }
            if (exactBoth != null) return exactBoth
            val exactTerrain = profiles.firstOrNull { it.preferredTerrain == terrain }
            if (exactTerrain != null) return exactTerrain
            // Fallback: closest terrain rank within +/-1 on matching mount
            return profiles
                .filter { it.preferredTerrain != null && it.mountLocation == mountLocation }
                .minByOrNull { abs(it.preferredTerrain!!.roughnessRank - terrain.roughnessRank) }
                ?.takeIf { abs(it.preferredTerrain!!.roughnessRank - terrain.roughnessRank) <= 1 }
        }

        /**
         * Derives high-level [RideAssistantContext] (`STATIONARY`, `CRUISING`, `ROUGH_TERRAIN`)
         * for context-sensitive assistant verbosity & eyes-free interaction adaptation.
         */
        fun deriveAssistantContext(
            terrain: TerrainState,
            speedKph: Float? = null
        ): RideAssistantContext {
            if (terrain == TerrainState.WASHBOARD ||
                terrain == TerrainState.ROUGH_TRAIL ||
                terrain == TerrainState.AGGRESSIVE_SINGLE_TRACK
            ) {
                return RideAssistantContext.ROUGH_TERRAIN
            }
            if (speedKph != null) {
                if (speedKph < 4f && terrain == TerrainState.STATIONARY) {
                    return RideAssistantContext.STATIONARY
                }
                if (speedKph >= 12f) {
                    return RideAssistantContext.CRUISING
                }
            }
            return when (terrain) {
                TerrainState.STATIONARY -> RideAssistantContext.STATIONARY
                TerrainState.HIGHWAY_CRUISE,
                TerrainState.GRAVEL_ROAD -> RideAssistantContext.CRUISING
                TerrainState.WASHBOARD,
                TerrainState.ROUGH_TRAIL,
                TerrainState.AGGRESSIVE_SINGLE_TRACK -> RideAssistantContext.ROUGH_TERRAIN
            }
        }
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
    val summaryText: String,
    val detectedTerrain: TerrainState = TerrainState.HIGHWAY_CRUISE,
    val rmsGyroDegS: Float = 0f,
    val rmsShockG: Float = 0f,
    val quality: CalibrationQuality = CalibrationQuality.GOOD,
    val qualityReason: String = "",
    val validGyroSamples: Int = sampleCount,
    val validShockSamples: Int = sampleCount,
    val missingOrStaleSamples: Int = 0,
    val invalidSamples: Int = 0,
    val mountLocation: PhoneMountLocation = PhoneMountLocation.OTHER,
    val recommendedDampingConfig: VibrationDampingConfig = VibrationDampingConfig(
        dampingLevel = recommendedDamping,
        helmetMode = true,
        glovesMode = true
    ),
    val recommendedProtectionConfig: ViolentMotionProtectionConfig = ViolentMotionProtectionConfig(
        enabled = true,
        gyroCutoffDegPerSec = recommendedGyroThresholdDegS,
        shockCutoffG = recommendedShockThresholdG,
        resumeDelaySec = recommendedResumeDelaySec
    )
) {
    fun toHistoryEntry(
        id: String,
        label: String,
        timestampMs: Long = System.currentTimeMillis()
    ): CalibrationHistoryEntry = CalibrationHistoryEntry(
        id = id,
        timestampMs = timestampMs,
        label = label.ifBlank { "${detectedTerrain.label} · ${mountLocation.shortLabel}" },
        mountLocation = mountLocation,
        detectedTerrain = detectedTerrain,
        quality = quality,
        qualityReason = qualityReason,
        durationSec = durationSec,
        sampleCount = sampleCount,
        validGyroSamples = validGyroSamples,
        validShockSamples = validShockSamples,
        rmsGyroDegS = rmsGyroDegS,
        rmsShockG = rmsShockG,
        p90GyroDegS = p90GyroDegS,
        p90ShockG = p90ShockG,
        maxGyroDegS = maxGyroDegS,
        maxShockG = maxShockG,
        recommendedDamping = recommendedDamping,
        recommendedGyroCutoffDegS = recommendedGyroThresholdDegS,
        recommendedShockCutoffG = recommendedShockThresholdG,
        recommendedResumeDelaySec = recommendedResumeDelaySec,
        summaryText = summaryText
    )
}

/**
 * Pure, unit-testable **Streaming O(1) Memory Off-Road Calibration Engine** with:
 * - Constant RAM via [StreamingQuantileStats]
 * - Explicit 4-state measurement validity (`VALID`, `MISSING`, `STALE`, `INVALID`) per axis so
 *   missing/stale sensors never dilute calibration into fake "smooth riding"
 * - Mount-specific harmonic scaling ([PhoneMountLocation.mountHarmonicFactor])
 * - Explicit [CalibrationQuality] grading (`EXCELLENT`, `GOOD`, `FAIR`, `INSUFFICIENT`)
 */
class OffRoadRideCalibrator {

    private val gyroStats = StreamingQuantileStats(maxTrackedValue = 400f, bucketCount = 160)
    private val shockStats = StreamingQuantileStats(maxTrackedValue = 5.0f, bucketCount = 125)
    private var totalObservations: Long = 0L
    private var missingOrStaleCount: Long = 0L
    private var invalidCount: Long = 0L
    private var firstSampleMs: Long? = null
    private var lastSampleMs: Long = 0L
    private var violentBursts = 0
    private var lastBurstMs: Long = Long.MIN_VALUE
    private var highShockSamples = 0L
    private var violentSamples = 0L
    private var chatterTransitions = 0L
    private var prevAboveChatter = false
    private var hasPrevChatter = false

    fun reset() {
        gyroStats.reset()
        shockStats.reset()
        totalObservations = 0L
        missingOrStaleCount = 0L
        invalidCount = 0L
        firstSampleMs = null
        lastSampleMs = 0L
        violentBursts = 0
        lastBurstMs = Long.MIN_VALUE
        highShockSamples = 0L
        violentSamples = 0L
        chatterTransitions = 0L
        prevAboveChatter = false
        hasPrevChatter = false
    }

    /** Compatibility overload assuming both gyro and shock measurements are VALID. */
    fun recordSample(gyroDegPerSec: Float, shockG: Float, timestampMs: Long) {
        recordSample(
            gyroDegPerSec = gyroDegPerSec,
            shockG = shockG,
            timestampMs = timestampMs,
            gyroStatus = if (gyroDegPerSec.isFinite() && gyroDegPerSec >= 0f) MeasurementStatus.VALID else MeasurementStatus.INVALID,
            shockStatus = if (shockG.isFinite() && shockG >= 0f) MeasurementStatus.VALID else MeasurementStatus.INVALID
        )
    }

    fun recordSample(
        gyroDegPerSec: Float?,
        shockG: Float?,
        timestampMs: Long,
        gyroStatus: MeasurementStatus,
        shockStatus: MeasurementStatus
    ) {
        totalObservations++

        val validG = if (gyroStatus == MeasurementStatus.VALID && gyroDegPerSec != null && gyroDegPerSec.isFinite() && gyroDegPerSec >= 0f) {
            gyroDegPerSec
        } else {
            null
        }
        val validS = if (shockStatus == MeasurementStatus.VALID && shockG != null && shockG.isFinite() && shockG >= 0f) {
            shockG
        } else {
            null
        }

        if (gyroStatus == MeasurementStatus.INVALID || shockStatus == MeasurementStatus.INVALID) {
            invalidCount++
        }
        if (gyroStatus == MeasurementStatus.MISSING || gyroStatus == MeasurementStatus.STALE ||
            shockStatus == MeasurementStatus.MISSING || shockStatus == MeasurementStatus.STALE
        ) {
            missingOrStaleCount++
        }

        // Ignore observations where neither sensor axis produced a valid measurement
        if (validG == null && validS == null) return

        if (firstSampleMs == null) firstSampleMs = timestampMs
        lastSampleMs = timestampMs

        if (validG != null) {
            gyroStats.add(validG)
        }
        if (validS != null) {
            shockStats.add(validS)
            if (validS >= 0.65f) highShockSamples++
            val above = validS >= 0.55f
            if (hasPrevChatter && above != prevAboveChatter) {
                chatterTransitions++
            }
            prevAboveChatter = above
            hasPrevChatter = true
        }

        if ((validG != null && validG >= 145f) || (validS != null && validS >= 1.65f)) {
            violentSamples++
        }

        // Count distinct rough-terrain bursts separated by at least 600ms
        val isBurst = (validG != null && validG >= 110f) || (validS != null && validS >= 1.25f)
        if (isBurst && (lastBurstMs == Long.MIN_VALUE || timestampMs - lastBurstMs >= 600L)) {
            violentBursts++
            lastBurstMs = timestampMs
        }
    }

    fun sampleCount(): Int = maxOf(gyroStats.count, shockStats.count).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    fun validGyroCount(): Int = gyroStats.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    fun validShockCount(): Int = shockStats.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    fun totalSamplesProcessed(): Long = maxOf(gyroStats.count, shockStats.count)

    fun calculateRecommendation(
        mountLocation: PhoneMountLocation = PhoneMountLocation.OTHER
    ): OffRoadCalibrationRecommendation {
        val hasGyro = gyroStats.count > 0L
        val hasShock = shockStats.count > 0L
        val validSamples = sampleCount()

        if (!hasGyro && !hasShock) {
            return OffRoadCalibrationRecommendation(
                terrainLabel = "No valid IMU data captured",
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
                summaryText = "Insufficient calibration — no valid gyro or shock readings captured (missing/stale/invalid sensors).",
                detectedTerrain = TerrainState.ROUGH_TRAIL,
                quality = CalibrationQuality.INSUFFICIENT,
                qualityReason = "No valid sensor samples captured (missing/stale/invalid).",
                validGyroSamples = 0,
                validShockSamples = 0,
                missingOrStaleSamples = missingOrStaleCount.toInt(),
                invalidSamples = invalidCount.toInt(),
                mountLocation = mountLocation
            )
        }

        val p50Gyro = if (hasGyro) gyroStats.percentile(0.50f) else 0f
        val p90Gyro = if (hasGyro) gyroStats.percentile(0.90f) else 0f
        val p98Gyro = if (hasGyro) gyroStats.percentile(0.98f) else 0f
        val maxGyro = if (hasGyro) gyroStats.max else 0f
        val rmsGyro = if (hasGyro) gyroStats.rms else 0f

        val p50Shock = if (hasShock) shockStats.percentile(0.50f) else 0f
        val p90Shock = if (hasShock) shockStats.percentile(0.90f) else 0f
        val p98Shock = if (hasShock) shockStats.percentile(0.98f) else 0f
        val maxShock = if (hasShock) shockStats.max else 0f
        val rmsShock = if (hasShock) shockStats.rms else 0f

        val durationSec = (((lastSampleMs - (firstSampleMs ?: lastSampleMs)).coerceAtLeast(1000L)) / 1000f)
        val chatterRateHz = if (hasShock) (chatterTransitions / 2f) / durationSec else 0f
        val highShockDensity = if (hasShock) highShockSamples.toFloat() / shockStats.count.toFloat() else 0f
        val violentDensity = violentSamples.toFloat() / maxOf(gyroStats.count, shockStats.count, 1L).toFloat()

        val detectedTerrain = TerrainClassifier.classifyMetrics(
            p50Gyro = p50Gyro,
            p90Gyro = p90Gyro,
            p90Shock = p90Shock,
            maxShock = maxShock,
            chatterRateHz = chatterRateHz,
            highShockDensity = highShockDensity,
            violentDensity = violentDensity,
            hasGyro = hasGyro,
            hasShock = hasShock
        )

        // Normalized roughness score using ONLY available valid sensor axes + mount-specific harmonic bias
        val gyroScore = if (hasGyro) (p90Gyro / 95f) * 0.65f + (p98Gyro / 180f) * 0.35f else 0f
        val shockScore = if (hasShock) (p90Shock / 0.95f) * 0.65f + (p98Shock / 2.0f) * 0.35f else 0f
        val combinedRoughness = maxOf(gyroScore, shockScore) * mountLocation.mountHarmonicFactor

        // Map combined roughness cleanly onto 0.0..2.0 damping scale (rounded to nearest 0.05)
        val rawDamping = when {
            combinedRoughness <= 0.20f -> 0.25f
            combinedRoughness <= 0.55f -> 0.40f + (combinedRoughness - 0.20f) * 1.0f
            combinedRoughness <= 0.95f -> 0.75f + (combinedRoughness - 0.55f) * 1.15f
            combinedRoughness <= 1.45f -> 1.20f + (combinedRoughness - 0.95f) * 0.95f
            else -> 1.68f + ((combinedRoughness - 1.45f) * 0.55f).coerceAtMost(0.32f)
        }
        val recDamping = ((rawDamping.coerceIn(0.20f, RidingGestureProfile.MAX_VIBRATION_DAMPING) * 20f).roundToInt() / 20f)

        // Violent cutoffs: if an axis was missing, keep sensible terrain baseline instead of dropping to min
        val recGyroCutoff = if (hasGyro) {
            val rawGyroCutoff = maxOf(p90Gyro * 1.45f, minOf(p98Gyro * 0.92f, 220f)).coerceIn(85f, 260f)
            ((rawGyroCutoff / 5f).roundToInt() * 5f).coerceIn(
                RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S,
                RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S
            )
        } else {
            RidingGestureProfile.DEFAULT_VIOLENT_GYRO_DEG_S
        }

        val recShockCutoff = if (hasShock) {
            val rawShockCutoff = maxOf(p90Shock * 1.40f, minOf(p98Shock * 0.92f, 2.4f)).coerceIn(0.9f, 2.8f)
            ((rawShockCutoff * 10f).roundToInt() / 10f).coerceIn(
                RidingGestureProfile.MIN_VIOLENT_SHOCK_G,
                RidingGestureProfile.MAX_VIOLENT_SHOCK_G
            )
        } else {
            RidingGestureProfile.DEFAULT_VIOLENT_SHOCK_G
        }

        val burstsPer10s = (violentBursts / durationSec) * 10f
        val recResumeSec = when {
            burstsPer10s >= 4.0f || recDamping >= 1.60f -> 2.5f
            burstsPer10s >= 2.0f || recDamping >= 1.15f -> 2.0f
            recDamping >= 0.75f -> 1.5f
            else -> 1.0f
        }

        // Calibration Quality Indicator
        val dualSensor = hasGyro && hasShock && gyroStats.count >= 15L && shockStats.count >= 15L
        val badRatio = if (totalObservations > 0L) invalidCount.toFloat() / totalObservations.toFloat() else 0f
        val (quality, qualityReason) = when {
            validSamples < 20 || durationSec < 4.5f -> CalibrationQuality.INSUFFICIENT to
                "Too few samples ($validSamples over ${durationSec.roundToInt()}s — ride at least 15s for reliable results)"
            !dualSensor -> CalibrationQuality.FAIR to
                if (!hasGyro) "Single-sensor calibration (Gyroscope missing — shock-only)"
                else "Single-sensor calibration (Accelerometer missing — gyro-only)"
            badRatio >= 0.25f -> CalibrationQuality.FAIR to
                "High invalid/corrupt sample rate (${(badRatio * 100f).roundToInt()}%)"
            durationSec >= 20f && validSamples >= 180 -> CalibrationQuality.EXCELLENT to
                "Dual-sensor (${gyroStats.count} gyro / ${shockStats.count} shock) · ${mountLocation.shortLabel}"
            else -> CalibrationQuality.GOOD to
                "Dual-sensor (${durationSec.roundToInt()}s) · ${mountLocation.shortLabel}"
        }

        val terrainLabel = when {
            recDamping >= 1.60f -> "Extreme Off-Road / ${detectedTerrain.label}"
            recDamping >= 1.15f -> "Motorcycle Off-Road / ${detectedTerrain.label}"
            recDamping >= 0.75f -> "Rough Pavement / ${detectedTerrain.label}"
            recDamping >= 0.40f -> "Motorcycle Street / ${detectedTerrain.label}"
            else -> detectedTerrain.label
        }

        val dampingPct = (recDamping * 100f).roundToInt()
        val summary = String.format(
            java.util.Locale.US,
            "[%s] %s · %s (%.0fs · RMS %.0f°/s / %.2fG · peaks %.0f°/s / %.1fG) → Damping %d%% | Protection >%.0f°/s or %.1fG (resume %.1fs)",
            quality.label,
            terrainLabel,
            mountLocation.shortLabel,
            durationSec,
            rmsGyro,
            rmsShock,
            maxGyro,
            maxShock,
            dampingPct,
            recGyroCutoff,
            recShockCutoff,
            recResumeSec
        )

        return OffRoadCalibrationRecommendation(
            terrainLabel = terrainLabel,
            sampleCount = validSamples,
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
            summaryText = summary,
            detectedTerrain = detectedTerrain,
            rmsGyroDegS = rmsGyro,
            rmsShockG = rmsShock,
            quality = quality,
            qualityReason = qualityReason,
            validGyroSamples = validGyroCount(),
            validShockSamples = validShockCount(),
            missingOrStaleSamples = missingOrStaleCount.toInt(),
            invalidSamples = invalidCount.toInt(),
            mountLocation = mountLocation,
            recommendedDampingConfig = VibrationDampingConfig(
                dampingLevel = recDamping,
                helmetMode = true,
                glovesMode = true,
                adaptiveTerrainEnabled = detectedTerrain != TerrainState.STATIONARY
            ),
            recommendedProtectionConfig = ViolentMotionProtectionConfig(
                enabled = true,
                gyroCutoffDegPerSec = recGyroCutoff,
                shockCutoffG = recShockCutoff,
                resumeDelaySec = recResumeSec
            )
        )
    }
}


package com.assistant.gemini.gesture

import kotlin.math.abs

/**
 * Pure, unit-testable temporal head-pose gesture classifier operating on ML Kit Face Detection
 * Euler angles (`yawDeg` = `headEulerAngleY`, `pitchDeg` = `headEulerAngleX`) PLUS an optional
 * Full-Face Motorcycle Helmet optical-flow fallback when a chin bar or dark tinted visor hides
 * facial landmarks from ML Kit.
 *
 * Detects:
 * - **Head Shake Side-to-Side** (`HEAD_SHAKE_NO`): Clear left↔right yaw oscillation → answers "No"
 * - **Head Nod Up-and-Down** (`HEAD_NOD_YES`): Clear up↕down pitch oscillation → answers "Yes"
 *
 * Motorcycle Vibration Damping (`ridingProfile.vibrationDamping` in `0..1`):
 * - 3-sample median pre-filter eliminates single-frame pothole / road-bump spikes.
 * - EMA low-pass smoothing removes high-frequency handlebar buzz.
 * - Scaled span, reversal step, and sustained sample count prevent false triggers on rough roads.
 */
class FaceHeadGestureClassifier(
    private val windowMs: Long = 1150L,
    private val cooldownMs: Long = 1800L,
    private val minYawSpanDeg: Float = 18f,
    private val minPitchSpanDeg: Float = 14f,
    sensitivity: Float = 1.0f
) {
    @Volatile
    var sensitivity: Float = sensitivity.coerceIn(0.25f, 2.0f)
        set(value) {
            field = value.coerceIn(0.25f, 2.0f)
        }

    @Volatile
    var ridingProfile: RidingGestureProfile = RidingGestureProfile()

    private data class PoseSample(
        val timestampMs: Long,
        val yawDeg: Float,
        val pitchDeg: Float
    )

    private data class HelmetCentroidSample(
        val timestampMs: Long,
        val cx: Float,
        val cy: Float
    )

    private val samples = ArrayDeque<PoseSample>()
    private val rawYawHistory = ArrayDeque<Float>()
    private val rawPitchHistory = ArrayDeque<Float>()
    private var emaYaw: Float? = null
    private var emaPitch: Float? = null

    // Full-face helmet optical-flow fallback state (upper-center visor/helmet region)
    private var prevHelmetGrid: ByteArray? = null
    private val helmetSamples = ArrayDeque<HelmetCentroidSample>()
    private var helmetEmaX: Float? = null
    private var helmetEmaY: Float? = null

    private var lastTriggerMs: Long? = null

    fun reset() {
        samples.clear()
        rawYawHistory.clear()
        rawPitchHistory.clear()
        emaYaw = null
        emaPitch = null
        prevHelmetGrid = null
        helmetSamples.clear()
        helmetEmaX = null
        helmetEmaY = null
    }

    /**
     * Feeds a face pose sample (`yawDeg` = left/right turn, `pitchDeg` = up/down tilt).
     * Returns [HandGestureType.HEAD_SHAKE_NO], [HandGestureType.HEAD_NOD_YES], or `null`.
     */
    fun processPose(
        yawDeg: Float,
        pitchDeg: Float,
        timestampMs: Long
    ): HandGestureType? {
        val lastTrig = lastTriggerMs
        if (lastTrig != null && timestampMs - lastTrig < cooldownMs) {
            samples.clear()
            rawYawHistory.clear()
            rawPitchHistory.clear()
            emaYaw = null
            emaPitch = null
            return null
        }

        val profile = ridingProfile
        val damping = profile.clampedDamping

        // 1. 3-sample median filter to reject single-frame pothole / handlebar bump spikes
        val spikeFilteredYaw: Float
        val spikeFilteredPitch: Float
        if (damping > 0.05f) {
            rawYawHistory.addLast(yawDeg)
            rawPitchHistory.addLast(pitchDeg)
            while (rawYawHistory.size > 3) rawYawHistory.removeFirst()
            while (rawPitchHistory.size > 3) rawPitchHistory.removeFirst()
            spikeFilteredYaw = medianOf(rawYawHistory)
            spikeFilteredPitch = medianOf(rawPitchHistory)
        } else {
            spikeFilteredYaw = yawDeg
            spikeFilteredPitch = pitchDeg
        }

        // 2. EMA low-pass smoothing to filter high-frequency engine/handlebar vibration
        val alpha = (1.0f - 0.62f * damping).coerceIn(0.30f, 1.0f)
        val filteredYaw = emaYaw?.let { prev -> prev + alpha * (spikeFilteredYaw - prev) } ?: spikeFilteredYaw
        val filteredPitch = emaPitch?.let { prev -> prev + alpha * (spikeFilteredPitch - prev) } ?: spikeFilteredPitch
        emaYaw = filteredYaw
        emaPitch = filteredPitch

        // Helmet inertia + vibration damping slightly extend temporal window
        val effectiveWindowMs = windowMs +
            (if (profile.helmetMode) 350L else 0L) +
            (damping * 450f).toLong()

        while (samples.isNotEmpty() && timestampMs - samples.first().timestampMs > effectiveWindowMs) {
            samples.removeFirst()
        }
        samples.addLast(PoseSample(timestampMs, filteredYaw, filteredPitch))

        val minSamples = 4 + (damping * 3f).toInt()
        if (samples.size < minSamples) return null

        val sens = sensitivity
        val dampingScale = 1.0f + 0.55f * damping
        // Full-face helmets have slightly smaller detectable Euler range before chin bar occludes face
        val helmetRelax = if (profile.helmetMode) 0.85f else 1.0f
        val effectiveYawSpan = (minYawSpanDeg * dampingScale * helmetRelax / sens).coerceIn(7f, 52f)
        val effectivePitchSpan = (minPitchSpanDeg * dampingScale * helmetRelax / sens).coerceIn(6f, 44f)
        val effectiveYawStep = (4.5f * dampingScale * helmetRelax / sens).coerceIn(2.0f, 15f)
        val effectivePitchStep = (3.5f * dampingScale * helmetRelax / sens).coerceIn(1.5f, 12f)

        val yaws = samples.map { it.yawDeg }
        val pitches = samples.map { it.pitchDeg }
        val yawSpan = (yaws.maxOrNull() ?: 0f) - (yaws.minOrNull() ?: 0f)
        val pitchSpan = (pitches.maxOrNull() ?: 0f) - (pitches.minOrNull() ?: 0f)

        val yawReversals = countDirectionReversals(yaws, minStepDeg = effectiveYawStep)
        val pitchReversals = countDirectionReversals(pitches, minStepDeg = effectivePitchStep)

        // Head Shake Side-to-Side ("No"): strong horizontal yaw oscillation, dominant over pitch
        if (yawSpan >= effectiveYawSpan && yawReversals >= 1 && yawSpan >= pitchSpan * 1.25f) {
            lastTriggerMs = timestampMs
            reset()
            return HandGestureType.HEAD_SHAKE_NO
        }

        // Head Nod Up-and-Down ("Yes"): strong vertical pitch oscillation, dominant over yaw
        if (pitchSpan >= effectivePitchSpan && pitchReversals >= 1 && pitchSpan >= yawSpan * 1.15f) {
            lastTriggerMs = timestampMs
            reset()
            return HandGestureType.HEAD_NOD_YES
        }

        return null
    }

    /**
     * Full-face motorcycle helmet optical-flow fallback: tracks deliberate helmet-shell nod/shake
     * oscillation inside the upper-center visor/helmet ROI when a dark visor or chin bar prevents
     * ML Kit Face Detection from locking onto facial landmarks.
     *
     * Automatically rejects global camera shake (road vibration across edges) before tracking.
     */
    fun processHelmetRegionMotion(
        lumaGrid: ByteArray,
        width: Int,
        height: Int,
        timestampMs: Long
    ): HandGestureType? {
        val profile = ridingProfile
        if (!profile.helmetMode) return null
        if (width <= 0 || height <= 0 || lumaGrid.size < width * height) return null

        val prev = prevHelmetGrid
        prevHelmetGrid = lumaGrid.copyOf(width * height)
        if (prev == null || prev.size != width * height) return null

        val lastTrig = lastTriggerMs
        if (lastTrig != null && timestampMs - lastTrig < cooldownMs) {
            helmetSamples.clear()
            helmetEmaX = null
            helmetEmaY = null
            return null
        }

        val damping = profile.clampedDamping
        val sens = sensitivity
        val diffThreshold = ((24f + damping * 24f) / sens).toInt().coerceIn(14, 70)

        val roiX0 = (width * 0.22f).toInt()
        val roiX1 = (width * 0.78f).toInt().coerceAtLeast(roiX0 + 1)
        val roiY0 = (height * 0.08f).toInt()
        val roiY1 = (height * 0.62f).toInt().coerceAtLeast(roiY0 + 1)

        var roiChanged = 0
        var sumX = 0L
        var sumY = 0L
        var roiTotal = 0
        var borderChanged = 0
        var borderTotal = 0

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val idx = rowOffset + x
                val diff = abs((lumaGrid[idx].toInt() and 0xFF) - (prev[idx].toInt() and 0xFF))
                val inRoi = x in roiX0 until roiX1 && y in roiY0 until roiY1
                if (inRoi) {
                    roiTotal++
                    if (diff >= diffThreshold) {
                        roiChanged++
                        sumX += (x - roiX0)
                        sumY += (y - roiY0)
                    }
                } else {
                    borderTotal++
                    if (diff >= diffThreshold) borderChanged++
                }
            }
        }

        if (roiTotal <= 0) return null
        val roiRatio = roiChanged.toFloat() / roiTotal.toFloat()
        val borderRatio = if (borderTotal > 0) borderChanged.toFloat() / borderTotal.toFloat() else 0f

        // Reject whole-frame handlebar vibration (when border vibrates nearly as much as helmet ROI)
        if (damping > 0.15f && borderRatio > 0.35f && roiRatio < borderRatio * 1.4f) {
            return null
        }

        val minRoiActive = (0.07f * (1f + 0.4f * damping) / sens).coerceIn(0.04f, 0.24f)
        val effectiveWindowMs = windowMs + 450L + (damping * 350f).toLong()
        while (helmetSamples.isNotEmpty() && timestampMs - helmetSamples.first().timestampMs > effectiveWindowMs) {
            helmetSamples.removeFirst()
        }
        if (roiRatio < minRoiActive || roiChanged == 0) return null

        val roiW = (roiX1 - roiX0).toFloat().coerceAtLeast(1f)
        val roiH = (roiY1 - roiY0).toFloat().coerceAtLeast(1f)
        val rawCx = (sumX.toFloat() / roiChanged.toFloat()) / roiW
        val rawCy = (sumY.toFloat() / roiChanged.toFloat()) / roiH

        val alpha = (1.0f - 0.55f * damping).coerceIn(0.32f, 1.0f)
        val smoothX = helmetEmaX?.let { it + alpha * (rawCx - it) } ?: rawCx
        val smoothY = helmetEmaY?.let { it + alpha * (rawCy - it) } ?: rawCy
        helmetEmaX = smoothX
        helmetEmaY = smoothY

        helmetSamples.addLast(HelmetCentroidSample(timestampMs, smoothX, smoothY))
        val minFrames = 5 + (damping * 3f).toInt()
        if (helmetSamples.size < minFrames) return null

        val xs = helmetSamples.map { it.cx }
        val ys = helmetSamples.map { it.cy }
        val spanX = (xs.maxOrNull() ?: 0f) - (xs.minOrNull() ?: 0f)
        val spanY = (ys.maxOrNull() ?: 0f) - (ys.minOrNull() ?: 0f)
        val requiredSpan = ((0.22f + 0.10f * damping) / sens).coerceIn(0.12f, 0.45f)
        val minStep = (requiredSpan * 0.38f).coerceIn(0.04f, 0.16f)

        val xRev = countDirectionReversals(xs, minStepDeg = minStep)
        val yRev = countDirectionReversals(ys, minStepDeg = minStep)

        if (spanX >= requiredSpan && xRev >= 1 && spanX >= spanY * 1.30f) {
            lastTriggerMs = timestampMs
            reset()
            return HandGestureType.HEAD_SHAKE_NO
        }
        if (spanY >= requiredSpan && yRev >= 1 && spanY >= spanX * 1.25f) {
            lastTriggerMs = timestampMs
            reset()
            return HandGestureType.HEAD_NOD_YES
        }

        return null
    }

    private fun medianOf(deque: ArrayDeque<Float>): Float {
        if (deque.size < 3) return deque.last()
        val a = deque[0]
        val b = deque[1]
        val c = deque[2]
        return maxOf(minOf(a, b), minOf(maxOf(a, b), c))
    }

    private fun countDirectionReversals(values: List<Float>, minStepDeg: Float): Int {
        var reversals = 0
        var lastDir = 0 // -1 or +1
        var anchor = values.first()

        for (i in 1 until values.size) {
            val delta = values[i] - anchor
            if (abs(delta) >= minStepDeg) {
                val dir = if (delta > 0f) 1 else -1
                if (lastDir != 0 && dir != lastDir) {
                    reversals++
                }
                lastDir = dir
                anchor = values[i]
            }
        }
        return reversals
    }
}

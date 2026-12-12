package com.assistant.gemini.gesture

import kotlin.math.abs

/**
 * Pure, unit-testable temporal head-pose gesture classifier operating on ML Kit Face Detection
 * Euler angles (`yawDeg` = `headEulerAngleY`, `pitchDeg` = `headEulerAngleX`).
 *
 * Detects:
 * - **Head Shake Side-to-Side** (`HEAD_SHAKE_NO`): Clear left↔right yaw oscillation → answers "No"
 * - **Head Nod Up-and-Down** (`HEAD_NOD_YES`): Clear up↕down pitch oscillation → answers "Yes"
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

    private data class PoseSample(
        val timestampMs: Long,
        val yawDeg: Float,
        val pitchDeg: Float
    )

    private val samples = ArrayDeque<PoseSample>()
    private var lastTriggerMs: Long? = null

    fun reset() {
        samples.clear()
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
            return null
        }

        while (samples.isNotEmpty() && timestampMs - samples.first().timestampMs > windowMs) {
            samples.removeFirst()
        }
        samples.addLast(PoseSample(timestampMs, yawDeg, pitchDeg))

        if (samples.size < 4) return null

        val sens = sensitivity
        val effectiveYawSpan = (minYawSpanDeg / sens).coerceIn(7f, 45f)
        val effectivePitchSpan = (minPitchSpanDeg / sens).coerceIn(6f, 38f)
        val effectiveYawStep = (4.5f / sens).coerceIn(2.0f, 12f)
        val effectivePitchStep = (3.5f / sens).coerceIn(1.5f, 10f)

        val yaws = samples.map { it.yawDeg }
        val pitches = samples.map { it.pitchDeg }
        val yawSpan = (yaws.maxOrNull() ?: 0f) - (yaws.minOrNull() ?: 0f)
        val pitchSpan = (pitches.maxOrNull() ?: 0f) - (pitches.minOrNull() ?: 0f)

        val yawReversals = countDirectionReversals(yaws, minStepDeg = effectiveYawStep)
        val pitchReversals = countDirectionReversals(pitches, minStepDeg = effectivePitchStep)

        // Head Shake Side-to-Side ("No"): strong horizontal yaw oscillation, dominant over pitch
        if (yawSpan >= effectiveYawSpan && yawReversals >= 1 && yawSpan >= pitchSpan * 1.25f) {
            lastTriggerMs = timestampMs
            samples.clear()
            return HandGestureType.HEAD_SHAKE_NO
        }

        // Head Nod Up-and-Down ("Yes"): strong vertical pitch oscillation, dominant over yaw
        if (pitchSpan >= effectivePitchSpan && pitchReversals >= 1 && pitchSpan >= yawSpan * 1.15f) {
            lastTriggerMs = timestampMs
            samples.clear()
            return HandGestureType.HEAD_NOD_YES
        }

        return null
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

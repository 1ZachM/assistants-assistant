package com.assistant.gemini.gesture

import kotlin.math.abs

/**
 * Pure, dependency-free optical-difference + motion-centroid hand gesture classifier operating on
 * downsampled front-camera grayscale (luma Y-plane) grids (e.g., 40x30 at ~8-10 fps).
 *
 * Designed for low CPU overhead and zero false triggers — including motorcycle handlebar mounts:
 * - Tracks motion energy and moving-pixel centroid across short sliding windows.
 * - Rejects whole-frame camera shake / road vibration when `ridingProfile.vibrationDamping > 0`.
 * - Smooths centroids with EMA and checks monotonic progress to prevent vibration jitter swipes.
 * - Adapts contrast & wave acceptance for dark/armored gloves when `ridingProfile.glovesMode` is on.
 */
class HandMotionClassifier(
    private val cooldownMs: Long = 1800L,
    private val pixelDiffThreshold: Int = 26,
    private val minActiveRatio: Float = 0.08f,
    sensitivity: Float = 1.0f
) {
    @Volatile
    var sensitivity: Float = sensitivity.coerceIn(0.25f, 2.0f)
        set(value) {
            field = value.coerceIn(0.25f, 2.0f)
        }

    @Volatile
    var ridingProfile: RidingGestureProfile = RidingGestureProfile()

    private var prevFrame: ByteArray? = null
    private var lastTriggerMs: Long? = null
    private var emaCx: Float? = null
    private var emaCy: Float? = null

    private data class MotionSample(
        val timestampMs: Long,
        val cx: Float, // normalized 0..1
        val cy: Float, // normalized 0..1
        val activeRatio: Float
    )

    private val recentSamples = ArrayDeque<MotionSample>()

    fun reset() {
        prevFrame = null
        recentSamples.clear()
        emaCx = null
        emaCy = null
    }

    /**
     * Feeds a downsampled luma frame (`width * height` unsigned bytes in `0..255`).
     * Returns a detected [HandGestureType] or `null` if no intentional gesture completed.
     */
    fun processFrame(
        lumaGrid: ByteArray,
        width: Int,
        height: Int,
        timestampMs: Long
    ): HandGestureType? {
        if (width <= 0 || height <= 0 || lumaGrid.size < width * height) return null

        val previous = prevFrame
        prevFrame = lumaGrid.copyOf(width * height)
        if (previous == null || previous.size != width * height) return null

        val lastTrig = lastTriggerMs
        if (lastTrig != null && timestampMs - lastTrig < cooldownMs) {
            recentSamples.clear()
            emaCx = null
            emaCy = null
            return null
        }

        val sens = sensitivity
        val profile = ridingProfile
        val damping = profile.clampedDamping
        val glovesFactor = if (profile.glovesMode) 0.86f else 1.0f

        val effectivePixelDiff = (((pixelDiffThreshold + damping * 24f) * glovesFactor) / sens)
            .toInt()
            .coerceIn(12, 98)
        val effectiveMinActive = ((minActiveRatio * (1f + 0.35f * damping)) / sens)
            .coerceIn(0.03f, 0.32f)
        val effectiveSwipeTravel = ((0.24f * (1f + 0.28f * damping)) / kotlin.math.sqrt(sens.toDouble()).toFloat())
            .coerceIn(0.14f, 0.56f)
        val effectiveWaveRatio = ((0.14f * (1f + 0.32f * damping) * glovesFactor) / sens)
            .coerceIn(0.06f, 0.38f)

        var changedCount = 0
        var sumX = 0L
        var sumY = 0L
        val total = width * height

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                val idx = rowOffset + x
                val curr = lumaGrid[idx].toInt() and 0xFF
                val prev = previous[idx].toInt() and 0xFF
                if (abs(curr - prev) >= effectivePixelDiff) {
                    changedCount++
                    sumX += x
                    sumY += y
                }
            }
        }

        val activeRatio = changedCount.toFloat() / total.toFloat()

        // Whole-frame motorcycle handlebar shake / off-road pothole rejection:
        // Tightens down to 0.50 at 200% off-road damping so violent background bounce is ignored.
        val maxGlobalShakeRatio = (0.86f - 0.18f * damping).coerceIn(0.50f, 0.92f)
        if (damping > 0.15f && activeRatio >= maxGlobalShakeRatio) {
            return null
        }

        // Drop stale samples older than window (extended under off-road damping for deliberate motion)
        val windowMs = 650L + (damping * 200f).toLong().coerceAtMost(450L)
        while (recentSamples.isNotEmpty() && timestampMs - recentSamples.first().timestampMs > windowMs) {
            recentSamples.removeFirst()
        }

        if (activeRatio < effectiveMinActive || changedCount == 0) {
            return null
        }

        val rawCx = (sumX.toFloat() / changedCount.toFloat()) / width.toFloat()
        val rawCy = (sumY.toFloat() / changedCount.toFloat()) / height.toFloat()

        val alpha = (1.0f - 0.38f * damping).coerceIn(0.22f, 1.0f)
        val cx = emaCx?.let { it + alpha * (rawCx - it) } ?: rawCx
        val cy = emaCy?.let { it + alpha * (rawCy - it) } ?: rawCy
        emaCx = cx
        emaCy = cy

        recentSamples.addLast(MotionSample(timestampMs, cx, cy, activeRatio))

        val minSwipeSamples = (3 + (damping * 1.8f).toInt()).coerceIn(3, 7)
        if (recentSamples.size < minSwipeSamples) return null

        val first = recentSamples.first()
        val last = recentSamples.last()
        val dx = last.cx - first.cx
        val dy = last.cy - first.cy
        val spanMs = last.timestampMs - first.timestampMs

        // 1. Directional Swipe detection (with monotonic efficiency check under vibration damping)
        if (spanMs in 100L..windowMs) {
            val pathX = totalPathLength(recentSamples.map { it.cx })
            val pathY = totalPathLength(recentSamples.map { it.cy })
            val minEfficiency = when {
                damping >= 1.15f -> 0.72f
                damping > 0.25f -> 0.58f
                else -> 0.0f
            }

            if (abs(dy) >= effectiveSwipeTravel &&
                abs(dy) > abs(dx) * 1.35f &&
                (pathY <= 0.001f || abs(dy) / pathY >= minEfficiency)
            ) {
                lastTriggerMs = timestampMs
                reset()
                return if (dy < 0f) HandGestureType.SWIPE_UP else HandGestureType.SWIPE_DOWN
            }
            if (abs(dx) >= effectiveSwipeTravel &&
                abs(dx) > abs(dy) * 1.35f &&
                (pathX <= 0.001f || abs(dx) / pathX >= minEfficiency)
            ) {
                lastTriggerMs = timestampMs
                reset()
                return if (dx < 0f) HandGestureType.SWIPE_LEFT else HandGestureType.SWIPE_RIGHT
            }
        }

        // 2. Centered Wave / Palm Motion
        val minWaveSamples = (4 + (damping * 1.8f).toInt()).coerceIn(4, 8)
        if (recentSamples.size >= minWaveSamples &&
            recentSamples.count { it.activeRatio >= effectiveWaveRatio } >= minWaveSamples
        ) {
            lastTriggerMs = timestampMs
            reset()
            return HandGestureType.WAVE_TRIGGER
        }

        return null
    }

    private fun totalPathLength(values: List<Float>): Float {
        if (values.size < 2) return 0f
        var sum = 0f
        for (i in 1 until values.size) {
            sum += abs(values[i] - values[i - 1])
        }
        return sum
    }
}

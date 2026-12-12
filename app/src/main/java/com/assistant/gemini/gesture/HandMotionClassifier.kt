package com.assistant.gemini.gesture

import kotlin.math.abs

/**
 * Pure, dependency-free optical-difference + motion-centroid hand gesture classifier operating on
 * downsampled front-camera grayscale (luma Y-plane) grids (e.g., 40x30 at ~8-10 fps).
 *
 * Designed for low CPU overhead and zero false triggers:
 * - Tracks motion energy and moving-pixel centroid across short sliding windows.
 * - Distinguishes directional swipes (Up / Down / Left / Right) from a centered hand wave.
 * - Enforces a cooldown window after each detected gesture.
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

    private var prevFrame: ByteArray? = null
    private var lastTriggerMs: Long? = null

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
            return null
        }

        val sens = sensitivity
        val effectivePixelDiff = (pixelDiffThreshold / sens).toInt().coerceIn(12, 65)
        val effectiveMinActive = (minActiveRatio / sens).coerceIn(0.03f, 0.22f)
        val effectiveSwipeTravel = (0.24f / kotlin.math.sqrt(sens.toDouble()).toFloat()).coerceIn(0.14f, 0.42f)
        val effectiveWaveRatio = (0.14f / sens).coerceIn(0.07f, 0.30f)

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

        // Drop stale samples older than 650ms
        while (recentSamples.isNotEmpty() && timestampMs - recentSamples.first().timestampMs > 650L) {
            recentSamples.removeFirst()
        }

        if (activeRatio < effectiveMinActive) {
            return null
        }

        val cx = (sumX.toFloat() / changedCount.toFloat()) / width.toFloat()
        val cy = (sumY.toFloat() / changedCount.toFloat()) / height.toFloat()
        recentSamples.addLast(MotionSample(timestampMs, cx, cy, activeRatio))

        if (recentSamples.size < 3) return null

        val first = recentSamples.first()
        val last = recentSamples.last()
        val dx = last.cx - first.cx
        val dy = last.cy - first.cy
        val spanMs = last.timestampMs - first.timestampMs

        // 1. Directional Swipe detection
        if (spanMs in 100L..650L) {
            if (abs(dy) >= effectiveSwipeTravel && abs(dy) > abs(dx) * 1.35f) {
                lastTriggerMs = timestampMs
                recentSamples.clear()
                return if (dy < 0f) HandGestureType.SWIPE_UP else HandGestureType.SWIPE_DOWN
            }
            if (abs(dx) >= effectiveSwipeTravel && abs(dx) > abs(dy) * 1.35f) {
                lastTriggerMs = timestampMs
                recentSamples.clear()
                return if (dx < 0f) HandGestureType.SWIPE_LEFT else HandGestureType.SWIPE_RIGHT
            }
        }

        // 2. Centered Wave / Palm Motion
        if (recentSamples.size >= 4 && recentSamples.count { it.activeRatio >= effectiveWaveRatio } >= 4) {
            lastTriggerMs = timestampMs
            recentSamples.clear()
            return HandGestureType.WAVE_TRIGGER
        }

        return null
    }
}

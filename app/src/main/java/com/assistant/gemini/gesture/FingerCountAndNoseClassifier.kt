package com.assistant.gemini.gesture

import kotlin.math.hypot

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

data class NoseFaceAnchor(
    val nose: NormalizedPoint,
    val faceWidthNorm: Float
)

/**
 * Pure, unit-testable 21-landmark hand finger counter and 1-finger nose-touch ("boop") classifier.
 *
 * Uses MediaPipe Hand Landmarker 21-point topology:
 * - 0 = Wrist
 * - 1..4 = Thumb (CMC, MCP, IP, TIP)
 * - 5..8 = Index (MCP, PIP, DIP, TIP)
 * - 9..12 = Middle (MCP, PIP, DIP, TIP)
 * - 13..16 = Ring (MCP, PIP, DIP, TIP)
 * - 17..20 = Pinky (MCP, PIP, DIP, TIP)
 */
data class FingerPoseMask(
    val thumb: Boolean,
    val index: Boolean,
    val middle: Boolean,
    val ring: Boolean,
    val pinky: Boolean,
    val nearNose: Boolean
) {
    val extendedCount: Int
        get() = listOf(thumb, index, middle, ring, pinky).count { it }
}

class FingerCountAndNoseClassifier(
    private val holdFramesRequired: Int = 3,
    private val cooldownMs: Long = 2000L,
    sensitivity: Float = 1.0f
) {
    @Volatile
    var sensitivity: Float = sensitivity.coerceIn(0.25f, 2.0f)
        set(value) {
            field = value.coerceIn(0.25f, 2.0f)
        }

    private var lastCandidate: HandGestureType? = null
    private var consecutiveCount: Int = 0
    private var lastTriggerMs: Long? = null

    fun reset() {
        lastCandidate = null
        consecutiveCount = 0
    }

    /**
     * Evaluates a single frame's 21 normalized hand landmarks plus optional normalized nose anchor.
     * Emits a gesture once held steadily for the sensitivity-adjusted frame count.
     */
    fun processLandmarks(
        landmarks: List<NormalizedPoint>,
        noseAnchor: NoseFaceAnchor?,
        timestampMs: Long
    ): HandGestureType? {
        if (landmarks.size < 21) {
            reset()
            return null
        }

        val lastTrig = lastTriggerMs
        if (lastTrig != null && timestampMs - lastTrig < cooldownMs) {
            reset()
            return null
        }

        val candidate = classifySingleFrame(landmarks, noseAnchor, sensitivity)
        if (candidate == null) {
            reset()
            return null
        }

        if (candidate == lastCandidate) {
            consecutiveCount++
        } else {
            lastCandidate = candidate
            consecutiveCount = 1
        }

        val effectiveHoldFrames = effectiveHoldFramesFor(holdFramesRequired, sensitivity)
        if (consecutiveCount >= effectiveHoldFrames) {
            lastTriggerMs = timestampMs
            reset()
            return candidate
        }

        return null
    }

    companion object {
        private const val WRIST = 0
        private const val THUMB_IP = 3
        private const val THUMB_TIP = 4
        private const val INDEX_MCP = 5
        private const val INDEX_PIP = 6
        private const val INDEX_TIP = 8
        private const val MIDDLE_PIP = 10
        private const val MIDDLE_TIP = 12
        private const val RING_PIP = 14
        private const val RING_TIP = 16
        private const val PINKY_MCP = 17
        private const val PINKY_PIP = 18
        private const val PINKY_TIP = 20

        fun effectiveHoldFramesFor(baseFrames: Int, sensitivity: Float): Int = when {
            sensitivity >= 1.55f -> (baseFrames - 1).coerceAtLeast(2)
            sensitivity <= 0.55f -> (baseFrames + 2).coerceAtMost(6)
            sensitivity <= 0.80f -> (baseFrames + 1).coerceAtMost(5)
            else -> baseFrames
        }

        fun distance(a: NormalizedPoint, b: NormalizedPoint): Float =
            hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

        fun isFingerExtended(
            landmarks: List<NormalizedPoint>,
            tipIdx: Int,
            pipIdx: Int
        ): Boolean {
            val wrist = landmarks[WRIST]
            val tipDist = distance(landmarks[tipIdx], wrist)
            val pipDist = distance(landmarks[pipIdx], wrist)
            return tipDist > pipDist * 1.16f
        }

        fun isThumbExtended(landmarks: List<NormalizedPoint>): Boolean {
            val thumbTip = landmarks[THUMB_TIP]
            val thumbIp = landmarks[THUMB_IP]
            val indexMcp = landmarks[INDEX_MCP]
            val pinkyMcp = landmarks[PINKY_MCP]
            val awayFromPinky = distance(thumbTip, pinkyMcp) > distance(thumbIp, pinkyMcp) * 1.12f
            val awayFromIndex = distance(thumbTip, indexMcp) > distance(thumbIp, indexMcp) * 1.05f
            return awayFromPinky && awayFromIndex
        }

        fun extractFingerPoseMask(
            landmarks: List<NormalizedPoint>,
            noseAnchor: NoseFaceAnchor?,
            sensitivity: Float = 1.0f
        ): FingerPoseMask {
            if (landmarks.size < 21) {
                return FingerPoseMask(false, false, false, false, false, false)
            }
            val thumb = isThumbExtended(landmarks)
            val index = isFingerExtended(landmarks, INDEX_TIP, INDEX_PIP)
            val middle = isFingerExtended(landmarks, MIDDLE_TIP, MIDDLE_PIP)
            val ring = isFingerExtended(landmarks, RING_TIP, RING_PIP)
            val pinky = isFingerExtended(landmarks, PINKY_TIP, PINKY_PIP)
            val nearNose = if (noseAnchor != null) {
                val scale = sensitivity.coerceIn(0.6f, 1.5f)
                val radius = (noseAnchor.faceWidthNorm * 0.36f * scale).coerceIn(0.05f, 0.28f)
                distance(landmarks[INDEX_TIP], noseAnchor.nose) <= radius
            } else {
                false
            }
            return FingerPoseMask(thumb, index, middle, ring, pinky, nearNose)
        }

        /**
         * Returns the exact count of extended fingers (0..5), rotation-invariant.
         */
        fun countExtendedFingers(landmarks: List<NormalizedPoint>): Int {
            if (landmarks.size < 21) return 0
            return extractFingerPoseMask(landmarks, null).extendedCount
        }

        /**
         * Returns true when ONLY the index finger is extended (1 finger) AND its fingertip is
         * touching / right in front of the user's nose landmark.
         */
        fun isOneFingerTouchingNose(
            landmarks: List<NormalizedPoint>,
            noseAnchor: NoseFaceAnchor?,
            sensitivity: Float = 1.0f
        ): Boolean {
            if (landmarks.size < 21 || noseAnchor == null) return false
            val mask = extractFingerPoseMask(landmarks, noseAnchor, sensitivity)
            return mask.index && !mask.middle && !mask.ring && !mask.pinky && mask.nearNose
        }

        fun classifySingleFrame(
            landmarks: List<NormalizedPoint>,
            noseAnchor: NoseFaceAnchor?,
            sensitivity: Float = 1.0f
        ): HandGestureType? {
            if (isOneFingerTouchingNose(landmarks, noseAnchor, sensitivity)) {
                return HandGestureType.NOSE_TOUCH_BOOP
            }
            return when (countExtendedFingers(landmarks)) {
                1 -> HandGestureType.FINGERS_1
                2 -> HandGestureType.FINGERS_2
                3 -> HandGestureType.FINGERS_3
                4 -> HandGestureType.FINGERS_4
                5 -> HandGestureType.FINGERS_5
                else -> null
            }
        }
    }
}

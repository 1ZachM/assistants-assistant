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
class FingerCountAndNoseClassifier(
    private val holdFramesRequired: Int = 3,
    private val cooldownMs: Long = 2000L
) {
    private var lastCandidate: HandGestureType? = null
    private var consecutiveCount: Int = 0
    private var lastTriggerMs: Long? = null

    fun reset() {
        lastCandidate = null
        consecutiveCount = 0
    }

    /**
     * Evaluates a single frame's 21 normalized hand landmarks plus optional normalized nose anchor.
     * Emits a gesture once held steadily for [holdFramesRequired] consecutive frames.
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

        val candidate = classifySingleFrame(landmarks, noseAnchor)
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

        if (consecutiveCount >= holdFramesRequired) {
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

        /**
         * Returns the exact count of extended fingers (0..5), rotation-invariant.
         */
        fun countExtendedFingers(landmarks: List<NormalizedPoint>): Int {
            if (landmarks.size < 21) return 0
            var count = 0
            if (isThumbExtended(landmarks)) count++
            if (isFingerExtended(landmarks, INDEX_TIP, INDEX_PIP)) count++
            if (isFingerExtended(landmarks, MIDDLE_TIP, MIDDLE_PIP)) count++
            if (isFingerExtended(landmarks, RING_TIP, RING_PIP)) count++
            if (isFingerExtended(landmarks, PINKY_TIP, PINKY_PIP)) count++
            return count
        }

        /**
         * Returns true when ONLY the index finger is extended (1 finger) AND its fingertip is
         * touching / right in front of the user's nose landmark.
         */
        fun isOneFingerTouchingNose(
            landmarks: List<NormalizedPoint>,
            noseAnchor: NoseFaceAnchor?
        ): Boolean {
            if (landmarks.size < 21 || noseAnchor == null) return false
            val indexUp = isFingerExtended(landmarks, INDEX_TIP, INDEX_PIP)
            val middleDown = !isFingerExtended(landmarks, MIDDLE_TIP, MIDDLE_PIP)
            val ringDown = !isFingerExtended(landmarks, RING_TIP, RING_PIP)
            val pinkyDown = !isFingerExtended(landmarks, PINKY_TIP, PINKY_PIP)
            if (!indexUp || !middleDown || !ringDown || !pinkyDown) return false

            val radius = (noseAnchor.faceWidthNorm * 0.36f).coerceIn(0.06f, 0.22f)
            return distance(landmarks[INDEX_TIP], noseAnchor.nose) <= radius
        }

        fun classifySingleFrame(
            landmarks: List<NormalizedPoint>,
            noseAnchor: NoseFaceAnchor?
        ): HandGestureType? {
            if (isOneFingerTouchingNose(landmarks, noseAnchor)) {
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

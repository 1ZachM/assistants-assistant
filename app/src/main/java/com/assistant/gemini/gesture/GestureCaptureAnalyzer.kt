package com.assistant.gemini.gesture

import kotlin.math.abs

/**
 * Output of a camera-guided custom gesture recording session: automatically names the gesture
 * by combining the observed hand/finger shape with the observed motion trajectory, and populates
 * the exact pattern fields for [CustomGestureDefinition].
 */
data class ObservedGestureRecording(
    val suggestedName: String,
    val observedFeaturesSummary: String,
    val recommendedKind: CustomGestureKind,
    val thumb: Boolean = false,
    val index: Boolean = false,
    val middle: Boolean = false,
    val ring: Boolean = false,
    val pinky: Boolean = false,
    val nearNose: Boolean = false,
    val motionSequence: List<MotionDirection> = emptyList(),
    val framesAnalyzed: Int = 0,
    val handFramesDetected: Int = 0
)

/**
 * Pure, unit-testable analyzer that accumulates ~2.5–3s of camera observations (finger masks,
 * hand palm centroids, and optical-flow motion directions) and automatically classifies & names
 * the gesture from the observed hand/finger movement features.
 */
class GestureCaptureAnalyzer {

    private data class HandSample(
        val timestampMs: Long,
        val pose: FingerPoseMask,
        val palmX: Float,
        val palmY: Float
    )

    private val handSamples = mutableListOf<HandSample>()
    private val opticalDirections = mutableListOf<MotionDirection>()
    private var totalFrames = 0

    fun reset() {
        handSamples.clear()
        opticalDirections.clear()
        totalFrames = 0
    }

    fun recordFrameAnalyzed() {
        totalFrames++
    }

    fun recordHandObservation(
        pose: FingerPoseMask,
        palmX: Float,
        palmY: Float,
        timestampMs: Long
    ) {
        handSamples += HandSample(timestampMs, pose, palmX, palmY)
    }

    fun recordOpticalDirection(direction: MotionDirection) {
        if (opticalDirections.lastOrNull() != direction || opticalDirections.size < 2) {
            opticalDirections += direction
        }
    }

    fun liveHintText(): String {
        val latestPose = handSamples.lastOrNull()?.pose
        val poseLabel = latestPose?.let { describeHandPose(it) }
        val dirs = detectEffectiveDirections()
        val motionLabel = if (dirs.isNotEmpty()) {
            dirs.joinToString(" → ") { "${it.arrow} ${it.label}" }
        } else {
            null
        }
        return when {
            poseLabel != null && motionLabel != null -> "Seeing: $poseLabel · Motion: $motionLabel"
            poseLabel != null -> "Seeing: $poseLabel (hold steady or move hand)"
            motionLabel != null -> "Motion observed: $motionLabel"
            totalFrames > 0 -> "Watching camera... show your hand sign or move your hand"
            else -> "Starting front camera..."
        }
    }

    fun finalizeRecording(glovesMode: Boolean = false): ObservedGestureRecording {
        val dominantPose = findDominantPose()
        val detectedDirs = detectEffectiveDirections()
        val poseName = dominantPose?.let { describeHandPose(it) }
        val handPrefix = when {
            poseName != null -> poseName
            glovesMode -> "Gloved Hand"
            else -> "Hand"
        }

        // Decide whether this recording is primarily a Motion sequence or a Held Hand Symbol
        val isMotionDominant = detectedDirs.isNotEmpty()
        val recommendedKind = if (isMotionDominant) {
            CustomGestureKind.HAND_MOTION
        } else {
            CustomGestureKind.HAND_SYMBOL
        }

        val motionSeq = detectedDirs.take(2)
        val suggestedName = buildAutoName(
            dominantPose = dominantPose,
            handPrefix = handPrefix,
            motionSeq = motionSeq
        )

        val features = buildString {
            append("Observed: ")
            if (dominantPose != null) {
                val activeFingers = listOfNotNull(
                    if (dominantPose.thumb) "Thumb" else null,
                    if (dominantPose.index) "Index" else null,
                    if (dominantPose.middle) "Middle" else null,
                    if (dominantPose.ring) "Ring" else null,
                    if (dominantPose.pinky) "Pinky" else null
                )
                val fingersDesc = if (activeFingers.isEmpty()) "0 fingers (Fist)" else "${activeFingers.size} fingers (${activeFingers.joinToString("+")})"
                append(fingersDesc)
                if (dominantPose.nearNose) append(" near nose")
            } else {
                append(if (glovesMode) "Gloved motion (optical flow)" else "Motion only (no finger landmarks)")
            }
            if (motionSeq.isNotEmpty()) {
                append(" · Motion: ")
                append(motionSeq.joinToString(" → ") { it.label })
            } else {
                append(" · Held steady")
            }
            append(" · $totalFrames frames")
        }

        return ObservedGestureRecording(
            suggestedName = suggestedName,
            observedFeaturesSummary = features,
            recommendedKind = recommendedKind,
            thumb = dominantPose?.thumb ?: false,
            index = dominantPose?.index ?: false,
            middle = dominantPose?.middle ?: false,
            ring = dominantPose?.ring ?: false,
            pinky = dominantPose?.pinky ?: false,
            nearNose = dominantPose?.nearNose ?: false,
            motionSequence = motionSeq,
            framesAnalyzed = totalFrames,
            handFramesDetected = handSamples.size
        )
    }

    private fun findDominantPose(): FingerPoseMask? {
        if (handSamples.isEmpty()) return null
        val counts = linkedMapOf<FingerPoseMask, Int>()
        var nearNoseVotes = 0
        handSamples.forEach { sample ->
            val key = sample.pose.copy(nearNose = false)
            counts[key] = (counts[key] ?: 0) + 1
            if (sample.pose.nearNose) nearNoseVotes++
        }
        val best = counts.maxByOrNull { it.value }?.key ?: return null
        val nearNose = nearNoseVotes >= (handSamples.size * 0.35f).coerceAtLeast(2f)
        return best.copy(nearNose = nearNose)
    }

    private fun detectEffectiveDirections(): List<MotionDirection> {
        val landmarkDirs = extractDirectionsFromPalmPath()
        if (landmarkDirs.isNotEmpty()) return landmarkDirs.take(2)
        if (opticalDirections.isEmpty()) return emptyList()
        // Collapse consecutive duplicates unless user did two distinct movements
        val collapsed = mutableListOf<MotionDirection>()
        for (dir in opticalDirections) {
            if (collapsed.lastOrNull() != dir) {
                collapsed += dir
            }
        }
        return collapsed.take(2)
    }

    /**
     * Analyzes the MediaPipe hand palm centroid path `(palmX, palmY)` to detect clean 1-step or
     * 2-step directional swipes (e.g., `LEFT → RIGHT`, `UP → DOWN`, or `WAVE`).
     */
    private fun extractDirectionsFromPalmPath(): List<MotionDirection> {
        if (handSamples.size < 4) return emptyList()
        val segments = mutableListOf<MotionDirection>()
        var anchorX = handSamples.first().palmX
        var anchorY = handSamples.first().palmY
        val stepThreshold = 0.16f

        for (i in 1 until handSamples.size) {
            val dx = handSamples[i].palmX - anchorX
            val dy = handSamples[i].palmY - anchorY
            if (abs(dx) >= stepThreshold && abs(dx) >= abs(dy) * 1.25f) {
                val dir = if (dx < 0f) MotionDirection.LEFT else MotionDirection.RIGHT
                if (segments.lastOrNull() != dir) segments += dir
                anchorX = handSamples[i].palmX
                anchorY = handSamples[i].palmY
            } else if (abs(dy) >= stepThreshold && abs(dy) >= abs(dx) * 1.25f) {
                val dir = if (dy < 0f) MotionDirection.UP else MotionDirection.DOWN
                if (segments.lastOrNull() != dir) segments += dir
                anchorX = handSamples[i].palmX
                anchorY = handSamples[i].palmY
            }
        }

        // 3+ rapid alternating horizontal moves = Wave
        if (segments.size >= 3 && segments.all { it == MotionDirection.LEFT || it == MotionDirection.RIGHT }) {
            return listOf(MotionDirection.WAVE)
        }
        return segments.take(2)
    }

    private fun buildAutoName(
        dominantPose: FingerPoseMask?,
        handPrefix: String,
        motionSeq: List<MotionDirection>
    ): String {
        if (motionSeq.isNotEmpty()) {
            val motionText = when {
                motionSeq.size == 1 && motionSeq[0] == MotionDirection.WAVE -> "Wave"
                motionSeq.size == 1 -> motionSeq[0].label
                else -> {
                    val first = motionSeq[0].label.removePrefix("Swipe ")
                    val second = motionSeq[1].label.removePrefix("Swipe ")
                    "Swipe $first → $second"
                }
            }
            return "$handPrefix $motionText"
        }
        if (dominantPose != null) {
            if (dominantPose.nearNose && dominantPose.index && !dominantPose.middle && !dominantPose.ring && !dominantPose.pinky) {
                return "1-Finger Nose Tap"
            }
            val base = describeHandPose(dominantPose)
            return if (dominantPose.nearNose) "$base Near Nose" else "$base Hold"
        }
        return "Custom Hand Gesture"
    }

    companion object {
        /**
         * Maps any 5-finger combination to a concise, recognizable gesture name based on
         * the exact extended fingers observed by the camera.
         */
        fun describeHandPose(pose: FingerPoseMask): String {
            val t = pose.thumb
            val i = pose.index
            val m = pose.middle
            val r = pose.ring
            val p = pose.pinky
            return when {
                !t && !i && !m && !r && !p -> "Closed Fist"
                t && !i && !m && !r && !p -> "Thumbs Up"
                !t && i && !m && !r && !p -> "1-Finger Point"
                !t && i && m && !r && !p -> "2-Finger Peace"
                t && i && !m && !r && !p -> "Finger Gun"
                !t && i && !m && !r && p -> "Rock / Horns"
                t && !i && !m && !r && p -> "Shaka"
                t && i && !m && !r && p -> "I Love You Sign"
                !t && i && m && r && !p -> "3-Finger Sign"
                t && i && m && !r && !p -> "3-Finger Pinch"
                !t && i && m && r && p -> "4-Finger Sign"
                t && i && m && r && p -> "Open Palm"
                else -> {
                    val names = buildList {
                        if (t) add("Thumb")
                        if (i) add("Index")
                        if (m) add("Middle")
                        if (r) add("Ring")
                        if (p) add("Pinky")
                    }
                    names.joinToString(" + ")
                }
            }
        }
    }
}

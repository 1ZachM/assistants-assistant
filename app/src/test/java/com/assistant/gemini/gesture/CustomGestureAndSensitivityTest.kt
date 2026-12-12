package com.assistant.gemini.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CustomGestureAndSensitivityTest {

    @Test
    fun headSensitivitySliderChangesRequiredShakeAndNodAngle() {
        // Gentle 11-degree yaw shake: ignored at low sensitivity (0.5x), detected at high sensitivity (2.0x)
        val gentleYaws = listOf(0f, -6f, 5.5f, -5.5f)

        val lowSens = FaceHeadGestureClassifier(sensitivity = 0.5f)
        var lowResult: HandGestureType? = null
        gentleYaws.forEachIndexed { idx, yaw ->
            val r = lowSens.processPose(yawDeg = yaw, pitchDeg = 0f, timestampMs = 1000L + idx * 140L)
            if (r != null) lowResult = r
        }
        assertNull("Gentle shake should NOT fire at 0.5x low sensitivity", lowResult)

        val highSens = FaceHeadGestureClassifier(sensitivity = 2.0f)
        var highResult: HandGestureType? = null
        gentleYaws.forEachIndexed { idx, yaw ->
            val r = highSens.processPose(yawDeg = yaw, pitchDeg = 0f, timestampMs = 1000L + idx * 140L)
            if (r != null) highResult = r
        }
        assertEquals(HandGestureType.HEAD_SHAKE_NO, highResult)
    }

    @Test
    fun handSensitivityAdjustsHoldFramesRequired() {
        assertEquals(2, FingerCountAndNoseClassifier.effectiveHoldFramesFor(3, 1.8f))
        assertEquals(3, FingerCountAndNoseClassifier.effectiveHoldFramesFor(3, 1.0f))
        assertEquals(5, FingerCountAndNoseClassifier.effectiveHoldFramesFor(3, 0.4f))
    }

    @Test
    fun matchesCustomHandSymbolsLikeRockHornsAndThumbsUp() {
        val rockHorns = CustomGesturePresets.all().first { it.id == "preset_rock_horns" }
        val thumbsUp = CustomGesturePresets.all().first { it.id == "preset_thumbs_up" }
        val defs = listOf(rockHorns, thumbsUp)

        val hornsPose = syntheticHand(thumbUp = false, indexUp = true, middleUp = false, ringUp = false, pinkyUp = true)
        val matcher = CustomGestureMatcher(baseHoldFrames = 3, cooldownMs = 1500L)

        // At 1.8x high sensitivity, fires after 2 steady frames!
        assertNull(matcher.matchHandSymbol(hornsPose, null, defs, 1000L, sensitivity = 1.8f))
        val matched = matcher.matchHandSymbol(hornsPose, null, defs, 1150L, sensitivity = 1.8f)
        assertNotNull(matched)
        assertEquals("preset_rock_horns", matched!!.id)
    }

    @Test
    fun matchesTwoStepCustomHandMotionSequencesAndDropsStaleSteps() {
        val leftRight = CustomGesturePresets.all().first { it.id == "preset_motion_lr" }
        val defs = listOf(leftRight)
        val matcher = CustomGestureMatcher(sequenceWindowMs = 1500L, cooldownMs = 2000L)

        // First step alone does not trigger
        assertNull(matcher.recordMotionDirection(MotionDirection.LEFT, defs, 1000L))
        // Second step within window triggers!
        val hit = matcher.recordMotionDirection(MotionDirection.RIGHT, defs, 1600L)
        assertNotNull(hit)
        assertEquals("preset_motion_lr", hit!!.id)

        // Stale gap (> 1500ms) between steps after cooldown does not trigger
        assertNull(matcher.recordMotionDirection(MotionDirection.LEFT, defs, 4000L))
        assertNull(matcher.recordMotionDirection(MotionDirection.RIGHT, defs, 6000L))
    }

    private fun syntheticHand(
        thumbUp: Boolean,
        indexUp: Boolean,
        middleUp: Boolean,
        ringUp: Boolean,
        pinkyUp: Boolean
    ): List<NormalizedPoint> {
        val pts = MutableList(21) { NormalizedPoint(0.5f, 0.8f) }
        pts[0] = NormalizedPoint(0.50f, 0.80f)
        pts[1] = NormalizedPoint(0.44f, 0.74f)
        pts[2] = NormalizedPoint(0.41f, 0.67f)
        pts[3] = NormalizedPoint(0.39f, 0.61f)
        pts[4] = if (thumbUp) NormalizedPoint(0.28f, 0.54f) else NormalizedPoint(0.46f, 0.62f)
        pts[5] = NormalizedPoint(0.44f, 0.60f)
        pts[6] = NormalizedPoint(0.44f, 0.50f)
        pts[7] = NormalizedPoint(0.44f, 0.42f)
        pts[8] = if (indexUp) NormalizedPoint(0.44f, 0.34f) else NormalizedPoint(0.44f, 0.64f)
        pts[9] = NormalizedPoint(0.50f, 0.58f)
        pts[10] = NormalizedPoint(0.50f, 0.48f)
        pts[11] = NormalizedPoint(0.50f, 0.40f)
        pts[12] = if (middleUp) NormalizedPoint(0.50f, 0.31f) else NormalizedPoint(0.50f, 0.63f)
        pts[13] = NormalizedPoint(0.56f, 0.60f)
        pts[14] = NormalizedPoint(0.56f, 0.50f)
        pts[15] = NormalizedPoint(0.56f, 0.42f)
        pts[16] = if (ringUp) NormalizedPoint(0.56f, 0.34f) else NormalizedPoint(0.56f, 0.64f)
        pts[17] = NormalizedPoint(0.62f, 0.63f)
        pts[18] = NormalizedPoint(0.62f, 0.54f)
        pts[19] = NormalizedPoint(0.62f, 0.47f)
        pts[20] = if (pinkyUp) NormalizedPoint(0.62f, 0.40f) else NormalizedPoint(0.62f, 0.66f)
        return pts
    }
}

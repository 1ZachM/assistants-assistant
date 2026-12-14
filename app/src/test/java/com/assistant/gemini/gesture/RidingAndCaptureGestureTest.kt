package com.assistant.gemini.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RidingAndCaptureGestureTest {

    @Test
    fun vibrationDampingRejectsSingleFramePotholeSpikeWhileAllowingDeliberateHeadShake() {
        val classifier = FaceHeadGestureClassifier()
        classifier.ridingProfile = RidingGestureProfile(
            helmetMode = true,
            glovesMode = true,
            vibrationDamping = 0.75f
        )

        // Simulate bumpy road with sharp single-frame pothole spikes — must NOT trigger!
        val bumpyYaws = listOf(0f, 1f, 28f, -1f, 0f, -26f, 1f, 0f)
        var t = 1000L
        for (yaw in bumpyYaws) {
            assertNull(classifier.processPose(yawDeg = yaw, pitchDeg = 0f, timestampMs = t))
            t += 120L
        }

        // Now perform a deliberate, smooth helmeted head shake left -> right -> left
        val deliberateShake = listOf(0f, -8f, -18f, -24f, -14f, 0f, 14f, 24f, 18f, 6f, -10f)
        var detected: HandGestureType? = null
        t += 2000L
        for (yaw in deliberateShake) {
            val res = classifier.processPose(yawDeg = yaw, pitchDeg = 0f, timestampMs = t)
            if (res != null) {
                detected = res
                break
            }
            t += 130L
        }
        assertEquals(HandGestureType.HEAD_SHAKE_NO, detected)
    }

    @Test
    fun ridingGlovesModeRelaxesFingerExtensionRatioForBulkyGloves() {
        // Build 21-point hand where index tip is 1.11x further from wrist than PIP
        // (curled slightly due to thick leather/armored glove: fails 1.16x normal, passes 1.08x glovesMode)
        val landmarks = MutableList(21) { NormalizedPoint(0.5f, 0.8f) }
        landmarks[0] = NormalizedPoint(0.5f, 0.8f)   // WRIST
        landmarks[6] = NormalizedPoint(0.5f, 0.6f)   // INDEX_PIP (dist = 0.20)
        landmarks[8] = NormalizedPoint(0.5f, 0.578f) // INDEX_TIP (dist = 0.222 -> 1.11x)

        assertFalse(FingerCountAndNoseClassifier.isFingerExtended(landmarks, 8, 6, glovesMode = false))
        assertTrue(FingerCountAndNoseClassifier.isFingerExtended(landmarks, 8, 6, glovesMode = true))
    }

    @Test
    fun cameraGestureCaptureAnalyzerAutoNamesHandSymbolsAndMotionsFromObservedFeatures() {
        // 1. Shaka sign held steady
        val shakaAnalyzer = GestureCaptureAnalyzer()
        val shakaPose = FingerPoseMask(thumb = true, index = false, middle = false, ring = false, pinky = true, nearNose = false)
        repeat(8) { idx ->
            shakaAnalyzer.recordFrameAnalyzed()
            shakaAnalyzer.recordHandObservation(shakaPose, palmX = 0.50f, palmY = 0.50f, timestampMs = 1000L + idx * 120L)
        }
        val shakaRec = shakaAnalyzer.finalizeRecording()
        assertEquals("Shaka Hold", shakaRec.suggestedName)
        assertEquals(CustomGestureKind.HAND_SYMBOL, shakaRec.recommendedKind)
        assertTrue(shakaRec.thumb && shakaRec.pinky && !shakaRec.index)

        // 2. 2-Finger Peace moving Left -> Right
        val peaceSwipe = GestureCaptureAnalyzer()
        val peacePose = FingerPoseMask(thumb = false, index = true, middle = true, ring = false, pinky = false, nearNose = false)
        val xs = listOf(0.50f, 0.40f, 0.28f, 0.36f, 0.52f, 0.68f)
        xs.forEachIndexed { idx, x ->
            peaceSwipe.recordFrameAnalyzed()
            peaceSwipe.recordHandObservation(peacePose, palmX = x, palmY = 0.50f, timestampMs = 2000L + idx * 120L)
        }
        val peaceRec = peaceSwipe.finalizeRecording()
        assertEquals("2-Finger Peace Swipe Left → Right", peaceRec.suggestedName)
        assertEquals(CustomGestureKind.HAND_MOTION, peaceRec.recommendedKind)
        assertEquals(listOf(MotionDirection.LEFT, MotionDirection.RIGHT), peaceRec.motionSequence)

        // 3. Heavy gloves optical-flow swipe up (no finger landmarks visible)
        val gloveSwipe = GestureCaptureAnalyzer()
        repeat(6) { gloveSwipe.recordFrameAnalyzed() }
        gloveSwipe.recordOpticalDirection(MotionDirection.UP)
        val gloveRec = gloveSwipe.finalizeRecording(glovesMode = true)
        assertEquals("Gloved Hand Swipe Up", gloveRec.suggestedName)
        assertEquals(CustomGestureKind.HAND_MOTION, gloveRec.recommendedKind)
        assertEquals(listOf(MotionDirection.UP), gloveRec.motionSequence)

        // 4. 1-Finger near nose -> Nose Tap
        val noseBoop = GestureCaptureAnalyzer()
        val boopPose = FingerPoseMask(thumb = false, index = true, middle = false, ring = false, pinky = false, nearNose = true)
        repeat(6) { idx ->
            noseBoop.recordFrameAnalyzed()
            noseBoop.recordHandObservation(boopPose, palmX = 0.50f, palmY = 0.42f, timestampMs = 3000L + idx * 120L)
        }
        val boopRec = noseBoop.finalizeRecording()
        assertEquals("1-Finger Nose Tap", boopRec.suggestedName)
        assertEquals(CustomGestureKind.HAND_SYMBOL, boopRec.recommendedKind)
        assertTrue(boopRec.nearNose && boopRec.index)
    }

    @Test
    fun wholeFrameMotorcycleShakeIsRejectedByHandMotionClassifierUnderDamping() {
        val classifier = HandMotionClassifier()
        classifier.ridingProfile = RidingGestureProfile(
            helmetMode = true,
            glovesMode = true,
            vibrationDamping = 0.8f
        )
        val w = 40
        val h = 30
        val frameA = ByteArray(w * h) { 40 }
        val frameB = ByteArray(w * h) { 180.toByte() } // 100% of pixels changed -> global shake!

        var t = 1000L
        repeat(8) { idx ->
            val frame = if (idx % 2 == 0) frameA else frameB
            assertNull(classifier.processFrame(frame, w, h, t))
            t += 120L
        }
    }
}

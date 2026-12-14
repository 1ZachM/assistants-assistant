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

    @Test
    fun rideMotionGuardAutoCancelsOnViolentGyroOrShockAndAutoResumesAfterCalmDelay() {
        val guard = RideMotionGuard()
        val profile = RidingGestureProfile(
            helmetMode = true,
            glovesMode = true,
            vibrationDamping = 1.45f,
            violentMotionAutoPauseEnabled = true,
            violentGyroThresholdDegPerSec = 130f,
            violentShockThresholdG = 1.5f,
            violentMotionResumeDelaySec = 1.5f
        )

        // Calm cruising -> not paused
        val calm = guard.evaluateSample(gyroDegPerSec = 25f, shockG = 0.3f, timestampMs = 1000L, profile = profile)
        assertFalse(calm.isPaused)

        // Violent off-road handlebar slam (190 deg/s) -> immediately enters pause!
        val violent = guard.evaluateSample(gyroDegPerSec = 190f, shockG = 0.6f, timestampMs = 2000L, profile = profile)
        assertTrue(violent.isPaused)
        assertTrue(violent.justEnteredPause)
        assertEquals(1, violent.pauseCount)

        // 0.8s later, calm again -> still paused waiting for full 1.5s calm interval
        val waiting = guard.evaluateSample(gyroDegPerSec = 15f, shockG = 0.2f, timestampMs = 2800L, profile = profile)
        assertTrue(waiting.isPaused)
        assertTrue(waiting.remainingResumeSec in 0.6f..0.8f)

        // Another hard impact (2.1G) at 3000ms resets the calm countdown timer!
        val shockAgain = guard.evaluateSample(gyroDegPerSec = 20f, shockG = 2.1f, timestampMs = 3000L, profile = profile)
        assertTrue(shockAgain.isPaused)
        assertFalse(shockAgain.justEnteredPause)

        // 1.0s after second shock -> still paused
        val stillWaiting = guard.evaluateSample(gyroDegPerSec = 10f, shockG = 0.1f, timestampMs = 4000L, profile = profile)
        assertTrue(stillWaiting.isPaused)

        // 1.5s after second shock -> auto-resumes immediately!
        val resumed = guard.evaluateSample(gyroDegPerSec = 10f, shockG = 0.1f, timestampMs = 4500L, profile = profile)
        assertFalse(resumed.isPaused)
        assertTrue(resumed.justResumed)
    }

    @Test
    fun offRoadCalibratorDistinguishesSmoothStreetFromViolentSingleTrackAndCalculatesTailoredProfile() {
        // 1. Smooth street ride
        val street = OffRoadRideCalibrator()
        var t = 1000L
        repeat(100) { idx ->
            street.recordSample(
                gyroDegPerSec = 18f + (idx % 7) * 3f,
                shockG = 0.18f + (idx % 5) * 0.04f,
                timestampMs = t
            )
            t += 100L
        }
        val streetRec = street.calculateRecommendation()
        assertTrue("Expected street damping <= 0.80, got ${streetRec.recommendedDamping}", streetRec.recommendedDamping <= 0.80f)
        assertTrue(streetRec.recommendedResumeDelaySec <= 1.5f)

        // 2. Violent off-road trail / washboard & whoops ride
        val trail = OffRoadRideCalibrator()
        t = 10_000L
        repeat(120) { idx ->
            val isWhoopHit = idx % 10 == 0
            trail.recordSample(
                gyroDegPerSec = if (isWhoopHit) 230f else 105f + (idx % 9) * 6f,
                shockG = if (isWhoopHit) 2.6f else 1.05f + (idx % 6) * 0.12f,
                timestampMs = t
            )
            t += 100L
        }
        val trailRec = trail.calculateRecommendation()
        assertTrue("Expected off-road damping >= 1.25, got ${trailRec.recommendedDamping}", trailRec.recommendedDamping >= 1.25f)
        assertTrue("Expected damping <= 2.0", trailRec.recommendedDamping <= 2.0f)
        assertTrue("Expected resume delay >= 2.0s for frequent bursts, got ${trailRec.recommendedResumeDelaySec}", trailRec.recommendedResumeDelaySec >= 2.0f)
        assertTrue(trailRec.terrainLabel.contains("Off-Road", ignoreCase = true))
    }

    @Test
    fun extremeOffRoadDampingRejectsTwoFrameConsecutiveViolentJolts() {
        val classifier = FaceHeadGestureClassifier()
        classifier.ridingProfile = RidingGestureProfile(
            helmetMode = true,
            glovesMode = true,
            vibrationDamping = 1.60f // 160% Motorcycle Off-Road -> 5-sample median
        )
        // Two consecutive frames violently jolted (+32, +30) then back to center — 5-sample median eliminates both!
        val violentBumps = listOf(0f, 1f, 32f, 30f, -1f, 0f, -29f, -28f, 1f, 0f)
        var t = 1000L
        for (yaw in violentBumps) {
            assertNull(classifier.processPose(yawDeg = yaw, pitchDeg = 0f, timestampMs = t))
            t += 120L
        }
    }
}

package com.assistant.gemini.gesture

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAndFingerGestureTest {

    @Test
    fun detectsHeadShakeSideToSideAsNoAndHeadNodUpDownAsYes() {
        val shakeClassifier = FaceHeadGestureClassifier(cooldownMs = 1500L)
        val shakeYaws = listOf(0f, -15f, 14f, -12f)
        var shakeResult: HandGestureType? = null
        shakeYaws.forEachIndexed { i, yaw ->
            val res = shakeClassifier.processPose(yawDeg = yaw, pitchDeg = 1f, timestampMs = 1000L + i * 150L)
            if (res != null && shakeResult == null) shakeResult = res
        }
        assertEquals(HandGestureType.HEAD_SHAKE_NO, shakeResult)

        // Immediately inside cooldown must be suppressed
        assertNull(shakeClassifier.processPose(yawDeg = 18f, pitchDeg = 0f, timestampMs = 1600L))

        val nodClassifier = FaceHeadGestureClassifier(cooldownMs = 1500L)
        val nodPitches = listOf(0f, -12f, 10f, -8f)
        var nodResult: HandGestureType? = null
        nodPitches.forEachIndexed { i, pitch ->
            val res = nodClassifier.processPose(yawDeg = 1f, pitchDeg = pitch, timestampMs = 2000L + i * 150L)
            if (res != null && nodResult == null) nodResult = res
        }
        assertEquals(HandGestureType.HEAD_NOD_YES, nodResult)
    }

    @Test
    fun counts1Through5ExtendedFingersAndDetectsOneFingerNoseTouch() {
        for (expected in 1..5) {
            val lms = syntheticHand(
                thumbUp = expected == 5,
                indexUp = expected >= 1,
                middleUp = expected >= 2,
                ringUp = expected >= 3,
                pinkyUp = expected >= 4
            )
            assertEquals("Expected $expected fingers", expected, FingerCountAndNoseClassifier.countExtendedFingers(lms))
        }

        // 1-Finger Nose Touch ("Boop") when index tip is right over the nose landmark
        val oneFinger = syntheticHand(
            thumbUp = false,
            indexUp = true,
            middleUp = false,
            ringUp = false,
            pinkyUp = false
        )
        val indexTip = oneFinger[8]
        val noseNear = NoseFaceAnchor(nose = NormalizedPoint(indexTip.x + 0.01f, indexTip.y + 0.01f), faceWidthNorm = 0.25f)
        assertTrue(FingerCountAndNoseClassifier.isOneFingerTouchingNose(oneFinger, noseNear))

        // Temporal hold requires 3 steady frames before firing
        val classifier = FingerCountAndNoseClassifier(holdFramesRequired = 3, cooldownMs = 2000L)
        assertNull(classifier.processLandmarks(oneFinger, noseNear, 1000L))
        assertNull(classifier.processLandmarks(oneFinger, noseNear, 1150L))
        assertEquals(HandGestureType.NOSE_TOUCH_BOOP, classifier.processLandmarks(oneFinger, noseNear, 1300L))

        // Far nose -> normal 1 finger held up
        val noseFar = NoseFaceAnchor(nose = NormalizedPoint(0.95f, 0.95f), faceWidthNorm = 0.25f)
        assertFalse(FingerCountAndNoseClassifier.isOneFingerTouchingNose(oneFinger, noseFar))
        assertEquals(HandGestureType.FINGERS_1, FingerCountAndNoseClassifier.classifySingleFrame(oneFinger, noseFar))
    }

    @Test
    fun gesturePowerModeGatesCameraCorrectlyForFastSlowAndNoCharging() {
        val unplugged = FastChargerMonitor.evaluateFastCharging(
            plugged = 0,
            batteryStatus = BatteryManager.BATTERY_STATUS_DISCHARGING,
            voltageMv = 4000,
            maxChargingCurrentUa = 0,
            maxChargingVoltageUv = 0,
            liveCurrentUa = 0
        )
        val slowUsb = FastChargerMonitor.evaluateFastCharging(
            plugged = BatteryManager.BATTERY_PLUGGED_USB,
            batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
            voltageMv = 4100,
            maxChargingCurrentUa = 500_000,
            maxChargingVoltageUv = 5_000_000,
            liveCurrentUa = 450_000
        )
        val fastPd = FastChargerMonitor.evaluateFastCharging(
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
            voltageMv = 4200,
            maxChargingCurrentUa = 3_000_000,
            maxChargingVoltageUv = 9_000_000,
            liveCurrentUa = 3_500_000
        )

        // FAST_CHARGING_ONLY
        assertFalse(FastChargerMonitor.shouldAllowCamera(unplugged, GesturePowerMode.FAST_CHARGING_ONLY))
        assertFalse(FastChargerMonitor.shouldAllowCamera(slowUsb, GesturePowerMode.FAST_CHARGING_ONLY))
        assertTrue(FastChargerMonitor.shouldAllowCamera(fastPd, GesturePowerMode.FAST_CHARGING_ONLY))

        // SLOW_OR_FAST_CHARGING
        assertFalse(FastChargerMonitor.shouldAllowCamera(unplugged, GesturePowerMode.SLOW_OR_FAST_CHARGING))
        assertTrue(FastChargerMonitor.shouldAllowCamera(slowUsb, GesturePowerMode.SLOW_OR_FAST_CHARGING))
        assertTrue(FastChargerMonitor.shouldAllowCamera(fastPd, GesturePowerMode.SLOW_OR_FAST_CHARGING))

        // NO_CHARGING_REQUIRED
        assertTrue(FastChargerMonitor.shouldAllowCamera(unplugged, GesturePowerMode.NO_CHARGING_REQUIRED))
        assertTrue(FastChargerMonitor.shouldAllowCamera(slowUsb, GesturePowerMode.NO_CHARGING_REQUIRED))
        assertTrue(FastChargerMonitor.shouldAllowCamera(fastPd, GesturePowerMode.NO_CHARGING_REQUIRED))
    }

    /**
     * Builds a 21-point upright hand skeleton centered at (0.5, 0.8) wrist.
     */
    private fun syntheticHand(
        thumbUp: Boolean,
        indexUp: Boolean,
        middleUp: Boolean,
        ringUp: Boolean,
        pinkyUp: Boolean
    ): List<NormalizedPoint> {
        val pts = MutableList(21) { NormalizedPoint(0.5f, 0.8f) }
        pts[0] = NormalizedPoint(0.50f, 0.80f) // Wrist

        // Thumb (1..4)
        pts[1] = NormalizedPoint(0.44f, 0.74f)
        pts[2] = NormalizedPoint(0.41f, 0.67f)
        pts[3] = NormalizedPoint(0.39f, 0.61f)
        pts[4] = if (thumbUp) NormalizedPoint(0.28f, 0.54f) else NormalizedPoint(0.46f, 0.62f)

        // Index (5..8)
        pts[5] = NormalizedPoint(0.44f, 0.60f)
        pts[6] = NormalizedPoint(0.44f, 0.50f)
        pts[7] = NormalizedPoint(0.44f, 0.42f)
        pts[8] = if (indexUp) NormalizedPoint(0.44f, 0.34f) else NormalizedPoint(0.44f, 0.64f)

        // Middle (9..12)
        pts[9] = NormalizedPoint(0.50f, 0.58f)
        pts[10] = NormalizedPoint(0.50f, 0.48f)
        pts[11] = NormalizedPoint(0.50f, 0.40f)
        pts[12] = if (middleUp) NormalizedPoint(0.50f, 0.31f) else NormalizedPoint(0.50f, 0.63f)

        // Ring (13..16)
        pts[13] = NormalizedPoint(0.56f, 0.60f)
        pts[14] = NormalizedPoint(0.56f, 0.50f)
        pts[15] = NormalizedPoint(0.56f, 0.42f)
        pts[16] = if (ringUp) NormalizedPoint(0.56f, 0.34f) else NormalizedPoint(0.56f, 0.64f)

        // Pinky (17..20)
        pts[17] = NormalizedPoint(0.62f, 0.63f)
        pts[18] = NormalizedPoint(0.62f, 0.54f)
        pts[19] = NormalizedPoint(0.62f, 0.47f)
        pts[20] = if (pinkyUp) NormalizedPoint(0.62f, 0.40f) else NormalizedPoint(0.62f, 0.66f)

        return pts
    }
}

package com.assistant.gemini.gesture

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandMotionAndChargerTest {

    @Test
    fun fastChargerEvaluationRequiresFastChargerAndRejectsUnpluggedOrSlowUsb() {
        val unplugged = FastChargerMonitor.evaluateFastCharging(
            plugged = 0,
            batteryStatus = BatteryManager.BATTERY_STATUS_DISCHARGING,
            voltageMv = 4000,
            maxChargingCurrentUa = 0,
            maxChargingVoltageUv = 0,
            liveCurrentUa = 0
        )
        assertFalse(unplugged.isPluggedIn)
        assertFalse(unplugged.isFastCharging)

        // Standard 5V / 0.5A PC USB port = 2.5W -> NOT fast charging
        val slowUsb = FastChargerMonitor.evaluateFastCharging(
            plugged = BatteryManager.BATTERY_PLUGGED_USB,
            batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
            voltageMv = 4100,
            maxChargingCurrentUa = 500_000,
            maxChargingVoltageUv = 5_000_000,
            liveCurrentUa = 450_000
        )
        assertTrue(slowUsb.isPluggedIn)
        assertFalse(slowUsb.isFastCharging)

        // USB-PD 9V / 3A AC charger = 27W -> FAST charging
        val fastPd = FastChargerMonitor.evaluateFastCharging(
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
            voltageMv = 4200,
            maxChargingCurrentUa = 3_000_000,
            maxChargingVoltageUv = 9_000_000,
            liveCurrentUa = 3_500_000
        )
        assertTrue(fastPd.isPluggedIn)
        assertTrue(fastPd.isFastCharging)
        assertTrue(fastPd.estimatedWatts >= 20f)

        // 15W Fast Wireless Pad -> FAST charging
        val fastWireless = FastChargerMonitor.evaluateFastCharging(
            plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS,
            batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
            voltageMv = 4200,
            maxChargingCurrentUa = 1_670_000,
            maxChargingVoltageUv = 9_000_000,
            liveCurrentUa = 2_800_000
        )
        assertTrue(fastWireless.isFastCharging)
    }

    @Test
    fun detectsSwipeUpAndEnforcesCooldown() {
        val w = 40
        val h = 30
        val classifier = HandMotionClassifier(cooldownMs = 1500L)

        // Baseline dark frame
        assertNull(classifier.processFrame(blankFrame(w, h), w, h, 1000L))

        // Bright hand block moving steadily UP (y: 22 -> 15 -> 7 -> 2)
        val ys = listOf(22, 15, 7, 2)
        var detected: HandGestureType? = null
        ys.forEachIndexed { idx, yTop ->
            val res = classifier.processFrame(
                frameWithBlock(w, h, xStart = 12, yStart = yTop, bw = 16, bh = 8),
                w,
                h,
                1100L + idx * 110L
            )
            if (res != null && detected == null) detected = res
        }
        assertEquals(HandGestureType.SWIPE_UP, detected)

        // Immediate motion within cooldown must be suppressed
        assertNull(
            classifier.processFrame(
                frameWithBlock(w, h, xStart = 12, yStart = 20, bw = 16, bh = 8),
                w,
                h,
                1600L
            )
        )
    }

    @Test
    fun detectsSwipeLeftAndCenteredWave() {
        val w = 40
        val h = 30
        val swipeClassifier = HandMotionClassifier(cooldownMs = 1500L)
        swipeClassifier.processFrame(blankFrame(w, h), w, h, 1000L)

        var swipeDetected: HandGestureType? = null
        listOf(30, 20, 10, 2).forEachIndexed { idx, xLeft ->
            val res = swipeClassifier.processFrame(
                frameWithBlock(w, h, xStart = xLeft, yStart = 10, bw = 8, bh = 12),
                w,
                h,
                1100L + idx * 100L
            )
            if (res != null && swipeDetected == null) swipeDetected = res
        }
        assertEquals(HandGestureType.SWIPE_LEFT, swipeDetected)

        // Centered hand wave: alternating high-motion frames centered in the frame
        val waveClassifier = HandMotionClassifier(cooldownMs = 1500L)
        waveClassifier.processFrame(blankFrame(w, h), w, h, 2000L)
        var waveDetected: HandGestureType? = null
        for (i in 0 until 5) {
            val frame = if (i % 2 == 0) {
                frameWithBlock(w, h, xStart = 8, yStart = 5, bw = 24, bh = 20)
            } else {
                blankFrame(w, h)
            }
            val res = waveClassifier.processFrame(frame, w, h, 2100L + i * 100L)
            if (res != null && waveDetected == null) waveDetected = res
        }
        assertEquals(HandGestureType.WAVE_TRIGGER, waveDetected)
    }

    private fun blankFrame(w: Int, h: Int): ByteArray = ByteArray(w * h) { 20.toByte() }

    private fun frameWithBlock(w: Int, h: Int, xStart: Int, yStart: Int, bw: Int, bh: Int): ByteArray {
        val data = blankFrame(w, h)
        for (y in yStart until (yStart + bh).coerceAtMost(h)) {
            for (x in xStart until (xStart + bw).coerceAtMost(w)) {
                data[y * w + x] = 220.toByte()
            }
        }
        return data
    }
}

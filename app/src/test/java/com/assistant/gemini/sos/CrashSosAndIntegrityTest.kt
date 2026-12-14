package com.assistant.gemini.sos

import com.assistant.gemini.gesture.MeasurementStatus
import com.assistant.gemini.gesture.TelemetrySecurityPolicy
import com.assistant.gemini.gesture.VehicleTelemetryBridge
import com.assistant.gemini.gesture.VehicleTelemetryPacket
import com.assistant.gemini.ui.SettingsSectionId
import com.assistant.gemini.ui.SettingsSectionOrderHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashSosAndIntegrityTest {
    private val cfg = CrashSosConfig(enabled = true)
    private val V = MeasurementStatus.VALID

    private fun feed(d: CrashSosDetector, from: Long, to: Long, g: Float, s: Float, step: Long = 100L): CrashSosEvaluation? {
        var t = from
        var last: CrashSosEvaluation? = null
        while (t <= to) {
            val e = d.evaluateSample(g, V, s, V, t, cfg)
            if (e.justTriggeredSos) return e
            last = e
            t += step
        }
        return last
    }

    @Test fun impactThenStillnessTriggers() {
        val d = CrashSosDetector()
        feed(d, 0, 1000, 20f, 0.05f)
        d.evaluateSample(500f, V, 9f, V, 1100, cfg)
        val e = feed(d, 1200, 1200L + 15_000, 2f, 0.02f)
        assertTrue(e!!.justTriggeredSos)
    }

    @Test fun ridingAwayAfterBumpDoesNotTrigger() {
        val d = CrashSosDetector()
        d.evaluateSample(500f, V, 9f, V, 1000, cfg)
        val e = feed(d, 1100, 30_000, 60f, 0.8f)
        assertFalse(e!!.justTriggeredSos)
    }

    @Test fun missingOrInvalidNeverTriggers() {
        val d = CrashSosDetector()
        var t = 0L
        repeat(300) {
            val e = d.evaluateSample(null, MeasurementStatus.MISSING, null, MeasurementStatus.STALE, t, cfg)
            assertFalse(e.justTriggeredSos); t += 100
        }
    }

    @Test fun disabledNeverTriggers() {
        val d = CrashSosDetector()
        val off = CrashSosConfig(enabled = false)
        d.evaluateSample(900f, V, 20f, V, 0, off)
        val e = d.evaluateSample(0f, V, 0f, V, 20_000, off)
        assertFalse(e.justTriggeredSos)
    }

    @Test fun telemetryValidation() {
        val now = 1_000_000L
        fun p(speed: Float? = 50f, ts: Long = now, token: String = "", src: String = "Bike") =
            VehicleTelemetryPacket(speedKph = speed, timestampMs = ts, authToken = token, sourceName = src)
        val open = TelemetrySecurityPolicy()
        assertTrue(VehicleTelemetryBridge.validatePacket(p(), open, now).accepted)
        assertFalse(VehicleTelemetryBridge.validatePacket(p(speed = Float.NaN), open, now).accepted)
        assertFalse(VehicleTelemetryBridge.validatePacket(p(speed = 900f), open, now).accepted)
        assertFalse(VehicleTelemetryBridge.validatePacket(p(ts = now + 60_000), open, now).accepted)
        assertFalse(VehicleTelemetryBridge.validatePacket(p(ts = now - 60_000), open, now).accepted)
        val auth = TelemetrySecurityPolicy(requiredAuthToken = "secret")
        assertFalse(VehicleTelemetryBridge.validatePacket(p(token = "bad"), auth, now).accepted)
        assertTrue(VehicleTelemetryBridge.validatePacket(p(token = "secret"), auth, now).accepted)
        val allow = TelemetrySecurityPolicy(allowedSourceNames = setOf("Bike"))
        assertFalse(VehicleTelemetryBridge.validatePacket(p(src = "Evil"), allow, now).accepted)
        assertTrue(VehicleTelemetryBridge.validatePacket(p(src = "bike"), allow, now).accepted)
    }

    @Test fun sectionOrderHelper() {
        val n = SettingsSectionOrderHelper.normalize(listOf("TASKER", "bogus", "CRASH_SOS"))
        assertEquals(SettingsSectionId.entries.size, n.size)
        assertEquals(SettingsSectionId.TASKER, n[0])
        val up = SettingsSectionOrderHelper.moveUp(n, SettingsSectionId.CRASH_SOS)
        assertEquals(SettingsSectionId.CRASH_SOS, up[0])
        val down = SettingsSectionOrderHelper.moveDown(up, SettingsSectionId.CRASH_SOS)
        assertEquals(n, down)
    }
}

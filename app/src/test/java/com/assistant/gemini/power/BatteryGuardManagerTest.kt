package com.assistant.gemini.power

import android.os.BatteryManager
import com.assistant.gemini.gesture.FastChargerMonitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryGuardManagerTest {

    @Test
    fun activatesAtOrBelowCutoffWhenUnpluggedAndUsesHysteresisToRelease() {
        // Above cutoff (25% > 20%) -> standby
        assertFalse(
            BatteryGuardManager.shouldActivateBatteryGuard(
                enabled = true,
                batteryPercent = 25,
                isPluggedIn = false,
                thresholdPercent = 20,
                currentlyActive = false
            )
        )

        // At cutoff (20% <= 20%) -> activates!
        assertTrue(
            BatteryGuardManager.shouldActivateBatteryGuard(
                enabled = true,
                batteryPercent = 20,
                isPluggedIn = false,
                thresholdPercent = 20,
                currentlyActive = false
            )
        )

        // Hysteresis: stays active at 24% (< 20 + 5)
        assertTrue(
            BatteryGuardManager.shouldActivateBatteryGuard(
                enabled = true,
                batteryPercent = 24,
                isPluggedIn = false,
                thresholdPercent = 20,
                currentlyActive = true
            )
        )

        // Releases at 25% (>= 20 + 5)
        assertFalse(
            BatteryGuardManager.shouldActivateBatteryGuard(
                enabled = true,
                batteryPercent = 25,
                isPluggedIn = false,
                thresholdPercent = 20,
                currentlyActive = true
            )
        )
    }

    @Test
    fun neverActivatesWhenPluggedInOrDisabled() {
        assertFalse(
            BatteryGuardManager.shouldActivateBatteryGuard(
                enabled = true,
                batteryPercent = 8,
                isPluggedIn = true,
                thresholdPercent = 25,
                currentlyActive = true
            )
        )
        assertFalse(
            BatteryGuardManager.shouldActivateBatteryGuard(
                enabled = false,
                batteryPercent = 5,
                isPluggedIn = false,
                thresholdPercent = 30,
                currentlyActive = false
            )
        )
    }

    @Test
    fun fastChargerEvaluationPreservesBatteryPercentInStatus() {
        val unplugged = FastChargerMonitor.evaluateFastCharging(
            plugged = 0,
            batteryStatus = BatteryManager.BATTERY_STATUS_DISCHARGING,
            voltageMv = 3850,
            maxChargingCurrentUa = -1,
            maxChargingVoltageUv = -1,
            liveCurrentUa = -450_000,
            batteryPercent = 18
        )
        assertEquals(18, unplugged.batteryPercent)
        assertFalse(unplugged.isPluggedIn)
        assertTrue(unplugged.statusLabel.contains("18%"))
    }
}

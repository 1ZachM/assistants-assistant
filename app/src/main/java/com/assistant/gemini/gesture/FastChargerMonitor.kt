package com.assistant.gemini.gesture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

data class FastChargerStatus(
    val isPluggedIn: Boolean = false,
    val isFastCharging: Boolean = false,
    val estimatedWatts: Float = 0f,
    val batteryPercent: Int = 100,
    val statusLabel: String = "Unplugged"
)

/**
 * Monitors Android battery & charger telemetry to enforce front-camera gesture power modes
 * and Low-Battery Auto-Shutoff (Battery Guard).
 */
class FastChargerMonitor(private val context: Context) {

    private val _status = MutableStateFlow(FastChargerStatus())
    val status: StateFlow<FastChargerStatus> = _status.asStateFlow()

    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            refreshNow(intent)
        }
    }

    fun start() {
        if (registered) {
            refreshNow(null)
            return
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        val sticky = runCatching { context.registerReceiver(receiver, filter) }.getOrNull()
        registered = true
        refreshNow(sticky)
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    fun refreshNow(batteryIntent: Intent? = null): FastChargerStatus {
        val intent = batteryIntent ?: runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPercent = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            100
        }
        // Hidden/standard Android BatteryManager extras populated by Pixel & modern OEMs:
        val maxChargingCurrentUa = intent?.getIntExtra("max_charging_current", -1) ?: -1
        val maxChargingVoltageUv = intent?.getIntExtra("max_charging_voltage", -1) ?: -1

        val bm = runCatching { context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager }.getOrNull()
        val liveCurrentUa = runCatching {
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        }.getOrDefault(0)

        val evaluated = evaluateFastCharging(
            plugged = plugged,
            batteryStatus = status,
            voltageMv = voltageMv,
            maxChargingCurrentUa = maxChargingCurrentUa,
            maxChargingVoltageUv = maxChargingVoltageUv,
            liveCurrentUa = liveCurrentUa,
            batteryPercent = batteryPercent
        )
        _status.value = evaluated
        return evaluated
    }

    companion object {
        const val FAST_CHARGE_WATTS_THRESHOLD = 10.0f

        /**
         * Determines whether the front camera gesture service is allowed to run under the
         * user's selected [GesturePowerMode] (Fast Charging Only, Slow + Fast Charging, or Battery).
         */
        fun shouldAllowCamera(status: FastChargerStatus, mode: GesturePowerMode): Boolean = when (mode) {
            GesturePowerMode.FAST_CHARGING_ONLY -> status.isFastCharging
            GesturePowerMode.SLOW_OR_FAST_CHARGING -> status.isPluggedIn
            GesturePowerMode.NO_CHARGING_REQUIRED -> true
        }

        /**
         * Pure evaluation function (unit-testable) determining whether the device is on a fast charger.
         *
         * Rules:
         * 1. Must be plugged in AND charging (or full while plugged into fast AC/PD/wireless charger).
         * 2. Standard 5V/0.5A-1A USB PC port (~2.5W-5W) is NOT fast charging.
         * 3. Negotiated charger power (`max_charging_current * max_charging_voltage`) >= 12W OR
         *    live battery power >= 10W OR AC/Wireless charger with >= 2A / >= 9V counts as fast charging.
         */
        fun evaluateFastCharging(
            plugged: Int,
            batteryStatus: Int,
            voltageMv: Int,
            maxChargingCurrentUa: Int,
            maxChargingVoltageUv: Int,
            liveCurrentUa: Int,
            batteryPercent: Int = 100
        ): FastChargerStatus {
            val clampedPct = batteryPercent.coerceIn(0, 100)
            val isPlugged = plugged != 0
            if (!isPlugged) {
                return FastChargerStatus(
                    isPluggedIn = false,
                    isFastCharging = false,
                    estimatedWatts = 0f,
                    batteryPercent = clampedPct,
                    statusLabel = "Unplugged · $clampedPct%"
                )
            }

            val isAcOrWireless = (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 ||
                (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0

            val negotiatedWatts: Float = if (maxChargingCurrentUa > 0 && maxChargingVoltageUv > 0) {
                (maxChargingCurrentUa.toDouble() / 1_000_000.0 * (maxChargingVoltageUv.toDouble() / 1_000_000.0)).toFloat()
            } else {
                0f
            }

            val liveWatts: Float = if (voltageMv > 0 && liveCurrentUa != 0) {
                val amps = abs(liveCurrentUa.toDouble()) / 1_000_000.0
                val volts = voltageMv.toDouble() / 1_000.0
                (amps * volts).toFloat()
            } else {
                0f
            }

            val bestWatts = maxOf(negotiatedWatts, liveWatts)
            val isChargingOrFull = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
                batteryStatus == BatteryManager.BATTERY_STATUS_FULL ||
                batteryStatus == -1

            val highVoltageNegotiated = maxChargingVoltageUv >= 8_500_000 // USB-PD / QC 9V+
            val highCurrentNegotiated = maxChargingCurrentUa >= 2_400_000 // >= 2.4A (12W+ at 5V)
            val fastDetected = isChargingOrFull && (
                negotiatedWatts >= 11.5f ||
                    liveWatts >= FAST_CHARGE_WATTS_THRESHOLD ||
                    (isAcOrWireless && (highVoltageNegotiated || highCurrentNegotiated))
                )

            val label = when {
                fastDetected && bestWatts >= 1f ->
                    String.format(java.util.Locale.US, "Fast Charging (%.0fW · %d%%) ✓", bestWatts, clampedPct)
                fastDetected ->
                    "Fast Charging ($clampedPct%) ✓"
                bestWatts >= 1f ->
                    String.format(java.util.Locale.US, "Slow Charger (%.1fW · %d%%)", bestWatts, clampedPct)
                else ->
                    "Slow USB / Standard Charger ($clampedPct%)"
            }

            return FastChargerStatus(
                isPluggedIn = true,
                isFastCharging = fastDetected,
                estimatedWatts = bestWatts,
                batteryPercent = clampedPct,
                statusLabel = label
            )
        }
    }
}

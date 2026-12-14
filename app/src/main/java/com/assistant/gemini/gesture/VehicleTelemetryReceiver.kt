package com.assistant.gemini.gesture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.assistant.gemini.diagnostics.AppLogger

/**
 * Open BroadcastReceiver allowing motorcycle onboard computers, OBD-II / CAN-bus bridges,
 * DMD2 / Carpe Iter apps, or Tasker profiles to push real-time vehicle motion telemetry into
 * [VehicleTelemetryBridge].
 *
 * Intent Action: `com.assistant.gemini.ACTION_VEHICLE_TELEMETRY`
 * Supported Extras (Float, Double, Int, or numeric String):
 * - `speed_kph` or `speed_mph` (automatically converted to km/h)
 * - `lean_angle_deg`
 * - `gyro_deg_s`
 * - `shock_g`
 * - `rpm`
 * - `gear`
 * - `source_name` (String, e.g. `"KTM CAN-Bus"`, `"OBDLink MX+"`, `"Tasker"`)
 * - `timestamp_ms` (Long, optional; defaults to current time)
 */
class VehicleTelemetryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != VehicleTelemetryBridge.ACTION_VEHICLE_TELEMETRY) return
        val packet = parseIntent(intent) ?: return
        VehicleTelemetryBridge.ingest(packet)
    }

    companion object {
        private const val MPH_TO_KPH = 1.609344f

        fun parseIntent(intent: Intent, nowMs: Long = System.currentTimeMillis()): VehicleTelemetryPacket? {
            val extras = intent.extras ?: return null
            val speedKph = readFloatExtra(extras, "speed_kph")
                ?: readFloatExtra(extras, "speed_mph")?.let { it * MPH_TO_KPH }
            val leanAngle = readFloatExtra(extras, "lean_angle_deg")
            val gyro = readFloatExtra(extras, "gyro_deg_s")
            val shock = readFloatExtra(extras, "shock_g")
            val rpm = readIntExtra(extras, "rpm")
            val gear = readIntExtra(extras, "gear")
            val sourceName = extras.getString("source_name")?.trim().orEmpty().ifBlank { "Bike Computer" }
            val timestamp = extras.getLong("timestamp_ms", nowMs).takeIf { it > 0L } ?: nowMs

            if (speedKph == null && leanAngle == null && gyro == null && shock == null && rpm == null && gear == null) {
                AppLogger.warn("VehicleTelemetry", "Ignored empty telemetry broadcast from '$sourceName'.")
                return null
            }

            return VehicleTelemetryPacket(
                speedKph = speedKph?.coerceAtLeast(0f),
                leanAngleDeg = leanAngle,
                gyroDegPerSec = gyro?.coerceAtLeast(0f),
                shockG = shock?.coerceAtLeast(0f),
                rpm = rpm,
                gear = gear,
                sourceName = sourceName,
                timestampMs = timestamp
            )
        }

        private fun readFloatExtra(extras: android.os.Bundle, key: String): Float? {
            if (!extras.containsKey(key)) return null
            @Suppress("DEPRECATION")
            return when (val v = extras.get(key)) {
                is Float -> v
                is Double -> v.toFloat()
                is Int -> v.toFloat()
                is Long -> v.toFloat()
                is String -> v.trim().toFloatOrNull()
                else -> null
            }
        }

        private fun readIntExtra(extras: android.os.Bundle, key: String): Int? {
            if (!extras.containsKey(key)) return null
            @Suppress("DEPRECATION")
            return when (val v = extras.get(key)) {
                is Int -> v
                is Long -> v.toInt()
                is Float -> v.toInt()
                is Double -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            }
        }
    }
}

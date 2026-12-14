package com.assistant.gemini.gesture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.diagnostics.AppLogger

/**
 * Open BroadcastReceiver allowing motorcycle onboard computers, OBD-II / CAN-bus bridges,
 * DMD2 / Carpe Iter apps, or Tasker profiles to push real-time vehicle motion telemetry into
 * [VehicleTelemetryBridge].
 *
 * Intent Action: `com.assistant.gemini.ACTION_VEHICLE_TELEMETRY`
 * Supported Extras (Float, Double, Int, or numeric String):
 * - `speed_kph` or `speed_mph` (automatically converted to km/h)
 * - `lean_angle_deg` (`-85..85`)
 * - `gyro_deg_s` (`0..2000`)
 * - `shock_g` (`0..30`)
 * - `rpm` (`0..25000`)
 * - `gear` (`-1..8`)
 * - `source_name` (String, e.g. `"KTM CAN-Bus"`, `"OBDLink MX+"`, `"Tasker"`)
 * - `auth_token` (Optional shared secret matching Settings if telemetry authentication is enabled)
 * - `timestamp_ms` (Long, optional; future or stale timestamps are rejected)
 */
class VehicleTelemetryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != VehicleTelemetryBridge.ACTION_VEHICLE_TELEMETRY) return
        val app = context.applicationContext as? AssistantApp
        if (app != null) {
            VehicleTelemetryBridge.setSecurityPolicy(
                TelemetrySecurityPolicy(
                    requiredAuthToken = app.preferences.telemetryAuthToken,
                    allowedSourceNames = app.preferences.telemetryAllowedSources
                )
            )
        }
        val nowMs = System.currentTimeMillis()
        val packet = parseIntent(intent, nowMs) ?: return
        val result = VehicleTelemetryBridge.ingest(packet, nowMs = nowMs)
        if (!result.accepted) {
            AppLogger.warn(
                "VehicleTelemetry",
                "Rejected telemetry packet from '${packet.sourceName}': ${result.rejectionReason}"
            )
        }
    }

    companion object {
        private const val MPH_TO_KPH = 1.609344f

        fun parseIntent(intent: Intent, nowMs: Long = System.currentTimeMillis()): VehicleTelemetryPacket? {
            val extras = intent.extras ?: return null
            // Preserve raw numeric values (including negative/NaN/Infinity) so VehicleTelemetryBridge.validatePacket
            // explicitly rejects & logs malformed inputs instead of silently clamping them into valid readings!
            val speedKph = readFloatExtra(extras, "speed_kph")
                ?: readFloatExtra(extras, "speed_mph")?.let { it * MPH_TO_KPH }
            val leanAngle = readFloatExtra(extras, "lean_angle_deg")
            val gyro = readFloatExtra(extras, "gyro_deg_s")
            val shock = readFloatExtra(extras, "shock_g")
            val rpm = readIntExtra(extras, "rpm")
            val gear = readIntExtra(extras, "gear")
            val sourceName = extras.getString("source_name")?.trim().orEmpty().ifBlank { "Bike Computer" }
            val authToken = extras.getString("auth_token")?.trim().orEmpty()
            val timestamp = if (extras.containsKey("timestamp_ms")) {
                readLongExtra(extras, "timestamp_ms") ?: -1L
            } else {
                nowMs
            }

            if (speedKph == null && leanAngle == null && gyro == null && shock == null && rpm == null && gear == null) {
                AppLogger.warn("VehicleTelemetry", "Ignored empty telemetry broadcast from '$sourceName'.")
                return null
            }

            return VehicleTelemetryPacket(
                speedKph = speedKph,
                leanAngleDeg = leanAngle,
                gyroDegPerSec = gyro,
                shockG = shock,
                rpm = rpm,
                gear = gear,
                sourceName = sourceName,
                timestampMs = timestamp,
                authToken = authToken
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
                is String -> v.trim().toFloatOrNull() ?: Float.NaN
                else -> Float.NaN
            }
        }

        private fun readIntExtra(extras: android.os.Bundle, key: String): Int? {
            if (!extras.containsKey(key)) return null
            @Suppress("DEPRECATION")
            return when (val v = extras.get(key)) {
                is Int -> v
                is Long -> v.toInt()
                is Float -> if (v.isFinite()) v.toInt() else Int.MIN_VALUE
                is Double -> if (v.isFinite()) v.toInt() else Int.MIN_VALUE
                is String -> v.trim().toIntOrNull() ?: Int.MIN_VALUE
                else -> Int.MIN_VALUE
            }
        }

        private fun readLongExtra(extras: android.os.Bundle, key: String): Long? {
            if (!extras.containsKey(key)) return null
            @Suppress("DEPRECATION")
            return when (val v = extras.get(key)) {
                is Long -> v
                is Int -> v.toLong()
                is Double -> if (v.isFinite()) v.toLong() else -1L
                is String -> v.trim().toLongOrNull() ?: -1L
                else -> -1L
            }
        }
    }
}

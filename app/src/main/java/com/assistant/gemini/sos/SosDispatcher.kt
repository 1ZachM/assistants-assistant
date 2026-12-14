package com.assistant.gemini.sos

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.R
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SosDispatchReport(
    val messageBody: String,
    val channelsAttempted: List<String>,
    val channelsSucceeded: List<String>,
    val errors: List<String>
)

/**
 * Dispatches emergency SOS notifications with GPS coordinates and impact telemetry over all
 * configured channels (Direct SMS if permitted, Telegram contact, Tasker emergency task, and
 * high-priority device notification).
 */
object SosDispatcher {

    private const val CHANNEL_ID = "crash_sos_alert_channel"
    private const val NOTIFICATION_ID = 4911

    fun buildSosMessage(
        config: CrashSosConfig,
        peakShockG: Float,
        peakGyroDegS: Float,
        location: Location?,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMs))
        val base = config.customSosMessage.trim().ifBlank { CrashSosConfig.DEFAULT_SOS_MESSAGE }
        val locText = if (location != null) {
            String.format(
                Locale.US,
                "GPS: %.6f, %.6f (https://maps.google.com/?q=%.6f,%.6f)",
                location.latitude,
                location.longitude,
                location.latitude,
                location.longitude
            )
        } else {
            "GPS: Unavailable"
        }
        return String.format(
            Locale.US,
            "%s\nTime: %s\nImpact: %.1fG / %.0f°/s\n%s",
            base,
            stamp,
            peakShockG,
            peakGyroDegS,
            locText
        )
    }

    suspend fun dispatchSos(
        context: Context,
        config: CrashSosConfig,
        peakShockG: Float,
        peakGyroDegS: Float
    ): SosDispatchReport = withContext(Dispatchers.IO) {
        val app = context.applicationContext as? AssistantApp
        val location = readLastKnownLocation(context)
        val message = buildSosMessage(config, peakShockG, peakGyroDegS, location)
        val attempted = mutableListOf<String>()
        val succeeded = mutableListOf<String>()
        val errors = mutableListOf<String>()

        // 1. Direct SMS (if phone number configured & SEND_SMS permission granted)
        val phone = config.emergencyPhoneNumber.trim()
        if (phone.isNotEmpty()) {
            attempted += "SMS ($phone)"
            val hasSmsPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.SEND_SMS
            ) == PackageManager.PERMISSION_GRANTED
            if (hasSmsPerm) {
                runCatching {
                    val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        context.getSystemService(SmsManager::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        SmsManager.getDefault()
                    }
                    val parts = smsManager.divideMessage(message)
                    smsManager.sendMultipartTextMessage(phone, null, parts, null, null)
                    succeeded += "SMS ($phone)"
                }.onFailure { err ->
                    errors += "SMS failed: ${err.message}"
                }
            } else {
                errors += "SMS permission not granted for $phone"
            }
        }

        // 2. Telegram Emergency Contact (via existing TelegramRouter)
        val tgContact = config.emergencyTelegramContact.trim()
        if (tgContact.isNotEmpty() && app != null) {
            attempted += "Telegram ($tgContact)"
            runCatching {
                val res = app.telegramRouter.sendMessage(tgContact, message)
                if (res.success) {
                    succeeded += "Telegram ($tgContact)"
                } else {
                    errors += "Telegram failed: ${res.message}"
                }
            }.onFailure { err ->
                errors += "Telegram error: ${err.message}"
            }
        }

        // 3. Tasker Emergency Task
        val taskerTask = config.emergencyTaskerTask.trim()
        if (taskerTask.isNotEmpty() && app != null) {
            attempted += "Tasker ($taskerTask)"
            runCatching {
                val res = app.taskerController.runTask(taskerTask)
                if (res.success) {
                    succeeded += "Tasker ($taskerTask)"
                } else {
                    errors += "Tasker failed: ${res.message}"
                }
            }.onFailure { err ->
                errors += "Tasker error: ${err.message}"
            }
        }

        val summary = when {
            succeeded.isNotEmpty() -> "SOS sent via: ${succeeded.joinToString(", ")}"
            attempted.isEmpty() -> "SOS triggered (no SMS/Telegram/Tasker recipient configured yet)"
            else -> "SOS attempted (${attempted.joinToString(", ")}) with errors: ${errors.joinToString("; ")}"
        }
        AppLogger.warn("CrashSOS", "$summary\n$message")
        postSosNotification(context, summary, message)

        SosDispatchReport(
            messageBody = message,
            channelsAttempted = attempted,
            channelsSucceeded = succeeded,
            errors = errors
        )
    }

    @SuppressLint("MissingPermission")
    private fun readLastKnownLocation(context: Context): Location? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        return providers.mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }
    }

    private fun postSosNotification(context: Context, title: String, body: String) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Emergency Crash SOS Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "High-priority notifications for motorcycle crash SOS alerts."
                }
                nm.createNotificationChannel(ch)
            }
            val note = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_vector)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .build()
            nm.notify(NOTIFICATION_ID, note)
        }
    }
}

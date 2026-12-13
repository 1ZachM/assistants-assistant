package com.assistant.gemini.wear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.assistant.gemini.MainActivity
import com.assistant.gemini.R
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger

/**
 * Zero-sideload Pixel Watch 3 / Wear OS Companion Bridge!
 *
 * Uses Android's standard `NotificationCompat` + `WearableExtender` + `RemoteInput` voice reply
 * so ANY Wear OS watch (including Pixel Watch 3) mirrors Assistant's Assistant automatically via
 * the official Google Pixel Watch app — NO watch APK sideloading or ADB required!
 *
 * On Pixel Watch 3:
 * - Tap **"Ask Assistant"** / **"Reply"** -> speak into the Pixel Watch microphone -> phone runs
 *   the AI in the background -> reply buzzes back on your wrist with instant follow-up voice reply!
 * - Quick actions right on the watch: **Listen on Phone**, **Flashlight**, and **Stop / Mute**.
 */
class WearCompanionManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val userPerson = Person.Builder().setName("You").build()
    private val assistantPerson = Person.Builder().setName("Assistant").build()
    private val recentMessages = ArrayDeque<Triple<String, Long, Boolean>>() // text, timestamp, isUser

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun syncCompanionNotification() {
        if (!preferences.wearCompanionEnabled) {
            dismissCompanionNotification()
            return
        }
        postWearNotification(
            latestUserText = null,
            latestAssistantText = "Ready on your Pixel Watch. Tap 'Ask Assistant' to speak a command.",
            alertWatch = false
        )
    }

    fun pushExchangeToWatch(userText: String?, assistantReply: String, alertWatch: Boolean = true) {
        if (!preferences.wearCompanionEnabled) return
        postWearNotification(
            latestUserText = userText,
            latestAssistantText = assistantReply,
            alertWatch = alertWatch
        )
    }

    fun dismissCompanionNotification() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIFICATION_ID)
    }

    private fun postWearNotification(
        latestUserText: String?,
        latestAssistantText: String,
        alertWatch: Boolean
    ) {
        if (!hasNotificationPermission()) {
            AppLogger.warn("WearBridge", "POST_NOTIFICATIONS not granted; cannot post Pixel Watch bridge notification.")
            return
        }
        ensureChannels()

        val now = System.currentTimeMillis()
        if (!latestUserText.isNullOrBlank()) {
            appendHistory(latestUserText.trim(), now - 10L, isUser = true)
        }
        if (latestAssistantText.isNotBlank()) {
            appendHistory(latestAssistantText.trim(), now, isUser = false)
        }

        val remoteInput = RemoteInput.Builder(KEY_WEAR_VOICE_INPUT)
            .setLabel("Ask Assistant by voice...")
            .setChoices(
                arrayOf(
                    "Turn on flashlight",
                    "Turn off flashlight",
                    "Navigate home",
                    "What's on my screen?"
                )
            )
            .build()

        val replyIntent = Intent(context, WearReplyReceiver::class.java).apply {
            action = WearReplyReceiver.ACTION_VOICE_REPLY
        }
        // RemoteInput requires FLAG_MUTABLE on Android 12+ so Wear OS can attach the voice transcript!
        val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_VOICE_REPLY,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
        )

        val voiceReplyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_mic,
            "Ask Assistant",
            replyPendingIntent
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .build()

        val listenPhoneAction = NotificationCompat.Action.Builder(
            R.drawable.ic_mic,
            "Listen on Phone",
            broadcastPendingIntent(WearReplyReceiver.ACTION_LISTEN_PHONE, REQ_LISTEN_PHONE)
        ).build()

        val torchAction = NotificationCompat.Action.Builder(
            R.drawable.ic_launcher_vector,
            "Flashlight",
            broadcastPendingIntent(WearReplyReceiver.ACTION_TOGGLE_TORCH, REQ_TORCH)
        ).build()

        val stopAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stop,
            "Stop / Mute",
            broadcastPendingIntent(WearReplyReceiver.ACTION_STOP_VOICE, REQ_STOP)
        ).build()

        val openAppPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val style = NotificationCompat.MessagingStyle(userPerson)
            .setConversationTitle("Assistant's Assistant (Watch)")
        recentMessages.forEach { (text, ts, isUser) ->
            style.addMessage(text, ts, if (isUser) userPerson else assistantPerson)
        }

        val wearableExtender = NotificationCompat.WearableExtender()
            .addAction(voiceReplyAction)
            .addAction(listenPhoneAction)
            .addAction(torchAction)
            .addAction(stopAction)

        val channelId = if (alertWatch) CHANNEL_ID_REPLIES else CHANNEL_ID_COMPANION
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Assistant's Assistant")
            .setContentText(latestAssistantText)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (alertWatch) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(!alertWatch)
            .setOngoing(false)
            .setContentIntent(openAppPending)
            .addAction(voiceReplyAction)
            .addAction(listenPhoneAction)
            .addAction(torchAction)
            .extend(wearableExtender)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun appendHistory(text: String, timestamp: Long, isUser: Boolean) {
        if (recentMessages.size >= 6) {
            recentMessages.removeFirst()
        }
        recentMessages.addLast(Triple(text.take(400), timestamp, isUser))
    }

    private fun broadcastPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, WearReplyReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID_COMPANION) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID_COMPANION,
                        "Pixel Watch / Wear OS Bridge",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Mirrors Assistant's Assistant to your Pixel Watch 3 with voice reply (no watch app required)."
                    }
                )
            }
            if (nm.getNotificationChannel(CHANNEL_ID_REPLIES) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID_REPLIES,
                        "Pixel Watch Assistant Replies",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Delivers Assistant's Assistant replies straight back to your Pixel Watch 3."
                    }
                )
            }
        }
    }

    companion object {
        const val KEY_WEAR_VOICE_INPUT = "key_wear_voice_input"
        private const val CHANNEL_ID_COMPANION = "wear_companion_bridge_channel"
        private const val CHANNEL_ID_REPLIES = "wear_companion_replies_channel"
        private const val NOTIFICATION_ID = 4120

        private const val REQ_VOICE_REPLY = 7101
        private const val REQ_LISTEN_PHONE = 7102
        private const val REQ_TORCH = 7103
        private const val REQ_STOP = 7104
        private const val REQ_OPEN_APP = 7105
    }
}

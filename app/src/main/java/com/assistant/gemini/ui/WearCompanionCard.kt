package com.assistant.gemini.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp

/**
 * Settings card for Zero-Sideload Pixel Watch 3 / Wear OS integration.
 * Uses Android's standard Notification + WearableExtender + RemoteInput voice dictation
 * so NO sideloading on the watch is required!
 */
@Composable
fun WearCompanionCard(
    app: AssistantApp,
    onOpenHelpTopic: (String) -> Unit
) {
    var enabled by remember { mutableStateOf(app.preferences.wearCompanionEnabled) }
    var speakOnPhone by remember { mutableStateOf(app.preferences.wearSpeakRepliesOnPhone) }
    var notice by remember { mutableStateOf<String?>(null) }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pixel Watch 3 / Wear OS Bridge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_WEAR_WATCH,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        enabled = checked
                        app.preferences.wearCompanionEnabled = checked
                        app.wearCompanionManager.syncCompanionNotification()
                        notice = if (checked) {
                            if (app.wearCompanionManager.hasNotificationPermission()) {
                                "Pixel Watch bridge active! Swipe up on your watch to tap 'Ask Assistant'."
                            } else {
                                "Notification permission is required so your watch can mirror Assistant's Assistant."
                            }
                        } else {
                            "Pixel Watch companion notification dismissed."
                        }
                    }
                )
            }

            Text(
                text = "Works on Pixel Watch 3 with ZERO watch app sideloading! Mirrors an interactive voice-reply card to your wrist via the official Google Pixel Watch app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Speak Watch Replies on Phone", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Off = reply silently to your watch screen; On = also read reply out loud on phone speaker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = speakOnPhone,
                    onCheckedChange = { checked ->
                        speakOnPhone = checked
                        app.preferences.wearSpeakRepliesOnPhone = checked
                    }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Quick Setup (No Sideloading Needed):",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "1. Open the Google Pixel Watch app on your phone → Notifications → turn ON Assistant's Assistant.\n" +
                        "2. Swipe up on your Pixel Watch 3 to open the Assistant's Assistant notification.\n" +
                        "3. Tap \"Ask Assistant\" and speak into your watch mic — replies appear right on your wrist with follow-up Reply, Listen on Phone, Flashlight, and Stop buttons.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        enabled = true
                        app.preferences.wearCompanionEnabled = true
                        app.wearCompanionManager.pushExchangeToWatch(
                            userText = null,
                            assistantReply = "Pixel Watch connected! Tap 'Ask Assistant' to speak a command.",
                            alertWatch = true
                        )
                        notice = "Sent interactive voice card to your Pixel Watch 3."
                    }
                ) {
                    Text("Send Card to Watch")
                }
                OutlinedButton(
                    onClick = {
                        app.wearCompanionManager.dismissCompanionNotification()
                        notice = "Dismissed watch card (tap 'Send Card to Watch' anytime to bring it back)."
                    }
                ) {
                    Text("Dismiss Card")
                }
            }

            if (!notice.isNullOrBlank()) {
                Text(
                    text = notice!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

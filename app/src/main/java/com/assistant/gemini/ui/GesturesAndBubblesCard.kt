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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.gesture.HandGestureCameraService
import com.assistant.gemini.overlay.FloatingBubbleFeature
import com.assistant.gemini.overlay.FloatingBubbleOverlayService

/**
 * Settings card for:
 * 1. Front-Facing Camera Hand Motion Control (strictly gated to fast charging).
 * 2. Movable Floating Control Bubbles Overlay (add/subtract any feature bubble, including
 *    Bring App Forward, Wake On/Off, Hand Gestures On/Off, Quick Mic, Flashlight, Mute).
 */
@Composable
fun HandGesturesAndFloatingBubblesCard(
    app: AssistantApp,
    onToggleHandGestures: (Boolean) -> Unit,
    onToggleFloatingBubbles: (Boolean) -> Unit,
    onOpenHelpTopic: (String) -> Unit
) {
    val context = LocalContext.current
    val gestureState by HandGestureCameraService.state.collectAsState()
    val chargerStatus by app.fastChargerMonitor.status.collectAsState()
    val bubblesRunning by FloatingBubbleOverlayService.isRunning.collectAsState()

    var handGestureEnabled by remember(gestureState.isServiceEnabled) {
        mutableStateOf(app.preferences.handGestureEnabled || gestureState.isServiceEnabled)
    }
    var bubblesEnabled by remember(bubblesRunning) {
        mutableStateOf(app.preferences.floatingBubblesEnabled)
    }
    var selectedBubbles by remember {
        mutableStateOf(app.preferences.enabledFloatingBubbles)
    }
    val canOverlay = FloatingBubbleOverlayService.canDrawOverlays(context)

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hand Gestures & Floating Bubbles",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_GESTURES_BUBBLES,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
            }

            // 1. Front-Facing Camera Hand Motion Control (Fast Charger ONLY)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Front Camera Hand Motions (Fast Charger Only)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Charger: ${chargerStatus.statusLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (chargerStatus.isFastCharging) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Switch(
                        checked = handGestureEnabled,
                        onCheckedChange = { checked ->
                            handGestureEnabled = checked
                            onToggleHandGestures(checked)
                        }
                    )
                }

                Text(
                    text = "Only activates the front camera while plugged into a fast charger (auto-pauses immediately when unplugged or on slow USB).\n" +
                        "• Wave in front of camera → Start voice listening\n" +
                        "• Swipe Up → Bring Assistant's Assistant forward\n" +
                        "• Swipe Left / Right / Down → Mute TTS / Stop listening",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (gestureState.isServiceEnabled) {
                    Text(
                        text = "Status: ${gestureState.statusMessage}" +
                            if (gestureState.lastGestureLabel.isNotBlank()) " · Last: ${gestureState.lastGestureLabel}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            // 2. Movable Floating Bubbles Overlay
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Movable Floating Bubbles Overlay",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (canOverlay) {
                            "Drag any bubble anywhere on screen so you can control Assistant's Assistant while using other apps."
                        } else {
                            "Requires 'Display over other apps' permission to show floating bubbles over other apps."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = bubblesEnabled && canOverlay,
                    onCheckedChange = { checked ->
                        bubblesEnabled = checked
                        onToggleFloatingBubbles(checked)
                    }
                )
            }

            if (!canOverlay) {
                Button(onClick = { FloatingBubbleOverlayService.openOverlayPermissionSettings(context) }) {
                    Text("Grant Overlay Permission")
                }
            }

            Text(
                text = "Choose Floating Bubbles (Add / Subtract):",
                style = MaterialTheme.typography.labelLarge
            )

            FloatingBubbleFeature.entries.forEach { feature ->
                val isChecked = feature.id in selectedBubbles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = isChecked,
                        onCheckedChange = { checked ->
                            val updated = if (checked) {
                                selectedBubbles + feature.id
                            } else {
                                selectedBubbles - feature.id
                            }
                            selectedBubbles = updated
                            app.preferences.enabledFloatingBubbles = updated
                            if (app.preferences.floatingBubblesEnabled) {
                                app.syncFloatingBubbles()
                            }
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(feature.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = feature.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    val dp = context.resources.displayMetrics.density
                    FloatingBubbleFeature.entries.forEachIndexed { idx, f ->
                        app.preferences.saveBubblePosition(f.id, (16 * dp).toInt(), ((140 + idx * 68) * dp).toInt())
                    }
                    if (app.preferences.floatingBubblesEnabled) {
                        FloatingBubbleOverlayService.sync(context, false, emptySet())
                        app.syncFloatingBubbles()
                    }
                }
            ) {
                Text("Reset Bubble Positions")
            }
        }
    }
}

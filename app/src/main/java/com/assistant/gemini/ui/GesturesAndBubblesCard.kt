package com.assistant.gemini.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.gesture.CameraGestureAction
import com.assistant.gemini.gesture.GesturePowerMode
import com.assistant.gemini.gesture.HandGestureCameraService
import com.assistant.gemini.overlay.FloatingBubbleFeature
import com.assistant.gemini.overlay.FloatingBubbleOverlayService
import kotlinx.coroutines.launch

/**
 * Settings card for:
 * 1. Front-Facing Camera Gestures (Head Nod "Yes", Head Shake "No", 1-Finger Nose Touch,
 *    1–5 Fingers Held Up, Wave & Swipes) with selectable Power Mode (Fast Charge Only /
 *    Slow + Fast Charge / No Charging Needed).
 * 2. Movable Floating Control Bubbles Overlay (add/subtract any feature bubble, including
 *    Bring App Forward, Wake On/Off, Camera Gestures On/Off, Quick Mic, Flashlight, Mute).
 */
@Composable
fun HandGesturesAndFloatingBubblesCard(
    app: AssistantApp,
    onToggleHandGestures: (Boolean) -> Unit,
    onSelectGesturePowerMode: (GesturePowerMode?) -> Unit,
    onToggleFloatingBubbles: (Boolean) -> Unit,
    onOpenHelpTopic: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gestureState by HandGestureCameraService.state.collectAsState()
    val chargerStatus by app.fastChargerMonitor.status.collectAsState()
    val handModelState by app.handLandmarkerModelManager.state.collectAsState()
    val bubblesRunning by FloatingBubbleOverlayService.isRunning.collectAsState()

    var handGestureEnabled by remember(gestureState.isServiceEnabled) {
        mutableStateOf(app.preferences.handGestureEnabled || gestureState.isServiceEnabled)
    }
    var powerMode by remember(gestureState.powerMode) {
        mutableStateOf(app.preferences.gesturePowerMode)
    }
    var noseAction by remember { mutableStateOf(app.preferences.noseTouchAction) }
    var fingersMultipleChoice by remember { mutableStateOf(app.preferences.fingersAnswerMultipleChoice) }
    var finger1Action by remember { mutableStateOf(app.preferences.getFingerGestureAction(1)) }
    var finger2Action by remember { mutableStateOf(app.preferences.getFingerGestureAction(2)) }
    var finger3Action by remember { mutableStateOf(app.preferences.getFingerGestureAction(3)) }
    var finger4Action by remember { mutableStateOf(app.preferences.getFingerGestureAction(4)) }
    var finger5Action by remember { mutableStateOf(app.preferences.getFingerGestureAction(5)) }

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
                        text = "Camera Gestures & Floating Bubbles",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_GESTURES_BUBBLES,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
            }

            // 1. Front-Facing Camera Gestures (Head Nod/Shake, Nose Touch, 1-5 Fingers, Motion)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Front Camera Gestures (Head, Nose & Fingers)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Charger: ${chargerStatus.statusLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (chargerStatus.isFastCharging || chargerStatus.isPluggedIn) {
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

                // Power Mode Selector (also accessible directly from top indicator pill!)
                Text("Camera Gesture Power Requirement", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GesturePowerMode.entries.forEach { mode ->
                        FilterChip(
                            selected = powerMode == mode,
                            onClick = {
                                powerMode = mode
                                app.preferences.gesturePowerMode = mode
                                HandGestureCameraService.updatePowerMode(mode)
                                if (handGestureEnabled) {
                                    onSelectGesturePowerMode(mode)
                                }
                            },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Text(
                    text = powerMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (powerMode == GesturePowerMode.NO_CHARGING_REQUIRED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                // Built-in Head & Motion Gestures Summary
                Text(
                    text = "Built-in Head & Motion Gestures (works immediately offline):\n" +
                        "• Nod Head Up & Down → Answer AI \"Yes\" / Confirm\n" +
                        "• Shake Head Side to Side → Answer AI \"No\" / Cancel\n" +
                        "• Wave in front of camera → Start Voice Mic\n" +
                        "• Swipe Up → Bring Assistant Forward · Swipe Side/Down → Stop/Mute",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // MediaPipe Hand Landmarker (~7.8 MB) for 1–5 Fingers & Precision Nose Touch
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (handModelState.isInstalled) {
                                "Hand & Finger Model: Ready ✓"
                            } else {
                                "Hand & Finger Model (~7.8 MB)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (handModelState.isInstalled) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                        if (!handModelState.isInstalled && !handModelState.isDownloading) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        app.handLandmarkerModelManager.ensureDownloaded()
                                    }
                                }
                            ) {
                                Text("Download")
                            }
                        }
                    }
                    if (handModelState.isDownloading) {
                        LinearProgressIndicator(
                            progress = { handModelState.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (handModelState.statusMessage.isNotBlank()) {
                        Text(
                            text = handModelState.statusMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 1-Finger Nose Touch ("Boop") Customizable Action
                val noseOptions = listOf(
                    CameraGestureAction.PRIVACY_SHHH_MUTE,
                    CameraGestureAction.BOOKMARK_TO_MEMORY,
                    CameraGestureAction.START_VOICE_MIC,
                    CameraGestureAction.TOGGLE_FLASHLIGHT,
                    CameraGestureAction.BRING_APP_FORWARD,
                    CameraGestureAction.NONE
                )
                Text("Touch Nose with 1 Finger (\"Boop\") Action", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    noseOptions.forEach { opt ->
                        FilterChip(
                            selected = noseAction == opt,
                            onClick = {
                                noseAction = opt
                                app.preferences.noseTouchAction = opt
                            },
                            label = { Text(opt.shortLabel) }
                        )
                    }
                }
                Text(
                    text = "Default 'Shhh / Mute' instantly stops AI speech and toggles Wake Word silence like putting a finger to your face for quiet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Holding Up 1–5 Fingers Configuration
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("1–5 Fingers Answer Numbered Choices", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "When AI asks a numbered question (1, 2, 3...) or Yes/No confirmation (1=Yes, 2=No), holding up fingers answers directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = fingersMultipleChoice,
                        onCheckedChange = {
                            fingersMultipleChoice = it
                            app.preferences.fingersAnswerMultipleChoice = it
                        }
                    )
                }

                val fingerChoices = listOf(
                    CameraGestureAction.START_VOICE_MIC,
                    CameraGestureAction.ANSWER_YES,
                    CameraGestureAction.ANSWER_NO,
                    CameraGestureAction.TOGGLE_FLASHLIGHT,
                    CameraGestureAction.BRING_APP_FORWARD,
                    CameraGestureAction.MUTE_STOP_SPEECH,
                    CameraGestureAction.BOOKMARK_TO_MEMORY,
                    CameraGestureAction.SEND_NUMBER_CHOICE,
                    CameraGestureAction.NONE
                )
                FingerActionRow(
                    label = "1 Finger",
                    selected = finger1Action,
                    options = fingerChoices,
                    onSelect = {
                        finger1Action = it
                        app.preferences.setFingerGestureAction(1, it)
                    }
                )
                FingerActionRow(
                    label = "2 Fingers",
                    selected = finger2Action,
                    options = fingerChoices,
                    onSelect = {
                        finger2Action = it
                        app.preferences.setFingerGestureAction(2, it)
                    }
                )
                FingerActionRow(
                    label = "3 Fingers",
                    selected = finger3Action,
                    options = fingerChoices,
                    onSelect = {
                        finger3Action = it
                        app.preferences.setFingerGestureAction(3, it)
                    }
                )
                FingerActionRow(
                    label = "4 Fingers",
                    selected = finger4Action,
                    options = fingerChoices,
                    onSelect = {
                        finger4Action = it
                        app.preferences.setFingerGestureAction(4, it)
                    }
                )
                FingerActionRow(
                    label = "5 Fingers (Palm)",
                    selected = finger5Action,
                    options = fingerChoices,
                    onSelect = {
                        finger5Action = it
                        app.preferences.setFingerGestureAction(5, it)
                    }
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

@Composable
private fun FingerActionRow(
    label: String,
    selected: CameraGestureAction,
    options: List<CameraGestureAction>,
    onSelect: (CameraGestureAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "$label → ${selected.label}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { opt ->
                FilterChip(
                    selected = selected == opt,
                    onClick = { onSelect(opt) },
                    label = { Text(opt.shortLabel) }
                )
            }
        }
    }
}

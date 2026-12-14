package com.assistant.gemini.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.gesture.CameraGestureAction
import com.assistant.gemini.gesture.CameraGestureRecorder
import com.assistant.gemini.gesture.CustomGestureDefinition
import com.assistant.gemini.gesture.CustomGestureKind
import com.assistant.gemini.gesture.CustomGesturePresets
import com.assistant.gemini.gesture.CustomGestureTriggerType
import com.assistant.gemini.gesture.GesturePowerMode
import com.assistant.gemini.gesture.HandGestureCameraService
import com.assistant.gemini.gesture.MotionDirection
import com.assistant.gemini.gesture.MotionTelemetrySource
import com.assistant.gemini.gesture.OffRoadCalibrationRecorder
import com.assistant.gemini.gesture.PhoneMountLocation
import com.assistant.gemini.gesture.RidingGestureProfile
import com.assistant.gemini.gesture.VehicleRidingProfile
import com.assistant.gemini.gesture.VehicleTelemetryBridge
import com.assistant.gemini.gesture.VehicleTelemetryPacket
import com.assistant.gemini.gesture.VibrationDampingConfig
import com.assistant.gemini.gesture.ViolentMotionProtectionConfig
import com.assistant.gemini.overlay.FloatingBubbleFeature
import com.assistant.gemini.overlay.FloatingBubbleOverlayService
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Settings card for:
 * 1. Front-Facing Camera Gestures (Head Nod "Yes", Head Shake "No", 1-Finger Nose Touch,
 *    1–5 Fingers Held Up, Wave & Swipes) with selectable Power Mode, live Head & Hand Sensitivity
 *    sliders, and a Custom Gesture Builder (Hand Symbols + Hand Motion Sequences).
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
    var headSensitivity by remember { mutableFloatStateOf(app.preferences.headGestureSensitivity) }
    var handSensitivity by remember { mutableFloatStateOf(app.preferences.handGestureSensitivity) }
    var customGestures by remember { mutableStateOf(app.preferences.getCustomGestures()) }
    var showBuildGestureDialog by remember { mutableStateOf(false) }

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

            // 1. Front-Facing Camera Gestures (Head Nod/Shake, Nose Touch, 1-5 Fingers, Custom Gestures)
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

                // Sensitivity Sliders for Head & Hand Gestures (updates live!)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Head Gesture Sensitivity (Nod / Shake)", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = formatSensitivityLabel(headSensitivity),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = headSensitivity,
                        onValueChange = { value ->
                            headSensitivity = value
                            app.preferences.headGestureSensitivity = value
                            HandGestureCameraService.updateSensitivity(headSensitivity, handSensitivity)
                        },
                        valueRange = 0.25f..2.0f,
                        steps = 6
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Hand Gesture Sensitivity (Symbols & Swipes)", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = formatSensitivityLabel(handSensitivity),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = handSensitivity,
                        onValueChange = { value ->
                            handSensitivity = value
                            app.preferences.handGestureSensitivity = value
                            HandGestureCameraService.updateSensitivity(headSensitivity, handSensitivity)
                        },
                        valueRange = 0.25f..2.0f,
                        steps = 6
                    )
                }

                // Motorcycle & Off-Road Riding Architecture:
                // 1. Vehicle Profiles (per bike / mount / riding setup)
                // 2. Vibration Damping (filters ordinary movement while recognition stays active + Terrain-Aware Adaptive Damping)
                // 3. Violent-Motion Protection (temporarily stops gesture recognition altogether during violent jolts)
                // 4. Vehicle Computer Telemetry & Context-Sensitive Assistant (Stationary / Cruising / Rough Terrain)
                // 5. Streaming O(1) Off-Road Learning & Calibration Mode
                var helmetMode by remember { mutableStateOf(app.preferences.gestureHelmetMode) }
                var glovesMode by remember { mutableStateOf(app.preferences.gestureGlovesMode) }
                var vibrationDamping by remember { mutableFloatStateOf(app.preferences.gestureVibrationDamping) }
                var adaptiveTerrainEnabled by remember { mutableStateOf(app.preferences.gestureAdaptiveTerrainEnabled) }
                var violentAutoPause by remember { mutableStateOf(app.preferences.gestureViolentAutoPauseEnabled) }
                var violentGyroCutoff by remember { mutableFloatStateOf(app.preferences.gestureViolentGyroThresholdDegS) }
                var violentShockCutoff by remember { mutableFloatStateOf(app.preferences.gestureViolentShockThresholdG) }
                var violentResumeSec by remember { mutableFloatStateOf(app.preferences.gestureViolentResumeDelaySec) }
                var telemetrySource by remember { mutableStateOf(app.preferences.motionTelemetrySource) }
                var contextSensitiveAssistant by remember { mutableStateOf(app.preferences.contextSensitiveAssistantEnabled) }
                var manualProfileOverride by remember { mutableStateOf(app.preferences.manualProfileOverride) }
                var autoMatchProfileEnabled by remember { mutableStateOf(app.preferences.autoMatchProfileEnabled) }
                var activeMountLocation by remember { mutableStateOf(app.preferences.activeMountLocation) }
                var telemetryAuthToken by remember { mutableStateOf(app.preferences.telemetryAuthToken) }
                var telemetryAllowedSourcesText by remember { mutableStateOf(app.preferences.telemetryAllowedSourcesRaw) }
                var lastCalibSummary by remember { mutableStateOf(app.preferences.gestureLastOffRoadCalibrationSummary) }
                var calibDurationSec by remember { mutableStateOf(30) }
                var calibrationHistory by remember { mutableStateOf(app.preferences.getCalibrationHistory()) }

                var vehicleProfiles by remember { mutableStateOf(app.preferences.getVehicleProfiles()) }
                var activeVehicleProfileId by remember { mutableStateOf(app.preferences.activeVehicleProfileId) }
                var showSaveProfileDialog by remember { mutableStateOf(false) }
                var newProfileName by remember { mutableStateOf("") }
                var newProfileMount by remember { mutableStateOf(activeMountLocation) }
                var newProfileTerrain by remember { mutableStateOf<com.assistant.gemini.gesture.TerrainState?>(null) }

                val latestBikePacket by VehicleTelemetryBridge.latestPacket.collectAsState()
                val liveRideContext by VehicleTelemetryBridge.rideContext.collectAsState()
                val sensorHealth by VehicleTelemetryBridge.sensorHealth.collectAsState()

                val offRoadRecorder = remember { OffRoadCalibrationRecorder(context) }
                val calibState by offRoadRecorder.state.collectAsState()
                DisposableEffect(Unit) {
                    onDispose { offRoadRecorder.cancel() }
                }

                // Automatically record each finished calibration into Calibration History
                LaunchedEffect(calibState.recommendation) {
                    val rec = calibState.recommendation ?: return@LaunchedEffect
                    val label = vehicleProfiles.firstOrNull { it.id == activeVehicleProfileId }?.name
                        ?.let { "$it · ${rec.detectedTerrain.label}" }
                        ?: "${rec.detectedTerrain.label} · ${rec.mountLocation.shortLabel}"
                    val entry = rec.toHistoryEntry(
                        id = "${System.currentTimeMillis()}-${rec.sampleCount}",
                        label = label
                    )
                    calibrationHistory = app.preferences.appendCalibrationHistory(entry)
                }

                fun pushRidingProfile() {
                    app.preferences.gestureHelmetMode = helmetMode
                    app.preferences.gestureGlovesMode = glovesMode
                    app.preferences.gestureVibrationDamping = vibrationDamping
                    app.preferences.gestureAdaptiveTerrainEnabled = adaptiveTerrainEnabled
                    app.preferences.gestureViolentAutoPauseEnabled = violentAutoPause
                    app.preferences.gestureViolentGyroThresholdDegS = violentGyroCutoff
                    app.preferences.gestureViolentShockThresholdG = violentShockCutoff
                    app.preferences.gestureViolentResumeDelaySec = violentResumeSec
                    app.preferences.motionTelemetrySource = telemetrySource
                    app.preferences.contextSensitiveAssistantEnabled = contextSensitiveAssistant
                    app.preferences.manualProfileOverride = manualProfileOverride
                    app.preferences.autoMatchProfileEnabled = autoMatchProfileEnabled
                    app.preferences.activeMountLocation = activeMountLocation
                    HandGestureCameraService.updateRidingProfile(
                        RidingGestureProfile(
                            damping = VibrationDampingConfig(
                                dampingLevel = vibrationDamping,
                                helmetMode = helmetMode,
                                glovesMode = glovesMode,
                                adaptiveTerrainEnabled = adaptiveTerrainEnabled
                            ),
                            violentProtection = ViolentMotionProtectionConfig(
                                enabled = violentAutoPause,
                                gyroCutoffDegPerSec = violentGyroCutoff,
                                shockCutoffG = violentShockCutoff,
                                resumeDelaySec = violentResumeSec
                            ),
                            telemetrySource = telemetrySource,
                            contextSensitiveAssistantEnabled = contextSensitiveAssistant,
                            manualProfileOverride = manualProfileOverride,
                            autoMatchProfileEnabled = autoMatchProfileEnabled,
                            mountLocation = activeMountLocation
                        )
                    )
                }

                fun loadVehicleProfile(profile: VehicleRidingProfile) {
                    app.preferences.applyVehicleProfile(profile)
                    helmetMode = profile.damping.helmetMode
                    glovesMode = profile.damping.glovesMode
                    vibrationDamping = profile.damping.clampedDamping
                    adaptiveTerrainEnabled = profile.damping.adaptiveTerrainEnabled
                    violentAutoPause = profile.violentProtection.enabled
                    violentGyroCutoff = profile.violentProtection.clampedGyroThresholdDegS
                    violentShockCutoff = profile.violentProtection.clampedShockThresholdG
                    violentResumeSec = profile.violentProtection.clampedResumeDelaySec
                    telemetrySource = profile.telemetrySource
                    contextSensitiveAssistant = profile.contextSensitiveAssistantEnabled
                    activeMountLocation = profile.mountLocation
                    if (profile.lastCalibratedSummary.isNotBlank()) {
                        lastCalibSummary = profile.lastCalibratedSummary
                    }
                    activeVehicleProfileId = profile.id
                    pushRidingProfile()
                }

                val activeVehicleProfile = vehicleProfiles.firstOrNull { it.id == activeVehicleProfileId }

                HorizontalDivider(color = MaterialTheme.colorScheme.surface)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Motorcycle, Vehicle Profiles & Terrain Adaptation",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    // 1. Vehicle Profiles (individual motorcycles, mount locations & riding setups)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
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
                                    text = "Vehicle Profiles (${vehicleProfiles.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Save separate damping, violent-motion protection, and telemetry setups per motorcycle, mount, and terrain.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    newProfileName = ""
                                    newProfileMount = activeMountLocation
                                    newProfileTerrain = calibState.recommendation?.detectedTerrain
                                    showSaveProfileDialog = true
                                }
                            ) {
                                Text("+ Save Bike")
                            }
                        }

                        if (vehicleProfiles.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                vehicleProfiles.forEach { vp ->
                                    val terrainTag = vp.preferredTerrain?.let { " · ${it.label}" }.orEmpty()
                                    FilterChip(
                                        selected = vp.id == activeVehicleProfileId,
                                        onClick = { loadVehicleProfile(vp) },
                                        label = { Text("${vp.name} · ${vp.mountLocation.shortLabel}$terrainTag") }
                                    )
                                }
                            }
                        }

                        // Manual Profile Override & Automatic Condition-Based Profile Matching
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Manual Profile Override (Lock Settings)", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Prevents automatic terrain adaptation or condition matching from changing your chosen settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = manualProfileOverride,
                                onCheckedChange = {
                                    manualProfileOverride = it
                                    pushRidingProfile()
                                }
                            )
                        }

                        if (!manualProfileOverride && vehicleProfiles.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-Select Profile by Terrain", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Automatically switches to a matching saved bike profile when Highway, Gravel, Washboard, or Single-Track is detected.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = autoMatchProfileEnabled,
                                    onCheckedChange = {
                                        autoMatchProfileEnabled = it
                                        pushRidingProfile()
                                    }
                                )
                            }
                            if (gestureState.autoMatchedProfileName.isNotBlank()) {
                                Text(
                                    text = "Auto-matched profile: ${gestureState.autoMatchedProfileName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }

                        if (activeVehicleProfile != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val updated = app.preferences.buildCurrentVehicleProfile(
                                            id = activeVehicleProfile.id,
                                            name = activeVehicleProfile.name,
                                            mountLocation = activeVehicleProfile.mountLocation,
                                            preferredTerrain = activeVehicleProfile.preferredTerrain
                                        )
                                        vehicleProfiles = app.preferences.upsertVehicleProfile(updated)
                                    }
                                ) {
                                    Text("Update '${activeVehicleProfile.name}'")
                                }
                                TextButton(
                                    onClick = {
                                        vehicleProfiles = app.preferences.deleteVehicleProfile(activeVehicleProfile.id)
                                        activeVehicleProfileId = ""
                                    }
                                ) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    // 2. PANEL A — Vibration Damping (Filters Ordinary Movement While Recognition Stays Active)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "A. Vibration Damping (Ordinary Movement Filtering)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Controls how aggressively ordinary road & trail vibration is filtered while gesture recognition remains active.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = !helmetMode && !glovesMode && vibrationDamping <= 0.05f,
                                onClick = {
                                    helmetMode = false
                                    glovesMode = false
                                    vibrationDamping = 0.0f
                                    pushRidingProfile()
                                },
                                label = { Text("Normal") }
                            )
                            FilterChip(
                                selected = helmetMode && glovesMode && vibrationDamping in 0.50f..0.85f,
                                onClick = {
                                    helmetMode = true
                                    glovesMode = true
                                    vibrationDamping = 0.65f
                                    pushRidingProfile()
                                },
                                label = { Text("Street") }
                            )
                            FilterChip(
                                selected = helmetMode && glovesMode && vibrationDamping in 1.15f..1.65f,
                                onClick = {
                                    helmetMode = true
                                    glovesMode = true
                                    vibrationDamping = 1.45f
                                    pushRidingProfile()
                                },
                                label = { Text("Off-Road") }
                            )
                            FilterChip(
                                selected = helmetMode && glovesMode && vibrationDamping > 1.65f,
                                onClick = {
                                    helmetMode = true
                                    glovesMode = true
                                    vibrationDamping = 1.85f
                                    pushRidingProfile()
                                },
                                label = { Text("Extreme Trail") }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Full-Face Motorcycle Helmet Mode", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Visor-tolerant face tracking + helmet-shell optical-flow fallback for nods & shakes behind chin bars or tinted visors.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = helmetMode,
                                onCheckedChange = {
                                    helmetMode = it
                                    pushRidingProfile()
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Riding Gloves Mode", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Lowers hand confidence (0.35) and relaxes finger-extension geometry for leather/armored riding gloves.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = glovesMode,
                                onCheckedChange = {
                                    glovesMode = it
                                    pushRidingProfile()
                                }
                            )
                        }

                        // Expanded 0% - 200% Vibration Damping Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Baseline Vibration Damping", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = formatVibrationDampingLabel(vibrationDamping),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = vibrationDamping,
                                onValueChange = { value ->
                                    vibrationDamping = ((value * 20f).roundToInt() / 20f).coerceIn(0f, RidingGestureProfile.MAX_VIBRATION_DAMPING)
                                    pushRidingProfile()
                                },
                                valueRange = 0.0f..RidingGestureProfile.MAX_VIBRATION_DAMPING,
                                steps = 19
                            )
                            Text(
                                text = "0–75%: Street · 80–115%: Rough V-Twin · 120–160%: Off-Road (5-frame median) · 165–200%: Extreme Single-Track.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Terrain-Aware Adaptive Damping Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Terrain-Aware Adaptive Damping", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Classifies Highway, Gravel, Washboard, Rough Trail, and Aggressive Single-Track in a bounded window and automatically scales effective damping without changing your violent-motion cutoffs.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = adaptiveTerrainEnabled,
                                onCheckedChange = {
                                    adaptiveTerrainEnabled = it
                                    pushRidingProfile()
                                }
                            )
                        }

                        if (gestureState.isCameraActive || liveRideContext.isFresh()) {
                            val activeTerrain = if (gestureState.isCameraActive) gestureState.detectedTerrain else liveRideContext.terrain
                            val effPct = ((if (gestureState.isCameraActive) gestureState.effectiveDamping else vibrationDamping) * 100f).roundToInt()
                            Text(
                                text = "Live Terrain: ${activeTerrain.label} · Effective Damping: $effPct%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    // 3. PANEL B — Violent-Motion Protection (Temporarily Stops Recognition Altogether)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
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
                                    text = "B. Violent-Motion Protection (Temporary Auto-Stop)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "Separate from damping: determines when gesture recognition stops altogether during violent handlebar snaps or impacts, then rapidly auto-resumes after calm motion.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = violentAutoPause,
                                onCheckedChange = {
                                    violentAutoPause = it
                                    pushRidingProfile()
                                }
                            )
                        }

                        if (violentAutoPause) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Violent Gyro Cutoff", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        text = "${violentGyroCutoff.roundToInt()}°/s",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = violentGyroCutoff,
                                    onValueChange = { raw ->
                                        violentGyroCutoff = ((raw / 10f).roundToInt() * 10f).coerceIn(
                                            RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S,
                                            RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S
                                        )
                                        pushRidingProfile()
                                    },
                                    valueRange = RidingGestureProfile.MIN_VIOLENT_GYRO_DEG_S..RidingGestureProfile.MAX_VIOLENT_GYRO_DEG_S,
                                    steps = 29
                                )
                            }

                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Violent Impact Shock Cutoff", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        text = String.format(Locale.US, "%.1f G", violentShockCutoff),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = violentShockCutoff,
                                    onValueChange = { raw ->
                                        violentShockCutoff = ((raw * 10f).roundToInt() / 10f).coerceIn(
                                            RidingGestureProfile.MIN_VIOLENT_SHOCK_G,
                                            RidingGestureProfile.MAX_VIOLENT_SHOCK_G
                                        )
                                        pushRidingProfile()
                                    },
                                    valueRange = RidingGestureProfile.MIN_VIOLENT_SHOCK_G..RidingGestureProfile.MAX_VIOLENT_SHOCK_G,
                                    steps = 28
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Auto-Resume After Calm Motion", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        text = String.format(Locale.US, "%.1fs", violentResumeSec),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = violentResumeSec,
                                    onValueChange = { raw ->
                                        violentResumeSec = ((raw * 2f).roundToInt() / 2f).coerceIn(
                                            RidingGestureProfile.MIN_VIOLENT_RESUME_SEC,
                                            RidingGestureProfile.MAX_VIOLENT_RESUME_SEC
                                        )
                                        pushRidingProfile()
                                    },
                                    valueRange = RidingGestureProfile.MIN_VIOLENT_RESUME_SEC..RidingGestureProfile.MAX_VIOLENT_RESUME_SEC,
                                    steps = 18
                                )
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AppPreferences.VIOLENT_RESUME_PRESETS_SEC.forEach { sec ->
                                        FilterChip(
                                            selected = kotlin.math.abs(violentResumeSec - sec) < 0.05f,
                                            onClick = {
                                                violentResumeSec = sec
                                                pushRidingProfile()
                                            },
                                            label = { Text(String.format(Locale.US, "%.1fs", sec)) }
                                        )
                                    }
                                }
                            }

                            if (gestureState.isCameraActive) {
                                Text(
                                    text = if (gestureState.isViolentMotionPaused) {
                                        String.format(
                                            Locale.US,
                                            "Protection: PAUSED (%s · resuming in %.1fs · %s)",
                                            gestureState.violentPauseReason,
                                            gestureState.violentResumeCountdownSec,
                                            gestureState.telemetrySourceLabel
                                        )
                                    } else {
                                        String.format(
                                            Locale.US,
                                            "Protection Clear · %.0f°/s · %.2f G (%s)",
                                            gestureState.liveGyroDegPerSec,
                                            gestureState.liveShockG,
                                            gestureState.telemetrySourceLabel
                                        )
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (gestureState.isViolentMotionPaused) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                )
                            }
                        }
                    }

                    // 4. PANEL C — Vehicle Computer Telemetry, Integrity Security & Context-Sensitive Assistant
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "C. Vehicle Computer Telemetry, Sensor Freshness & Context Assistant",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Accepts validated motion & speed telemetry via broadcast `com.assistant.gemini.ACTION_VEHICLE_TELEMETRY` (checks finiteness, physical bounds, freshness, future-clock skew, and optional auth_token/source allowlist).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MotionTelemetrySource.entries.forEach { src ->
                                FilterChip(
                                    selected = telemetrySource == src,
                                    onClick = {
                                        telemetrySource = src
                                        pushRidingProfile()
                                    },
                                    label = { Text(src.shortLabel) }
                                )
                            }
                        }

                        // Live Sensor Freshness Indicators
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text("Sensor Freshness & Integrity Status", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Phone Gyro: ${sensorHealth.phoneGyro.status.label} · Phone Shock: ${sensorHealth.phoneShock.status.label} · Bike ECU: ${sensorHealth.vehicleComputer.status.label}" +
                                    if (sensorHealth.vehicleComputer.detail.isNotBlank()) " (${sensorHealth.vehicleComputer.detail})" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (sensorHealth.rejectedPacketCount > 0) {
                                Text(
                                    text = "Rejected invalid/unauthorized packets: ${sensorHealth.rejectedPacketCount} (Last: ${sensorHealth.lastRejectionReason})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val pkt = latestBikePacket
                            val bikeStatusText = if (pkt != null) {
                                val speedStr = pkt.speedKph?.let { String.format(Locale.US, "%.0f km/h", it) } ?: "—"
                                val gyroStr = pkt.gyroDegPerSec?.let { String.format(Locale.US, "%.0f°/s", it) } ?: "—"
                                val shockStr = pkt.shockG?.let { String.format(Locale.US, "%.2fG", it) } ?: "—"
                                "Last Bike Packet (${pkt.sourceName}): $speedStr · $gyroStr · $shockStr"
                            } else {
                                "No vehicle computer packets received yet."
                            }
                            Text(
                                text = bikeStatusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (pkt != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    VehicleTelemetryBridge.ingest(
                                        VehicleTelemetryPacket(
                                            speedKph = 64f,
                                            leanAngleDeg = 14f,
                                            gyroDegPerSec = 52f,
                                            shockG = 0.58f,
                                            rpm = 4800,
                                            gear = 4,
                                            sourceName = "Simulated Bike ECU",
                                            authToken = telemetryAuthToken
                                        )
                                    )
                                }
                            ) {
                                Text("Test Packet")
                            }
                        }

                        // Optional Telemetry Sender Authentication (Auth Token & Allowed Source Allowlist)
                        SecretTextField(
                            value = telemetryAuthToken,
                            onValueChange = {
                                telemetryAuthToken = it
                                app.preferences.telemetryAuthToken = it
                                VehicleTelemetryBridge.setSecurityPolicy(
                                    com.assistant.gemini.gesture.TelemetrySecurityPolicy(
                                        requiredAuthToken = it,
                                        allowedSourceNames = app.preferences.telemetryAllowedSources
                                    )
                                )
                            },
                            label = "Telemetry Auth Token (Optional Broadcast Secret)",
                        )
                        OutlinedTextField(
                            value = telemetryAllowedSourcesText,
                            onValueChange = {
                                telemetryAllowedSourcesText = it
                                app.preferences.telemetryAllowedSourcesRaw = it
                                VehicleTelemetryBridge.setSecurityPolicy(
                                    com.assistant.gemini.gesture.TelemetrySecurityPolicy(
                                        requiredAuthToken = telemetryAuthToken,
                                        allowedSourceNames = app.preferences.telemetryAllowedSources
                                    )
                                )
                            },
                            label = { Text("Allowed Telemetry Sources (Optional comma-separated)") },
                            placeholder = { Text("e.g. KTM CAN-Bus, OBDLink MX+, Simulated Bike ECU") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.background)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Context-Sensitive Assistant", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Automatically adjusts AI response style for Stationary (full detail), Cruising (concise eyes-free), or Rough Terrain (ultra-brief 1-sentence safety replies).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = contextSensitiveAssistant,
                                onCheckedChange = {
                                    contextSensitiveAssistant = it
                                    pushRidingProfile()
                                }
                            )
                        }

                        if (contextSensitiveAssistant) {
                            val activeCtx = if (gestureState.isCameraActive) gestureState.assistantContext else liveRideContext.assistantContext
                            val activeTerrain = if (gestureState.isCameraActive) gestureState.detectedTerrain else liveRideContext.terrain
                            Text(
                                text = "Assistant Context: ${activeCtx.label} (${activeTerrain.label})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    // 5. PANEL D — Mount-Specific Streaming O(1) Off-Road Learning, Quality & Calibration History
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "D. Mount-Specific Streaming Learning & Calibration History",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Constant-memory streaming quantiles with explicit per-sensor validity checks (missing/stale sensors never masquerade as smooth riding), mount harmonic scaling, and automatic quality grading.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text("Active Phone Mount (Mount-Specific Learning):", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PhoneMountLocation.entries.forEach { loc ->
                                FilterChip(
                                    selected = activeMountLocation == loc,
                                    enabled = !calibState.isLearning,
                                    onClick = {
                                        activeMountLocation = loc
                                        pushRidingProfile()
                                    },
                                    label = { Text(loc.shortLabel) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(15 to "15s", 30 to "30s", 60 to "60s", 0 to "Free Ride").forEach { (sec, label) ->
                                FilterChip(
                                    selected = calibDurationSec == sec,
                                    enabled = !calibState.isLearning,
                                    onClick = { calibDurationSec = sec },
                                    label = { Text(label) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!calibState.isLearning) {
                                Button(
                                    onClick = {
                                        offRoadRecorder.startLearning(
                                            durationSec = calibDurationSec,
                                            telemetrySource = telemetrySource,
                                            mountLocation = activeMountLocation
                                        )
                                    }
                                ) {
                                    Text(if (calibState.recommendation != null) "Re-Learn Ride Profile" else "Start Off-Road Learning")
                                }
                            } else {
                                Button(onClick = { offRoadRecorder.finishAndCalculate() }) {
                                    Text("Stop & Calculate")
                                }
                                OutlinedButton(onClick = { offRoadRecorder.cancel() }) {
                                    Text("Cancel")
                                }
                            }
                        }

                        if (calibState.isLearning) {
                            if (calibState.targetDurationSec > 0) {
                                LinearProgressIndicator(
                                    progress = { (calibState.elapsedSec / calibState.targetDurationSec.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Learning %.0fs (%s · %s · %s) · Gyro:%s %.0f°/s · Shock:%s %.2fG · Valid: %dG/%dS",
                                    calibState.elapsedSec,
                                    calibState.liveTerrain.label,
                                    calibState.mountLocation.shortLabel,
                                    calibState.activeSourceLabel,
                                    calibState.gyroStatus.label,
                                    calibState.liveGyroDegS,
                                    calibState.shockStatus.label,
                                    calibState.liveShockG,
                                    calibState.validGyroSamples,
                                    calibState.validShockSamples
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        calibState.recommendation?.let { rec ->
                            val qualityColor = when (rec.quality) {
                                com.assistant.gemini.gesture.CalibrationQuality.EXCELLENT,
                                com.assistant.gemini.gesture.CalibrationQuality.GOOD -> MaterialTheme.colorScheme.secondary
                                com.assistant.gemini.gesture.CalibrationQuality.FAIR -> MaterialTheme.colorScheme.primary
                                com.assistant.gemini.gesture.CalibrationQuality.INSUFFICIENT -> MaterialTheme.colorScheme.error
                            }
                            Text(
                                text = "Quality: ${rec.quality.label} — ${rec.qualityReason}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = qualityColor
                            )
                            Text(
                                text = "Calculated: ${rec.summaryText}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        helmetMode = rec.recommendedDampingConfig.helmetMode
                                        glovesMode = rec.recommendedDampingConfig.glovesMode
                                        vibrationDamping = rec.recommendedDampingConfig.clampedDamping
                                        violentAutoPause = rec.recommendedProtectionConfig.enabled
                                        violentGyroCutoff = rec.recommendedProtectionConfig.clampedGyroThresholdDegS
                                        violentShockCutoff = rec.recommendedProtectionConfig.clampedShockThresholdG
                                        violentResumeSec = rec.recommendedProtectionConfig.clampedResumeDelaySec
                                        lastCalibSummary = rec.summaryText
                                        app.preferences.gestureLastOffRoadCalibrationSummary = rec.summaryText
                                        pushRidingProfile()
                                    }
                                ) {
                                    Text("Apply Learned Settings")
                                }
                                if (activeVehicleProfile != null) {
                                    OutlinedButton(
                                        onClick = {
                                            helmetMode = rec.recommendedDampingConfig.helmetMode
                                            glovesMode = rec.recommendedDampingConfig.glovesMode
                                            vibrationDamping = rec.recommendedDampingConfig.clampedDamping
                                            violentAutoPause = rec.recommendedProtectionConfig.enabled
                                            violentGyroCutoff = rec.recommendedProtectionConfig.clampedGyroThresholdDegS
                                            violentShockCutoff = rec.recommendedProtectionConfig.clampedShockThresholdG
                                            violentResumeSec = rec.recommendedProtectionConfig.clampedResumeDelaySec
                                            lastCalibSummary = rec.summaryText
                                            app.preferences.gestureLastOffRoadCalibrationSummary = rec.summaryText
                                            pushRidingProfile()
                                            val updated = app.preferences.buildCurrentVehicleProfile(
                                                id = activeVehicleProfile.id,
                                                name = activeVehicleProfile.name,
                                                mountLocation = rec.mountLocation,
                                                preferredTerrain = rec.detectedTerrain
                                            )
                                            vehicleProfiles = app.preferences.upsertVehicleProfile(updated)
                                        }
                                    ) {
                                        Text("Apply & Update '${activeVehicleProfile.name}'")
                                    }
                                }
                            }
                        }

                        if (!calibState.error.isNullOrBlank()) {
                            Text(
                                text = calibState.error!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (lastCalibSummary.isNotBlank() && calibState.recommendation == null) {
                            Text(
                                text = "Last learned: $lastCalibSummary",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Calibration History Viewer (compare & re-apply past Highway/Gravel/Washboard/Single-Track rides)
                        if (calibrationHistory.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.background)
                            Text(
                                text = "Calibration History (${calibrationHistory.size} saved rides)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            calibrationHistory.take(8).forEach { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.background)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${entry.label} [${entry.quality.label}]",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "%.0fs · RMS %.0f°/s / %.2fG · Damp %d%% · Prot >%.0f°/s / %.1fG",
                                                entry.durationSec,
                                                entry.rmsGyroDegS,
                                                entry.rmsShockG,
                                                (entry.recommendedDamping * 100f).roundToInt(),
                                                entry.recommendedGyroCutoffDegS,
                                                entry.recommendedShockCutoffG
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            vibrationDamping = entry.recommendedDamping
                                            violentGyroCutoff = entry.recommendedGyroCutoffDegS
                                            violentShockCutoff = entry.recommendedShockCutoffG
                                            violentResumeSec = entry.recommendedResumeDelaySec
                                            activeMountLocation = entry.mountLocation
                                            lastCalibSummary = entry.summaryText
                                            app.preferences.gestureLastOffRoadCalibrationSummary = entry.summaryText
                                            pushRidingProfile()
                                        }
                                    ) {
                                        Text("Apply")
                                    }
                                    IconButton(
                                        onClick = {
                                            calibrationHistory = app.preferences.deleteCalibrationHistoryEntry(entry.id)
                                        }
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete history entry")
                                    }
                                }
                            }
                        }
                    }
                }

                if (showSaveProfileDialog) {
                    AlertDialog(
                        onDismissRequest = { showSaveProfileDialog = false },
                        title = { Text("Save Vehicle Profile") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Saves your current Vibration Damping, Violent-Motion Protection, Telemetry Source, Mount Location, and optional target Terrain for automatic condition matching.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                OutlinedTextField(
                                    value = newProfileName,
                                    onValueChange = { newProfileName = it },
                                    label = { Text("Bike / Config Name") },
                                    placeholder = { Text("e.g. KTM 890 Adv Single-Track") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("Phone Mounting Location:", style = MaterialTheme.typography.labelMedium)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PhoneMountLocation.entries.forEach { loc ->
                                        FilterChip(
                                            selected = newProfileMount == loc,
                                            onClick = { newProfileMount = loc },
                                            label = { Text(loc.shortLabel) }
                                        )
                                    }
                                }
                                Text("Target Terrain (for optional Auto-Match):", style = MaterialTheme.typography.labelMedium)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = newProfileTerrain == null,
                                        onClick = { newProfileTerrain = null },
                                        label = { Text("Any") }
                                    )
                                    com.assistant.gemini.gesture.TerrainState.entries
                                        .filter { it != com.assistant.gemini.gesture.TerrainState.STATIONARY }
                                        .forEach { tr ->
                                            FilterChip(
                                                selected = newProfileTerrain == tr,
                                                onClick = { newProfileTerrain = tr },
                                                label = { Text(tr.label) }
                                            )
                                        }
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = newProfileName.trim().isNotEmpty(),
                                onClick = {
                                    activeMountLocation = newProfileMount
                                    pushRidingProfile()
                                    val profile = app.preferences.buildCurrentVehicleProfile(
                                        id = UUID.randomUUID().toString(),
                                        name = newProfileName.trim(),
                                        mountLocation = newProfileMount,
                                        preferredTerrain = newProfileTerrain
                                    )
                                    vehicleProfiles = app.preferences.upsertVehicleProfile(profile)
                                    app.preferences.activeVehicleProfileId = profile.id
                                    activeVehicleProfileId = profile.id
                                    showSaveProfileDialog = false
                                }
                            ) {
                                Text("Save Profile")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showSaveProfileDialog = false }) {
                                Text("Cancel")
                            }
                        }
                    )
                }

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

                // MediaPipe Hand Landmarker (~7.8 MB) for 1–5 Fingers, Nose Touch & Hand Symbols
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

                HorizontalDivider(color = MaterialTheme.colorScheme.surface)

                // Custom Gesture Builder (Hand Symbols + Hand Motions)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Custom Gestures (${customGestures.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(onClick = { showBuildGestureDialog = true }) {
                        Text("+ Build Gesture")
                    }
                }
                Text(
                    text = "Build your own Hand Symbols (any 5-finger sign like Thumbs Up, Rock/Horns, Shaka, Fist) or Hand Motion sequences (e.g. Left → Right) to run actions, AI commands, Tasker tasks, or apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Quick Presets (tap to add):", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CustomGesturePresets.all().forEach { preset ->
                        val alreadyAdded = customGestures.any { it.id == preset.id }
                        AssistChip(
                            enabled = !alreadyAdded,
                            onClick = {
                                val updated = customGestures + preset
                                customGestures = updated
                                app.preferences.saveCustomGestures(updated)
                            },
                            label = { Text(if (alreadyAdded) "${preset.name} ✓" else "+ ${preset.name}") }
                        )
                    }
                }

                customGestures.forEach { def ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = def.enabled,
                            onCheckedChange = { checked ->
                                val updated = customGestures.map {
                                    if (it.id == def.id) it.copy(enabled = checked) else it
                                }
                                customGestures = updated
                                app.preferences.saveCustomGestures(updated)
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(def.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${def.patternSummary()} → ${def.actionSummary()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                val updated = customGestures.filterNot { it.id == def.id }
                                customGestures = updated
                                app.preferences.saveCustomGestures(updated)
                            }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete custom gesture")
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.surface)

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

            // 2. Background Voice Mode & Camera-Cutout Dynamic Waveform Pill
            var bgNoFocusSteal by remember { mutableStateOf(app.preferences.backgroundVoiceNoFocusSteal) }
            var cutoutPillEnabled by remember { mutableStateOf(app.preferences.cutoutPillEnabled) }
            var assistantWaveColor by remember { mutableStateOf(app.preferences.cutoutAssistantColor) }
            val overlayState by app.voiceController.overlayState.collectAsState()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Camera-Cutout Voice Pill (Background Mode)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Wraps your front camera cutout with an oblong pill: gentle green waveform when listening to you, blue/red waveform when the assistant speaks, and an ✕ button to kill the session instantly — without stealing focus from your current app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Run Voice in Background (Don't Steal Focus)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Wake word, bubble taps, gestures & follow-up listening stay in the background instead of pulling this app over other apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = bgNoFocusSteal,
                        onCheckedChange = { checked ->
                            bgNoFocusSteal = checked
                            app.preferences.backgroundVoiceNoFocusSteal = checked
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Camera-Cutout Waveform Pill", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Tap the pill to interrupt & speak; long-press to bring app forward; tap ✕ to kill.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = cutoutPillEnabled && canOverlay,
                        onCheckedChange = { checked ->
                            cutoutPillEnabled = checked
                            app.preferences.cutoutPillEnabled = checked
                            if (checked && !canOverlay) {
                                FloatingBubbleOverlayService.openOverlayPermissionSettings(context)
                            } else if (!checked) {
                                com.assistant.gemini.overlay.CutoutVoiceOverlayService.hide(context)
                            }
                        }
                    )
                }

                var pillWidthDp by remember { mutableFloatStateOf(app.preferences.cutoutPillWidthDp.toFloat()) }
                var pillHeightDp by remember { mutableFloatStateOf(app.preferences.cutoutPillHeightDp.toFloat()) }
                var pillTopOffsetDp by remember { mutableFloatStateOf(app.preferences.cutoutPillTopOffsetDp.toFloat()) }
                var pillGapDp by remember { mutableFloatStateOf(app.preferences.cutoutPillCenterGapDp.toFloat()) }

                Text("Assistant Speaking Waveform Color", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("BLUE" to "Blue", "RED" to "Red", "VIOLET" to "Violet").forEach { (id, label) ->
                        FilterChip(
                            selected = assistantWaveColor.equals(id, ignoreCase = true),
                            onClick = {
                                assistantWaveColor = id
                                app.preferences.cutoutAssistantColor = id
                                com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(context)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                // Live Cutout Pill Size & Position Sliders (turn on Preview Pill to adjust live!)
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pill Width", style = MaterialTheme.typography.labelMedium)
                        Text("${pillWidthDp.toInt()} dp", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pillWidthDp,
                        onValueChange = {
                            pillWidthDp = it
                            app.preferences.cutoutPillWidthDp = it.toInt()
                            com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(context)
                        },
                        valueRange = 200f..360f
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pill Height (scales ✕ stop button)", style = MaterialTheme.typography.labelMedium)
                        Text("${pillHeightDp.toInt()} dp", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pillHeightDp,
                        onValueChange = {
                            pillHeightDp = it
                            app.preferences.cutoutPillHeightDp = it.toInt()
                            com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(context)
                        },
                        valueRange = 36f..68f
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Top Offset (Y — lower if status bar blocks ✕)", style = MaterialTheme.typography.labelMedium)
                        Text("${pillTopOffsetDp.toInt()} dp", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pillTopOffsetDp,
                        onValueChange = {
                            pillTopOffsetDp = it
                            app.preferences.cutoutPillTopOffsetDp = it.toInt()
                            com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(context)
                        },
                        valueRange = 0f..120f
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Camera Cutout Center Gap", style = MaterialTheme.typography.labelMedium)
                        Text("${pillGapDp.toInt()} dp", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pillGapDp,
                        onValueChange = {
                            pillGapDp = it
                            app.preferences.cutoutPillCenterGapDp = it.toInt()
                            com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(context)
                        },
                        valueRange = 0f..90f
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!canOverlay) {
                        Button(onClick = { FloatingBubbleOverlayService.openOverlayPermissionSettings(context) }) {
                            Text("Grant Overlay Permission")
                        }
                    } else {
                        Button(
                            onClick = {
                                cutoutPillEnabled = true
                                app.preferences.cutoutPillEnabled = true
                                app.voiceController.togglePreviewPill()
                            }
                        ) {
                            Text(if (overlayState.isPreview) "Hide Pill Preview" else "Preview Cutout Pill")
                        }
                        OutlinedButton(
                            onClick = {
                                app.preferences.resetCutoutPillDimensions()
                                pillWidthDp = app.preferences.cutoutPillWidthDp.toFloat()
                                pillHeightDp = app.preferences.cutoutPillHeightDp.toFloat()
                                pillTopOffsetDp = app.preferences.cutoutPillTopOffsetDp.toFloat()
                                pillGapDp = app.preferences.cutoutPillCenterGapDp.toFloat()
                                com.assistant.gemini.overlay.CutoutVoiceOverlayService.refreshLiveLayout(context)
                            }
                        ) {
                            Text("Reset Pill Size")
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            // 3. Movable Floating Bubbles Overlay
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
                            "Drag any bubble to move it, or LONG-PRESS any floating bubble on screen to resize and pick its individual color with live sliders!"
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
                text = "Choose Floating Bubbles (Add / Subtract / Style):",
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
                    if (isChecked && canOverlay) {
                        TextButton(
                            onClick = {
                                if (!app.preferences.floatingBubblesEnabled) {
                                    bubblesEnabled = true
                                    onToggleFloatingBubbles(true)
                                }
                                FloatingBubbleOverlayService.openCustomizerFor(context, feature)
                            }
                        ) {
                            Text("Style")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                    Text("Reset Positions")
                }
                OutlinedButton(
                    onClick = {
                        FloatingBubbleFeature.entries.forEach { f ->
                            app.preferences.resetBubbleCustomization(f.id)
                        }
                        FloatingBubbleOverlayService.refreshAllBubbles(context)
                    }
                ) {
                    Text("Reset Sizes & Colors")
                }
            }
        }
    }

    if (showBuildGestureDialog) {
        BuildCustomGestureDialog(
            onDismiss = { showBuildGestureDialog = false },
            onSave = { newDef ->
                val updated = customGestures + newDef
                customGestures = updated
                app.preferences.saveCustomGestures(updated)
                showBuildGestureDialog = false
            }
        )
    }
}

@Composable
private fun BuildCustomGestureDialog(
    onDismiss: () -> Unit,
    onSave: (CustomGestureDefinition) -> Unit
) {
    val context = LocalContext.current
    val recorder = remember { CameraGestureRecorder(context) }
    val recState by recorder.state.collectAsState()

    DisposableEffect(Unit) {
        onDispose {
            recorder.cancelRecording()
        }
    }

    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(CustomGestureKind.HAND_SYMBOL) }

    // Hand Symbol finger toggles
    var thumb by remember { mutableStateOf(true) }
    var index by remember { mutableStateOf(false) }
    var middle by remember { mutableStateOf(false) }
    var ring by remember { mutableStateOf(false) }
    var pinky by remember { mutableStateOf(true) }
    var nearNose by remember { mutableStateOf(false) }

    // Hand Motion sequence steps
    var step1 by remember { mutableStateOf(MotionDirection.LEFT) }
    var step2 by remember { mutableStateOf<MotionDirection?>(MotionDirection.RIGHT) }

    // Trigger binding
    var triggerType by remember { mutableStateOf(CustomGestureTriggerType.BUILTIN_ACTION) }
    var builtinAction by remember { mutableStateOf(CameraGestureAction.TOGGLE_FLASHLIGHT) }
    var commandText by remember { mutableStateOf("") }

    // Automatically populate Name, Type, Fingers & Motion steps when Camera Recording finishes!
    LaunchedEffect(recState.result) {
        val observed = recState.result ?: return@LaunchedEffect
        name = observed.suggestedName
        kind = observed.recommendedKind
        if (observed.handFramesDetected > 0) {
            thumb = observed.thumb
            index = observed.index
            middle = observed.middle
            ring = observed.ring
            pinky = observed.pinky
            nearNose = observed.nearNose
        }
        if (observed.motionSequence.isNotEmpty()) {
            step1 = observed.motionSequence[0]
            step2 = observed.motionSequence.getOrNull(1)
        }
    }

    AlertDialog(
        onDismissRequest = {
            recorder.cancelRecording()
            onDismiss()
        },
        title = { Text("Build New Custom Gesture") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Camera-Guided Gesture Recorder & Auto-Namer
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Record with Camera (Auto-Name by Observed Motion)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Perform your hand sign or hand movement in front of the camera (~3s). The app identifies the observed fingers and motion trajectory and names the gesture automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !recState.isRecording,
                            onClick = { recorder.startRecording(durationMs = 2800L) }
                        ) {
                            Text(
                                when {
                                    recState.isRecording -> "Recording..."
                                    recState.result != null -> "Re-Record with Camera"
                                    else -> "Record with Camera"
                                }
                            )
                        }
                        if (recState.isRecording) {
                            OutlinedButton(onClick = { recorder.cancelRecording() }) {
                                Text("Stop")
                            }
                        }
                    }

                    val previewBmp = recState.previewBitmap
                    if (previewBmp != null && !previewBmp.isRecycled) {
                        Image(
                            bitmap = previewBmp.asImageBitmap(),
                            contentDescription = "Front camera gesture preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    }

                    if (recState.isRecording) {
                        LinearProgressIndicator(
                            progress = { recState.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (recState.liveHint.isNotBlank()) {
                        Text(
                            text = recState.liveHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!recState.error.isNullOrBlank()) {
                        Text(
                            text = recState.error!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Gesture Name (Auto-Filled or Edit)") },
                    placeholder = { Text("e.g. 2-Finger Peace Swipe Right or Thumbs Up Hold") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Gesture Type", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CustomGestureKind.entries.forEach { k ->
                        FilterChip(
                            selected = kind == k,
                            onClick = { kind = k },
                            label = { Text(k.label) }
                        )
                    }
                }

                if (kind == CustomGestureKind.HAND_SYMBOL) {
                    Text("Extended Fingers (select exact sign):", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = thumb, onClick = { thumb = !thumb }, label = { Text("Thumb") })
                        FilterChip(selected = index, onClick = { index = !index }, label = { Text("Index") })
                        FilterChip(selected = middle, onClick = { middle = !middle }, label = { Text("Middle") })
                        FilterChip(selected = ring, onClick = { ring = !ring }, label = { Text("Ring") })
                        FilterChip(selected = pinky, onClick = { pinky = !pinky }, label = { Text("Pinky") })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = nearNose, onCheckedChange = { nearNose = it })
                        Text("Require hand near nose / visor", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text("Motion Step 1:", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MotionDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = step1 == dir,
                                onClick = { step1 = dir },
                                label = { Text("${dir.arrow} ${dir.label}") }
                            )
                        }
                    }
                    Text("Motion Step 2 (optional combo):", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = step2 == null,
                            onClick = { step2 = null },
                            label = { Text("None (1-step)") }
                        )
                        MotionDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = step2 == dir,
                                onClick = { step2 = dir },
                                label = { Text("${dir.arrow} ${dir.label}") }
                            )
                        }
                    }
                }

                Text("Action When Triggered:", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CustomGestureTriggerType.entries.forEach { t ->
                        FilterChip(
                            selected = triggerType == t,
                            onClick = { triggerType = t },
                            label = { Text(t.label) }
                        )
                    }
                }

                if (triggerType == CustomGestureTriggerType.BUILTIN_ACTION) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            CameraGestureAction.START_VOICE_MIC,
                            CameraGestureAction.ANSWER_YES,
                            CameraGestureAction.ANSWER_NO,
                            CameraGestureAction.TOGGLE_FLASHLIGHT,
                            CameraGestureAction.BRING_APP_FORWARD,
                            CameraGestureAction.PRIVACY_SHHH_MUTE,
                            CameraGestureAction.BOOKMARK_TO_MEMORY,
                            CameraGestureAction.MUTE_STOP_SPEECH
                        ).forEach { act ->
                            FilterChip(
                                selected = builtinAction == act,
                                onClick = { builtinAction = act },
                                label = { Text(act.shortLabel) }
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        label = {
                            Text(
                                when (triggerType) {
                                    CustomGestureTriggerType.AI_COMMAND -> "AI Command (e.g. Navigate home with OsmAnd)"
                                    CustomGestureTriggerType.TASKER_TASK -> "Exact Tasker Task Name"
                                    CustomGestureTriggerType.LAUNCH_APP -> "App Name (e.g. Spotify, OsmAnd)"
                                    else -> "Command"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !recState.isRecording,
                onClick = {
                    recorder.cancelRecording()
                    val seq = if (kind == CustomGestureKind.HAND_MOTION) {
                        listOfNotNull(step1, step2)
                    } else {
                        emptyList()
                    }
                    val finalName = name.trim().ifEmpty {
                        if (kind == CustomGestureKind.HAND_SYMBOL) "Custom Hand Sign" else "Custom Motion"
                    }
                    onSave(
                        CustomGestureDefinition(
                            id = "custom_${UUID.randomUUID().toString().take(8)}",
                            name = finalName,
                            kind = kind,
                            enabled = true,
                            thumb = thumb,
                            index = index,
                            middle = middle,
                            ring = ring,
                            pinky = pinky,
                            nearNose = nearNose,
                            motionSequence = seq,
                            triggerType = triggerType,
                            builtinActionName = builtinAction.name,
                            commandText = commandText.trim()
                        )
                    )
                }
            ) {
                Text("Save Gesture")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    recorder.cancelRecording()
                    onDismiss()
                }
            ) {
                Text("Cancel")
            }
        }
    )
}

private fun formatVibrationDampingLabel(damping: Float): String {
    val pct = (damping.coerceIn(0f, RidingGestureProfile.MAX_VIBRATION_DAMPING) * 100f).roundToInt()
    val tier = when {
        pct <= 5 -> "Off"
        pct <= 35 -> "Light"
        pct <= 75 -> "Motorcycle Street"
        pct <= 115 -> "Rough V-Twin"
        pct <= 160 -> "Motorcycle Off-Road"
        else -> "Extreme Off-Road"
    }
    return "$tier ($pct%)"
}

private fun formatSensitivityLabel(sens: Float): String {
    val tier = when {
        sens <= 0.55f -> "Low"
        sens < 0.85f -> "Gentle"
        sens <= 1.20f -> "Balanced"
        sens < 1.65f -> "Sensitive"
        else -> "High"
    }
    return String.format(Locale.US, "%s (%.2fx)", tier, sens)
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

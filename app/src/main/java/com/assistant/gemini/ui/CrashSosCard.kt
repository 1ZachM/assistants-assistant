package com.assistant.gemini.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.gesture.HandGestureCameraService
import com.assistant.gemini.sos.CrashSosConfig
import com.assistant.gemini.sos.CrashSosTriggerEvent
import com.assistant.gemini.sos.SosAlarmAudioPlayer
import com.assistant.gemini.sos.SosAlarmSound
import com.assistant.gemini.sos.SosAlertActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Settings UI for **Motorcycle Crash / Violent-Shock SOS Adaptation**:
 * - Detects single severe or clustered violent impacts followed by complete stillness (and optional silence).
 * - Launches a full-screen flashing bright red SOS screen with escalating alarm volume, vibration,
 *   verbal countdown warnings, and gloved-hand 2-tap cancel confirmation.
 * - Supports built-in alarms AND importing a custom user MP3/WAV/OGG alarm file.
 * - Includes a Safe Test Drill button to test the full screen + alarm without messaging real contacts.
 */
@Composable
fun CrashSosCard(
    app: AssistantApp,
    onSosEnabledChanged: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gestureState by HandGestureCameraService.state.collectAsState()

    var config by remember { mutableStateOf(app.preferences.currentCrashSosConfig()) }
    var audioImportStatus by remember { mutableStateOf("") }
    var isPreviewingSound by remember { mutableStateOf(false) }
    var hasSmsPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val previewPlayer = remember { SosAlarmAudioPlayer(context) }
    DisposableEffect(Unit) {
        onDispose { previewPlayer.stop() }
    }

    fun updateConfig(updated: CrashSosConfig) {
        config = updated
        app.preferences.saveCrashSosConfig(updated)
        onSosEnabledChanged?.invoke(updated.enabled)
    }

    val smsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSmsPerm = granted
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val res = SosAlarmAudioPlayer.importCustomAlarmAudio(context, uri)
            res.onSuccess { (path, label) ->
                updateConfig(
                    config.copy(
                        alarmSound = SosAlarmSound.CUSTOM_AUDIO,
                        customAlarmPath = path,
                        customAlarmLabel = label
                    )
                )
                audioImportStatus = "Imported custom alarm audio: $label"
            }.onFailure { err ->
                audioImportStatus = "Audio import failed: ${err.message}"
            }
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Crash & Violent-Shock SOS Adaptation",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "If a violent shock or crash cluster is followed by complete stillness, flashes a bright red SOS screen with escalating alarm & spoken warnings, then dispatches GPS SOS if not cancelled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { enabled ->
                        updateConfig(config.copy(enabled = enabled))
                    }
                )
            }

            if (gestureState.sosStatusText.isNotBlank()) {
                Text(
                    text = "Live SOS Monitor: ${gestureState.sosStatusText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // 1. Impact & Stillness Detection Sensitivity
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Impact & Stillness Detection", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Crash Shock Threshold", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = String.format(Locale.US, "%.1f G", config.clampedShockG),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = config.clampedShockG,
                        onValueChange = { raw ->
                            val snapped = ((raw * 5f).roundToInt() / 5f).coerceIn(
                                CrashSosConfig.MIN_IMPACT_SHOCK_G,
                                CrashSosConfig.MAX_IMPACT_SHOCK_G
                            )
                            updateConfig(config.copy(impactShockThresholdG = snapped))
                        },
                        valueRange = CrashSosConfig.MIN_IMPACT_SHOCK_G..CrashSosConfig.MAX_IMPACT_SHOCK_G,
                        steps = 29
                    )
                }

                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Crash Rotational Snap Threshold", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "${config.clampedGyroDegS.roundToInt()}°/s",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = config.clampedGyroDegS,
                        onValueChange = { raw ->
                            val snapped = ((raw / 20f).roundToInt() * 20f).coerceIn(
                                CrashSosConfig.MIN_IMPACT_GYRO_DEG_S,
                                CrashSosConfig.MAX_IMPACT_GYRO_DEG_S
                            )
                            updateConfig(config.copy(impactGyroThresholdDegS = snapped))
                        },
                        valueRange = CrashSosConfig.MIN_IMPACT_GYRO_DEG_S..CrashSosConfig.MAX_IMPACT_GYRO_DEG_S,
                        steps = 21
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Stillness Confirmation Delay", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "${config.clampedStillnessSec}s still",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CrashSosConfig.STILLNESS_PRESETS_SEC.forEach { sec ->
                            FilterChip(
                                selected = config.clampedStillnessSec == sec,
                                onClick = { updateConfig(config.copy(stillnessDurationSec = sec)) },
                                label = { Text("${sec}s") }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Require Post-Impact Silence", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Waits for both complete stillness and low ambient noise (gracefully bypassed if mic is unavailable).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.requireSilence,
                        onCheckedChange = { updateConfig(config.copy(requireSilence = it)) }
                    )
                }
            }

            // 2. Adjustable SOS Countdown & Escalating Alarm Sound Picker
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Countdown Timer & Escalating Alarm Sound", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Time Before SOS Sends", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = "${config.clampedCountdownSec}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = config.clampedCountdownSec.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(
                            CrashSosConfig.MIN_COUNTDOWN_SEC,
                            CrashSosConfig.MAX_COUNTDOWN_SEC
                        )
                        updateConfig(config.copy(countdownDurationSec = snapped))
                    },
                    valueRange = CrashSosConfig.MIN_COUNTDOWN_SEC.toFloat()..CrashSosConfig.MAX_COUNTDOWN_SEC.toFloat(),
                    steps = 20
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CrashSosConfig.COUNTDOWN_PRESETS_SEC.forEach { sec ->
                        FilterChip(
                            selected = config.clampedCountdownSec == sec,
                            onClick = { updateConfig(config.copy(countdownDurationSec = sec)) },
                            label = { Text("${sec}s") }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.surface)

                Text("Alarm Sound (Escalates 35% → 100% Volume)", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SosAlarmSound.entries.forEach { snd ->
                        FilterChip(
                            selected = config.alarmSound == snd,
                            onClick = { updateConfig(config.copy(alarmSound = snd)) },
                            label = { Text(snd.shortLabel) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                    ) {
                        Text(
                            if (config.customAlarmLabel.isNotBlank()) "Change MP3 (${config.customAlarmLabel.take(18)})"
                            else "Import Custom MP3 / Audio"
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (isPreviewingSound) {
                                previewPlayer.stop()
                                isPreviewingSound = false
                            } else {
                                isPreviewingSound = true
                                previewPlayer.start(config.alarmSound, config.customAlarmPath, initialGain = 0.55f)
                                scope.launch {
                                    delay(3_000L)
                                    previewPlayer.stop()
                                    isPreviewingSound = false
                                }
                            }
                        }
                    ) {
                        Text(if (isPreviewingSound) "Stop Preview" else "Preview Sound (3s)")
                    }
                }
                if (audioImportStatus.isNotBlank()) {
                    Text(
                        text = audioImportStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // 3. Emergency Dispatch Channels (SMS, Telegram, Tasker)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Emergency Contacts & Dispatch Channels", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                OutlinedTextField(
                    value = config.emergencyPhoneNumber,
                    onValueChange = { updateConfig(config.copy(emergencyPhoneNumber = it)) },
                    label = { Text("Emergency SMS Phone Number (Optional)") },
                    placeholder = { Text("+15551234567") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (config.emergencyPhoneNumber.isNotBlank() && !hasSmsPerm) {
                    OutlinedButton(onClick = { smsPermLauncher.launch(Manifest.permission.SEND_SMS) }) {
                        Text("Grant Direct SMS Permission")
                    }
                }

                OutlinedTextField(
                    value = config.emergencyTelegramContact,
                    onValueChange = { updateConfig(config.copy(emergencyTelegramContact = it)) },
                    label = { Text("Emergency Telegram Contact / Username (Optional)") },
                    placeholder = { Text("e.g. Amanda or @username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = config.emergencyTaskerTask,
                    onValueChange = { updateConfig(config.copy(emergencyTaskerTask = it)) },
                    label = { Text("Emergency Tasker Task Name (Optional)") },
                    placeholder = { Text("e.g. MotorcycleCrashSOS") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = config.customSosMessage,
                    onValueChange = { updateConfig(config.copy(customSosMessage = it)) },
                    label = { Text("SOS Message (GPS & impact telemetry auto-appended)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 4. Safe Test Drill Button
            Button(
                onClick = {
                    SosAlertActivity.launch(
                        context = context,
                        event = CrashSosTriggerEvent(
                            peakShockG = config.clampedShockG + 0.8f,
                            peakGyroDegS = config.clampedGyroDegS + 40f,
                            stillnessDurationSec = config.clampedStillnessSec.toFloat(),
                            impactCount = 1,
                            sourceLabel = "Safe Test Drill",
                            timestampMs = System.currentTimeMillis(),
                            isTestDrill = true
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFB91C1C),
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Test Flashing Red SOS Alert (Safe Drill — No Message Sent)")
            }
        }
    }
}

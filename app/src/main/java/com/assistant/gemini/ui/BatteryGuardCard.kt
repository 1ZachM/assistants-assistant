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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.power.BatteryDrainFeature
import kotlin.math.roundToInt

/**
 * Low-Battery Auto-Shutoff ("Battery Guard") Settings Card.
 *
 * Lets the user pick an exact battery cutoff percentage (slider + scrollable presets) and select
 * which high-drain features (Hotword Wake, Camera Gestures, Floating Bubbles, Extended Follow-Up
 * Mic, Wear Companion, Auto Cloud Backup) automatically shut off when unplugged battery drops
 * below that cutoff, with optional automatic resume when charging.
 */
@Composable
fun BatteryGuardCard(
    app: AssistantApp
) {
    val guardState by app.batteryGuardManager.state.collectAsState()
    val chargerStatus by app.fastChargerMonitor.status.collectAsState()

    var enabled by remember { mutableStateOf(app.preferences.batteryGuardEnabled) }
    var thresholdPct by remember { mutableIntStateOf(app.preferences.batteryGuardThresholdPercent) }
    var resumeOnCharge by remember { mutableStateOf(app.preferences.batteryGuardResumeOnCharge) }
    var selectedFeatures by remember { mutableStateOf(app.preferences.batteryGuardFeatures) }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Low-Battery Auto-Shutoff (Battery Guard)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Battery: ${chargerStatus.batteryPercent}% · ${if (chargerStatus.isPluggedIn) "Charging" else "Unplugged"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (guardState.isActive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        enabled = checked
                        app.preferences.batteryGuardEnabled = checked
                        app.batteryGuardManager.evaluateNow()
                    }
                )
            }

            Text(
                text = "Automatically shut off selected battery-drain features when unplugged battery drops to or below your chosen cutoff.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Slider + Scrollable Battery Cutoff Selector
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Shutoff Battery Level", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "$thresholdPct%",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = thresholdPct.toFloat(),
                    onValueChange = { raw ->
                        val rounded = (raw / 5f).roundToInt() * 5
                        val clamped = rounded.coerceIn(5, 60)
                        thresholdPct = clamped
                        app.preferences.batteryGuardThresholdPercent = clamped
                        app.batteryGuardManager.evaluateNow()
                    },
                    valueRange = 5f..60f,
                    steps = 10,
                    enabled = enabled
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppPreferences.BATTERY_GUARD_PRESETS.forEach { pct ->
                        FilterChip(
                            selected = thresholdPct == pct,
                            enabled = enabled,
                            onClick = {
                                thresholdPct = pct
                                app.preferences.batteryGuardThresholdPercent = pct
                                app.batteryGuardManager.evaluateNow()
                            },
                            label = { Text("$pct%") }
                        )
                    }
                }
            }

            // Selectable features to turn off at low battery
            Text(
                text = "Features to Turn Off Below $thresholdPct%:",
                style = MaterialTheme.typography.labelLarge
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BatteryDrainFeature.entries.forEach { feature ->
                    val checked = feature.id in selectedFeatures
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = enabled,
                            onCheckedChange = { isChecked ->
                                val next = if (isChecked) {
                                    selectedFeatures + feature.id
                                } else {
                                    selectedFeatures - feature.id
                                }
                                selectedFeatures = next
                                app.preferences.batteryGuardFeatures = next
                                app.batteryGuardManager.evaluateNow()
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = feature.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = feature.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Resume When Charging / Charged (+5%)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Automatically restores features paused by Battery Guard once you plug in or charge 5% above cutoff.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = resumeOnCharge,
                    enabled = enabled,
                    onCheckedChange = { checked ->
                        resumeOnCharge = checked
                        app.preferences.batteryGuardResumeOnCharge = checked
                        app.batteryGuardManager.evaluateNow()
                    }
                )
            }

            Text(
                text = "Status: ${guardState.statusSummary}",
                style = MaterialTheme.typography.labelSmall,
                color = if (guardState.isActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
    }
}

package com.assistant.gemini.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.data.AppPreferences

@Composable
fun AppearanceAndThemeCard(app: AssistantApp) {
    val themeSettings by app.themeSettings.collectAsState()
    var showCustomPicker by remember { mutableStateOf(false) }

    val initialHsv = remember(themeSettings.accentArgb) {
        ThemePaletteBuilder.argbToHsv(themeSettings.accentArgb)
    }
    var hue by remember(themeSettings.accentArgb) { mutableFloatStateOf(initialHsv.first) }
    var sat by remember(themeSettings.accentArgb) { mutableFloatStateOf(initialHsv.second) }
    var value by remember(themeSettings.accentArgb) { mutableFloatStateOf(initialHsv.third.coerceAtLeast(0.25f)) }
    var hexInput by remember(themeSettings.accentArgb) {
        mutableStateOf(ThemePaletteBuilder.formatHexRgb(themeSettings.accentArgb))
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Appearance, Theme & Colors", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(themeSettings.accentArgb))
                        .border(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f), CircleShape)
                )
            }

            // Theme Mode Picker
            Text("Theme Mode", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeSettings.themeMode == mode,
                        onClick = {
                            val oled = if (mode == AppThemeMode.OLED_DARK) true else themeSettings.oledBlackEnabled
                            app.updateThemeSettings(
                                themeSettings.copy(themeMode = mode, oledBlackEnabled = oled)
                            )
                        },
                        label = { Text(mode.label) }
                    )
                }
            }

            // Dedicated OLED Pure Black Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pure OLED Black", fontWeight = FontWeight.Medium)
                    Text(
                        "Uses true #000000 black backgrounds and ultra-dark surfaces whenever dark theme is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = themeSettings.oledBlackEnabled || themeSettings.themeMode == AppThemeMode.OLED_DARK,
                    onCheckedChange = { enabled ->
                        val nextMode = if (!enabled && themeSettings.themeMode == AppThemeMode.OLED_DARK) {
                            AppThemeMode.DARK
                        } else {
                            themeSettings.themeMode
                        }
                        app.updateThemeSettings(
                            themeSettings.copy(themeMode = nextMode, oledBlackEnabled = enabled)
                        )
                    }
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            // Accent Color Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Accent Color (${ThemePaletteBuilder.formatHexRgb(themeSettings.accentArgb)})",
                    style = MaterialTheme.typography.labelLarge
                )
                TextButton(onClick = { showCustomPicker = !showCustomPicker }) {
                    Text(if (showCustomPicker) "Hide Picker" else "Custom Color")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ThemePaletteBuilder.ACCENT_PRESETS.forEach { preset ->
                    val selected = themeSettings.accentArgb == preset.argb
                    val checkTint = if (ThemePaletteBuilder.shouldUseDarkTextOn(preset.argb)) {
                        Color.Black
                    } else {
                        Color.White
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(preset.argb))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable {
                                    app.updateThemeSettings(themeSettings.copy(accentArgb = preset.argb))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = preset.name,
                                    tint = checkTint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (showCustomPicker) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Custom Color Picker", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                    // Hue slider
                    Text("Hue (${hue.toInt()}°)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = hue,
                        onValueChange = { newHue ->
                            hue = newHue
                            val argb = ThemePaletteBuilder.hsvToArgb(hue, sat, value)
                            hexInput = ThemePaletteBuilder.formatHexRgb(argb)
                            app.updateThemeSettings(themeSettings.copy(accentArgb = argb))
                        },
                        valueRange = 0f..360f
                    )

                    // Saturation slider
                    Text("Saturation (${(sat * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = sat,
                        onValueChange = { newSat ->
                            sat = newSat
                            val argb = ThemePaletteBuilder.hsvToArgb(hue, sat, value)
                            hexInput = ThemePaletteBuilder.formatHexRgb(argb)
                            app.updateThemeSettings(themeSettings.copy(accentArgb = argb))
                        },
                        valueRange = 0f..1f
                    )

                    // Brightness slider
                    Text("Brightness (${(value * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = value,
                        onValueChange = { newVal ->
                            value = newVal
                            val argb = ThemePaletteBuilder.hsvToArgb(hue, sat, value)
                            hexInput = ThemePaletteBuilder.formatHexRgb(argb)
                            app.updateThemeSettings(themeSettings.copy(accentArgb = argb))
                        },
                        valueRange = 0.25f..1f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = { raw ->
                                hexInput = raw
                                ThemePaletteBuilder.parseHexColor(raw)?.let { parsed ->
                                    app.updateThemeSettings(themeSettings.copy(accentArgb = parsed))
                                }
                            },
                            label = { Text("Hex Color (#RRGGBB)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(
                            onClick = {
                                app.updateThemeSettings(
                                    ThemeSettings(
                                        themeMode = AppThemeMode.DARK,
                                        oledBlackEnabled = false,
                                        accentArgb = AppPreferences.DEFAULT_ACCENT_COLOR_ARGB
                                    )
                                )
                            }
                        ) {
                            Text("Reset")
                        }
                    }
                }
            }
        }
    }
}

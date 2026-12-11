package com.assistant.gemini.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.BuildConfig

/**
 * Reusable contextual `ⓘ` info button. Tapping opens a concise info popup with any
 * battery/limitation warning plus a button jumping directly to that section in Help.
 */
@Composable
fun InfoIconButton(
    topicId: String,
    onOpenHelpTopic: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val topic = remember(topicId) { HelpContent.findById(topicId) }
    var showDialog by remember { mutableStateOf(false) }

    if (topic == null) return

    IconButton(
        onClick = { showDialog = true },
        modifier = modifier.size(32.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "Info about ${topic.title}",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(19.dp)
        )
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = {
                Text(
                    text = topic.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = topic.summary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (!topic.batteryWarning.isNullOrBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "Battery Notice",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = topic.batteryWarning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDialog = false
                        onOpenHelpTopic(topic.id)
                    }
                ) {
                    Text("Read in Help →")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

/**
 * Full-screen internal searchable Help Center with category filters and direct deep-linking
 * from any contextual `ⓘ` info popup.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpCenterScreen(
    initialTopicId: String? = null,
    onClose: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = remember { HelpContent.categories() }
    val filteredTopics = remember(searchQuery, selectedCategory) {
        HelpContent.search(searchQuery, selectedCategory)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(initialTopicId, filteredTopics) {
        if (!initialTopicId.isNullOrBlank() && searchQuery.isBlank() && selectedCategory == "All") {
            val idx = filteredTopics.indexOfFirst { it.id == initialTopicId }
            if (idx >= 0) {
                listState.animateScrollToItem(idx)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Help & Documentation", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search help (e.g. Gemma 4, Drive, DSP, battery, Porter)...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (filteredTopics.isEmpty()) {
                Text(
                    text = "No help sections matched \"$searchQuery\". Try another keyword.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(filteredTopics, key = { _, t -> t.id }) { _, topic ->
                        val isHighlighted = topic.id == initialTopicId && searchQuery.isBlank()
                        val borderMod = if (isHighlighted) {
                            Modifier.border(
                                width = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(14.dp)
                            )
                        } else {
                            Modifier
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(borderMod),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = topic.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = topic.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = topic.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!topic.batteryWarning.isNullOrBlank()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.errorContainer)
                                            .padding(8.dp)
                                    ) {
                                        Text(
                                            text = "Battery Warning: ${topic.batteryWarning}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated About, Privileged Access Limitations, Device Differences, and Battery Drain Warnings page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutAndLimitationsScreen(
    githubRepo: String,
    onClose: () -> Unit,
    onOpenHelpTopic: (String) -> Unit
) {
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About & Limitations", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // App Identity & Open Source License
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Assistant's Assistant v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Open-source Android voice assistant supporting Cloud Gemini, OpenRouter, On-Device Gemini Nano (AICore), Offline Gemma 4 / Qwen3 (LiteRT-LM), persistent SQLite AI learning memory with Google Drive sync, Telegram, OsmAnd+, Tasker, and Porter/Shizuku.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "License: GNU General Public License v3.0 (GPL-3.0) · Copyright © 2026 1ZachM",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val repo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
                            openUrl(context, "https://github.com/$repo")
                        }) {
                            Text("GitHub Repository")
                        }
                        Button(onClick = { onOpenHelpTopic(HelpContent.TOPIC_LIMITATIONS_DEVICES) }) {
                            Text("Searchable Help")
                        }
                    }
                }
            }

            // Limitations Without Privileged / Optional Integrations
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Limitations Without Privileged Access",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Assistant's Assistant works out of the box on standard non-rooted phones, but some advanced controls require optional tools:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LimitationBullet(
                        title = "Without Porter / Shizuku (ADB / Shell)",
                        detail = "Voice chat, Cloud/Offline AI, Learning Memory, Flashlight, OsmAnd+, Telegram, and App Launching ALL still work. Unavailable without Porter/Shizuku: ADB shell commands, Wi-Fi/Bluetooth system toggles, Android system/secure/global settings edits, force-stopping apps, and one-tap Tasker/Accessibility permission grants."
                    )
                    LimitationBullet(
                        title = "Without Tasker",
                        detail = "Custom Tasker task discovery and execution are unavailable. All other tools work normally. When Tasker IS installed, make sure 'Allow External Access' is enabled in Tasker → Preferences → Misc."
                    )
                    LimitationBullet(
                        title = "Without Accessibility Service",
                        detail = "Hardware Volume button triggers only work while this app is in the foreground (not globally across other apps), and on-screen UI reading/tapping + Telegram UI fallback are disabled. Android 13–17 sideloaded APKs must tap App Info → ⋮ → 'Allow restricted settings' first."
                    )
                    LimitationBullet(
                        title = "Hardware DSP 'Hey Google' Hotword Restriction",
                        detail = "Android 12–17 reserves low-power hardware DSP hotword APIs (AlwaysOnHotwordDetector / CAPTURE_AUDIO_HOTWORD) strictly for pre-installed OEM system-signed apps. Even ADB/Shizuku/Porter cannot grant system-signature permissions to user-installed apps. Use Default Digital Assistant (power button / corner swipe / BT headset) OR keep Google as Default for DSP 'Hey Google' + our Volume button & software wake-word triggers."
                    )
                    LimitationBullet(
                        title = "Without Android AICore / Unlocked Bootloader",
                        detail = "System Gemini Nano requires a supported Pixel 9+ device with updated AICore and a locked bootloader. If Gemini Nano is unavailable, use 'Offline Model' (Gemma 4 E4B/E2B or Qwen3) — same Gemma 4 architecture with zero bootloader restrictions!"
                    )
                }
            }

            // Warnings for Devices Not Set Up Like the Test Device
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Device Setup & Compatibility Warnings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Primary test device: Google Pixel 9 Pro XL (16 GB RAM, Tensor G4, Android 17, Porter/Shizuku, Tasker, OsmAnd+, Telegram). If your phone or tablet differs:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LimitationBullet(
                        title = "RAM Limits for Offline LLMs",
                        detail = "Gemma 4 E4B (~3.66 GB) requires 12 GB+ RAM and may crash or be killed by Android OOM on 6–8 GB devices. Use Gemma 4 E2B on 8 GB phones, or Qwen3 0.6B INT4 (~332 MB) on 4–6 GB devices."
                    )
                    LimitationBullet(
                        title = "Non-Pixel GPU Drivers (OpenCL)",
                        detail = "Some Snapdragon/MediaTek/Exynos phones restrict OpenCL access for third-party apps. Keep Hardware Accelerator on 'Auto (GPU → CPU)' or switch explicitly to 'CPU (Universal)'."
                    )
                    LimitationBullet(
                        title = "Aggressive OEM Battery Killers (Samsung / Xiaomi / OnePlus)",
                        detail = "OEM background restrictions may kill the Wake Word service or Accessibility Service when the screen locks. Set Assistant's Assistant to 'Unrestricted' battery usage in Android App Info."
                    )
                    LimitationBullet(
                        title = "Google Drive OAuth Setup",
                        detail = "Built-in Google Drive Sign-In requires an Android OAuth 2.0 Client ID matching package com.assistant.gemini and this APK's SHA-1 fingerprint (copyable from the AI Memory Sync card). Without OAuth, use the Local .db Export/Import SAF buttons to save straight into the Google Drive app, Nextcloud, or MEGA."
                    )
                }
            }

            // Battery Drain Warnings
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Battery Drain Warnings (Optional Settings)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    BatteryImpactRow(
                        feature = "Hands-Free Wake Phrase (Continuous Mic)",
                        level = "HIGH",
                        detail = "Keeps a foreground microphone service listening continuously. Disable when not needed and prefer Hardware Volume Trigger or Default Assistant button."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.background)
                    BatteryImpactRow(
                        feature = "Large Local Offline LLMs (Gemma 4 E4B / E2B)",
                        level = "HIGH (Active)",
                        detail = "Heavy GPU/CPU draw and device warmth during local generation. Tap 'Unload RAM' when idle; cloud Gemini uses much less battery when online."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.background)
                    BatteryImpactRow(
                        feature = "Conversation Follow-Up > 30s or Continuous",
                        level = "MEDIUM–HIGH",
                        detail = "Silently re-arms the speech recognizer across long idle periods. Use 8s–30s for daily use or say 'that's all' to close early."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.background)
                    BatteryImpactRow(
                        feature = "Accessibility Service & Hardware Volume Triggers",
                        level = "VERY LOW",
                        detail = "Event-driven with negligible standby drain — best primary trigger for all-day battery life."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.background)
                    BatteryImpactRow(
                        feature = "WorkManager Drive Auto-Backup",
                        level = "VERY LOW",
                        detail = "Runs briefly only when new memories are learned and a network connection is available."
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LimitationBullet(title: String, detail: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.background)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun BatteryImpactRow(feature: String, level: String, detail: String) {
    val badgeColor = when {
        level.startsWith("HIGH") -> Color(0xFFEF4444)
        level.startsWith("MEDIUM") -> Color(0xFFF59E0B)
        else -> Color(0xFF10B981)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = feature,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = level,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

package com.assistant.gemini.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.ai.AiProvider
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.telegram.TdAuthUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupWizardScreen(
    app: AssistantApp,
    hasMicPermission: Boolean,
    hasLocationPermission: Boolean,
    hasTaskerPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestTaskerPermission: () -> Unit,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val totalSteps = 6
    var step by remember { mutableIntStateOf(0) }

    val tdAuthState by app.tdLibManager.authState.collectAsState()
    val tdError by app.tdLibManager.lastError.collectAsState()
    val isAccessibilityConnected by AssistantAccessibilityService.isConnected.collectAsState()
    val porterState by app.porterController.uiState.collectAsState()
    var batteryUnoptimized by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
    var porterAutoPrompted by remember { mutableStateOf(false) }

    // Reactive copies of preferences so wizard updates immediately
    var selectedProvider by remember { mutableStateOf(app.preferences.aiProvider) }

    var tdApiIdText by remember {
        mutableStateOf(app.preferences.telegramApiId.takeIf { it > 0 }?.toString().orEmpty())
    }
    var tdApiHashText by remember { mutableStateOf(app.preferences.telegramApiHash) }
    var phoneText by remember { mutableStateOf("") }
    var codeText by remember { mutableStateOf("") }
    var passwordText by remember { mutableStateOf("") }
    var wizardNotice by remember { mutableStateOf<String?>(null) }

    var osmandProfile by remember { mutableStateOf(app.preferences.osmandDefaultProfile) }

    var configVersion by remember { mutableIntStateOf(0) }
    val nanoState by app.geminiNanoClient.uiState.collectAsState()
    val installedOfflineModels by app.offlineModelManager.installedModels.collectAsState()
    val aiKeyReady = remember(selectedProvider, configVersion, nanoState.isReady, installedOfflineModels.size) {
        when (selectedProvider) {
            AiProvider.GEMINI_NANO -> nanoState.isReady
            AiProvider.LOCAL_OFFLINE -> installedOfflineModels.isNotEmpty()
            else -> app.preferences.hasActiveAiKey()
        }
    }
    val osmandPkg = app.osmAndController.findInstalledPackage()

    // Automatically trigger Porter to ask for permissions when entering Step 5 (Porter & Tasker)!
    androidx.compose.runtime.LaunchedEffect(step, porterState.isConnected, porterState.isGranted) {
        batteryUnoptimized = isBatteryOptimizationIgnored(context)
        if (step == 4 && !porterAutoPrompted && porterState.isConnected && !porterState.isGranted && !porterState.isPermanentlyDenied) {
            porterAutoPrompted = true
            wizardNotice = app.porterController.requestPermission()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Prerequisite Setup Guide", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Step ${step + 1} of $totalSteps",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    TextButton(onClick = onFinish) {
                        Text("Skip")
                    }
                }
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step > 0) {
                    OutlinedButton(onClick = { step-- }) {
                        Text("Back")
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                if (step < totalSteps - 1) {
                    Button(onClick = { step++ }) {
                        Text("Next")
                    }
                } else {
                    Button(onClick = onFinish) {
                        Text("Finish & Start Assistant")
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LinearProgressIndicator(
                progress = { (step + 1).toFloat() / totalSteps.toFloat() },
                modifier = Modifier.fillMaxWidth()
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (step) {
                    // STEP 1: PERMISSIONS & BATTERY UNOPTIMIZATION
                    0 -> {
                        Text(
                            "1. Microphone, GPS & Battery",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Grant microphone access for voice commands, optional GPS for OsmAnd, and unoptimize battery settings so Android doesn't stop background wake listening or floating bubbles.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        WizardCard(
                            title = "Microphone Permission (Required)",
                            ready = hasMicPermission,
                            statusText = if (hasMicPermission) "Granted" else "Needed"
                        ) {
                            Text(
                                "Used when you tap the mic, say your wake phrase, or during automatic Yes/No voice confirmations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onRequestMicPermission,
                                enabled = !hasMicPermission
                            ) {
                                Text(if (hasMicPermission) "Microphone Granted" else "Grant Microphone Permission")
                            }
                        }

                        WizardCard(
                            title = "Unoptimize Battery Settings (Recommended)",
                            ready = batteryUnoptimized,
                            statusText = if (batteryUnoptimized) "Unrestricted" else "Optimized"
                        ) {
                            Text(
                                "Set battery usage to Unrestricted so Android's Doze mode does not kill background wake-word listening, camera gestures, or floating control bubbles.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        requestIgnoreBatteryOptimizations(context)
                                        batteryUnoptimized = isBatteryOptimizationIgnored(context)
                                    },
                                    enabled = !batteryUnoptimized
                                ) {
                                    Text(if (batteryUnoptimized) "Battery Unrestricted ✓" else "Unoptimize Battery")
                                }
                                OutlinedButton(
                                    onClick = {
                                        batteryUnoptimized = isBatteryOptimizationIgnored(context)
                                        if (!batteryUnoptimized) openAppInfoSettings(context)
                                    }
                                ) {
                                    Text("App Info")
                                }
                            }
                        }

                        WizardCard(
                            title = "Location Permission (Optional — OsmAnd GPS Bias)",
                            ready = hasLocationPermission,
                            statusText = if (hasLocationPermission) "Granted" else "Optional"
                        ) {
                            Text(
                                "Passes your approximate coordinates to OsmAnd so queries like 'nearest coffee shop' search near you.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onRequestLocationPermission,
                                enabled = !hasLocationPermission
                            ) {
                                Text(if (hasLocationPermission) "Location Granted" else "Grant Location Access")
                            }
                        }
                    }

                    // STEP 2: AI PROVIDER (GEMINI OR OPENROUTER)
                    1 -> {
                        Text(
                            "2. AI Brain (Cloud or On-Device)",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Connect to Gemini, ChatGPT (OpenAI), Grok (xAI), Claude (Anthropic), DeepSeek, Perplexity, Mistral, OpenRouter, local Ollama, Pixel Gemini Nano, or an offline Gemma 4 model.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AiProvider.entries.forEach { provider ->
                                FilterChip(
                                    selected = selectedProvider == provider,
                                    onClick = {
                                        selectedProvider = provider
                                        app.preferences.aiProvider = provider
                                    },
                                    label = { Text(provider.label) }
                                )
                            }
                        }

                        WizardCard(
                            title = selectedProvider.label,
                            ready = aiKeyReady,
                            statusText = if (aiKeyReady) "Ready" else "Setup"
                        ) {
                            Text(
                                text = selectedProvider.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            AiProviderConfigBody(
                                app = app,
                                provider = selectedProvider,
                                onConfigChanged = { configVersion++ }
                            )
                        }
                    }

                    // STEP 3: TELEGRAM (TDLIB + ACCESSIBILITY)
                    2 -> {
                        Text(
                            "3. Telegram Control (TDLib & Accessibility)",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Enable either or both engines. In Auto mode, TDLib sends instantly (even when locked) and Accessibility acts as fallback + cross-app UI control.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        WizardCard(
                            title = "Option A: TDLib (Instant Direct API)",
                            ready = tdAuthState is TdAuthUiState.Ready,
                            statusText = when (tdAuthState) {
                                is TdAuthUiState.Ready -> "Connected"
                                is TdAuthUiState.WaitPhoneNumber -> "Enter Phone"
                                is TdAuthUiState.WaitCode -> "Enter Code"
                                is TdAuthUiState.WaitPassword -> "2FA Needed"
                                is TdAuthUiState.Starting -> "Starting"
                                else -> "Optional / Not Set"
                            }
                        ) {
                            Text(
                                "1) Visit my.telegram.org → API development tools → copy api_id & api_hash.\n2) Tap Connect and complete the Telegram login code.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = { openUrl(context, "https://my.telegram.org") }) {
                                Text("Open my.telegram.org")
                            }
                            OutlinedTextField(
                                value = tdApiIdText,
                                onValueChange = { tdApiIdText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Telegram api_id") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            SecretTextField(
                                value = tdApiHashText,
                                onValueChange = { tdApiHashText = it },
                                label = "Telegram api_hash",
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val id = tdApiIdText.toIntOrNull() ?: 0
                                    if (id <= 0 || tdApiHashText.isBlank()) {
                                        wizardNotice = "Enter a valid numeric api_id and api_hash."
                                    } else {
                                        app.preferences.telegramApiId = id
                                        app.preferences.telegramApiHash = tdApiHashText.trim()
                                        app.tdLibManager.start(id, tdApiHashText.trim())
                                        wizardNotice = "Starting TDLib..."
                                    }
                                }
                            ) {
                                Text("Save & Connect TDLib")
                            }

                            when (val auth = tdAuthState) {
                                is TdAuthUiState.WaitPhoneNumber -> {
                                    OutlinedTextField(
                                        value = phoneText,
                                        onValueChange = { phoneText = it },
                                        label = { Text("Phone number (+1...)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(onClick = {
                                        scope.launch {
                                            val r = app.tdLibManager.submitPhoneNumber(phoneText)
                                            wizardNotice = if (r.isSuccess) "Code sent!" else r.exceptionOrNull()?.message
                                        }
                                    }) { Text("Send Login Code") }
                                }

                                is TdAuthUiState.WaitCode -> {
                                    SecretTextField(
                                        value = codeText,
                                        onValueChange = { codeText = it },
                                        label = "Verification code",
                                        keyboardType = KeyboardType.NumberPassword,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(onClick = {
                                        scope.launch {
                                            val r = app.tdLibManager.submitVerificationCode(codeText)
                                            wizardNotice = if (r.isSuccess) "Verifying..." else r.exceptionOrNull()?.message
                                        }
                                    }) { Text("Verify Code") }
                                }

                                is TdAuthUiState.WaitPassword -> {
                                    SecretTextField(
                                        value = passwordText,
                                        onValueChange = { passwordText = it },
                                        label = "2FA Password ${if (auth.passwordHint.isNotBlank()) "(${auth.passwordHint})" else ""}",
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(onClick = {
                                        scope.launch {
                                            val r = app.tdLibManager.submitPassword(passwordText)
                                            wizardNotice = if (r.isSuccess) "Signing in..." else r.exceptionOrNull()?.message
                                        }
                                    }) { Text("Submit 2FA Password") }
                                }

                                else -> Unit
                            }

                            val notice = tdError ?: wizardNotice
                            if (!notice.isNullOrBlank()) {
                                Text(
                                    text = notice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (tdError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        WizardCard(
                            title = "Option B: Android Accessibility Service",
                            ready = isAccessibilityConnected,
                            statusText = if (isAccessibilityConnected) "Enabled" else "Disabled"
                        ) {
                            Text(
                                "On Android 13+ (sideloaded APK):\n" +
                                    "1. Tap 'Open App Info' → top-right ⋮ menu → 'Allow restricted settings'.\n" +
                                    "2. Tap 'Open Accessibility Settings' → Installed apps → enable 'Assistant's Assistant UI Control'.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { openAppInfoSettings(context) }) {
                                    Text("1. Open App Info")
                                }
                                Button(onClick = { openAccessibilitySettings(context) }) {
                                    Text("2. Accessibility")
                                }
                            }
                        }
                    }

                    // STEP 4: OSMAND NAVIGATION
                    3 -> {
                        Text(
                            "4. OsmAnd Navigation",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Say 'Navigate to <place> with OsmAnd' to launch offline or online turn-by-turn navigation directly in OsmAnd.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        WizardCard(
                            title = "OsmAnd App Detection",
                            ready = osmandPkg != null,
                            statusText = osmandPkg ?: "Not Installed"
                        ) {
                            if (osmandPkg == null) {
                                Text(
                                    "Install OsmAnd or OsmAnd+ (Play Store or F-Droid) to enable OsmAnd voice navigation.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = { openUrl(context, "https://osmand.net/docs/user/start-with/download-maps/") }
                                ) {
                                    Text("Get OsmAnd")
                                }
                            } else {
                                Text(
                                    "Found $osmandPkg. Choose your default routing profile below:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            val profiles = listOf("car", "pedestrian", "bicycle", "hiking", "motorcycle", "truck")
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                profiles.forEach { profile ->
                                    FilterChip(
                                        selected = osmandProfile == profile,
                                        onClick = {
                                            osmandProfile = profile
                                            app.preferences.osmandDefaultProfile = profile
                                        },
                                        label = { Text(profile) }
                                    )
                                }
                            }

                            if (osmandPkg != null) {
                                OutlinedButton(
                                    onClick = {
                                        val res = app.osmAndController.navigateTo(
                                            destination = "Central Park",
                                            profile = osmandProfile
                                        )
                                        wizardNotice = res.message
                                    }
                                ) {
                                    Text("Test OsmAnd Launch")
                                }
                            }
                        }
                    }

                    // STEP 5: PORTER / SHIZUKU & TASKER PERMISSIONS
                    4 -> {
                        Text(
                            "5. Porter & Tasker Permissions",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Grant Porter / Shizuku access for privileged device controls & live OsmAnd favorites sync, and grant Tasker permission so the AI can run your routines.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        WizardCard(
                            title = "Porter / Shizuku Privileged Control",
                            ready = porterState.isReady,
                            statusText = porterState.statusLabel
                        ) {
                            Text(
                                text = porterState.detailMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            app.porterController.refreshAvailability()
                                            wizardNotice = app.porterController.requestPermission()
                                        }
                                    },
                                    enabled = !porterState.isReady
                                ) {
                                    Text(if (porterState.isReady) "Porter Granted ✓" else "Request Porter Permission")
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!app.porterController.openManagerApp()) {
                                            wizardNotice = "Porter / Shizuku app is not installed."
                                        }
                                    }
                                ) {
                                    Text("Open Porter")
                                }
                            }
                            if (!wizardNotice.isNullOrBlank()) {
                                Text(
                                    text = wizardNotice!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        val taskerInstalled = app.taskerController.isInstalled()
                        WizardCard(
                            title = "Tasker External Access & Run-Tasks Permission",
                            ready = taskerInstalled && hasTaskerPermission,
                            statusText = when {
                                !taskerInstalled -> "Not Installed"
                                hasTaskerPermission -> "Granted"
                                else -> "Needs Permission"
                            }
                        ) {
                            Text(
                                text = if (!taskerInstalled) {
                                    "Tasker is optional. Install Tasker to let the AI list and trigger your Tasker tasks."
                                } else {
                                    "1. Tap 'Grant Tasker Permission' so Android grants net.dinglisch.android.tasker.PERMISSION_RUN_TASKS.\n" +
                                        "2. Tap 'Open Tasker External Access' and enable Misc → Allow External Access."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (taskerInstalled) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onRequestTaskerPermission,
                                        enabled = !hasTaskerPermission
                                    ) {
                                        Text(if (hasTaskerPermission) "Tasker Granted ✓" else "Grant Tasker Permission")
                                    }
                                    OutlinedButton(
                                        onClick = { app.taskerController.openExternalAccessSettings() }
                                    ) {
                                        Text("Tasker External Access")
                                    }
                                }
                            }
                        }
                    }

                    // STEP 6: READY & VOICE EXAMPLES
                    else -> {
                        Text(
                            "6. Ready to Roll!",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Prerequisite Checklist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                ChecklistRow("Microphone Permission", hasMicPermission)
                                ChecklistRow("Battery Unrestricted", batteryUnoptimized)
                                ChecklistRow("AI Brain (${selectedProvider.label})", aiKeyReady)
                                ChecklistRow("Telegram TDLib", tdAuthState is TdAuthUiState.Ready)
                                ChecklistRow("Accessibility (UI + Button Triggers)", isAccessibilityConnected)
                                ChecklistRow("OsmAnd Installed", osmandPkg != null)
                                ChecklistRow("Tasker Permission", app.taskerController.isInstalled() && hasTaskerPermission)
                                ChecklistRow("Porter / Shizuku Ready", porterState.isReady)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Triggers, Gestures & Voice Examples", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "• Triggers & Camera Gestures:\n  Double-tap Volume Up, wake phrase (\"okay Friday\"), nod head for Yes, shake head for No, touch nose with 1 finger for Shhh/Mute, or hold up 1–5 fingers.\n\n" +
                                        "• Telegram (asks first by default):\n  \"Text Mander with Telegram: Heading home. Do you need anything sweetheart?\"\n\n" +
                                        "• Tasker & Porter:\n  \"List my Tasker tasks\" / \"Run my Bedtime routine in Tasker\"\n  \"Turn off Wi-Fi using Porter\" / \"Force stop Spotify via Porter\"\n\n" +
                                        "• OsmAnd Navigation & Favorites:\n  \"Navigate to Home with OsmAnd\" / \"List my OsmAnd favorites\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            "You can re-open this Setup Guide anytime from the Settings tab.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardCard(
    title: String,
    ready: Boolean,
    statusText: String,
    content: @Composable () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (ready) Color(0xFF34D399) else Color(0xFFFBBF24))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(statusText, style = MaterialTheme.typography.labelSmall)
                }
            }
            content()
        }
    }
}

@Composable
private fun ChecklistRow(label: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = if (ok) "Ready" else "Pending",
            style = MaterialTheme.typography.labelMedium,
            color = if (ok) Color(0xFF34D399) else Color(0xFFFBBF24),
            fontWeight = FontWeight.SemiBold
        )
    }
}

fun openUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

fun openAppInfoSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

fun openAccessibilitySettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

fun isBatteryOptimizationIgnored(context: Context): Boolean = runCatching {
    val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
    pm.isIgnoringBatteryOptimizations(context.packageName)
}.getOrDefault(false)

@android.annotation.SuppressLint("BatteryLife")
fun requestIgnoreBatteryOptimizations(context: Context) {
    val launchedDirect = runCatching {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!launchedDirect) {
        val openedList = runCatching {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!openedList) {
            openAppInfoSettings(context)
        }
    }
}

package com.assistant.gemini.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.BuildConfig
import com.assistant.gemini.R
import com.assistant.gemini.accessibility.AssistantAccessibilityService
import com.assistant.gemini.ai.AiProvider
import com.assistant.gemini.assistant.ChatEntry
import com.assistant.gemini.assistant.ChatRole
import com.assistant.gemini.assistant.PendingAction
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.data.TelegramDeliveryMode
import com.assistant.gemini.telegram.TdAuthUiState
import com.assistant.gemini.update.UpdateCheckResult
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantRootScreen(
    app: AssistantApp,
    hasMicPermission: Boolean,
    hasLocationPermission: Boolean,
    onRequestMicPermissionOnly: () -> Unit,
    onRequestMicAndListen: () -> Unit,
    onStopListening: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    var showSetupWizard by remember { mutableStateOf(!app.preferences.onboardingCompleted) }

    if (showSetupWizard) {
        SetupWizardScreen(
            app = app,
            hasMicPermission = hasMicPermission,
            hasLocationPermission = hasLocationPermission,
            onRequestMicPermission = onRequestMicPermissionOnly,
            onRequestLocationPermission = onRequestLocationPermission,
            onFinish = {
                app.preferences.onboardingCompleted = true
                showSetupWizard = false
            }
        )
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val entries by app.orchestrator.entries.collectAsState()
    val pendingAction by app.orchestrator.pendingAction.collectAsState()
    val isBusy by app.orchestrator.isBusy.collectAsState()
    val speechState by app.speechManager.state.collectAsState()
    val isSpeaking by app.ttsManager.isSpeaking.collectAsState()
    val tdAuthState by app.tdLibManager.authState.collectAsState()
    val isAccessibilityConnected by AssistantAccessibilityService.isConnected.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (selectedTab) {
                            0 -> "Assistant's Assistant"
                            1 -> "Telegram Setup"
                            else -> "Settings & Diagnostics"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    if (selectedTab == 0) {
                        TextButton(onClick = { showSetupWizard = true }) {
                            Text("Guide")
                        }
                        IconButton(onClick = { app.orchestrator.clearHistory() }) {
                            Icon(Icons.Default.Delete, contentDescription = "Clear conversation")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(painterResource(R.drawable.ic_mic), contentDescription = "Assistant") },
                    label = { Text("Assistant") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Email, contentDescription = "Telegram") },
                    label = { Text("Telegram") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> AssistantHomeTab(
                    app = app,
                    entries = entries,
                    pendingAction = pendingAction,
                    isBusy = isBusy,
                    isListening = speechState.isListening,
                    partialTranscript = speechState.partialTranscript,
                    speechError = speechState.lastError,
                    isSpeaking = isSpeaking,
                    tdReady = tdAuthState is TdAuthUiState.Ready,
                    accessibilityReady = isAccessibilityConnected,
                    onOpenSetupWizard = { showSetupWizard = true },
                    onMicClick = {
                        if (speechState.isListening) {
                            onStopListening()
                        } else {
                            app.ttsManager.stop()
                            onRequestMicAndListen()
                        }
                    },
                    onSendTypedCommand = { text ->
                        scope.launch {
                            val shouldListen = app.orchestrator.handleUserInput(text)
                            if (shouldListen) onRequestMicAndListen()
                        }
                    },
                    onConfirmPending = {
                        scope.launch { app.orchestrator.confirmPendingAction() }
                    },
                    onCancelPending = {
                        scope.launch { app.orchestrator.cancelPendingAction() }
                    }
                )

                1 -> TelegramSetupTab(
                    app = app,
                    authState = tdAuthState,
                    isAccessibilityConnected = isAccessibilityConnected
                )

                2 -> SettingsTab(
                    app = app,
                    onOpenSetupWizard = { showSetupWizard = true },
                    onRequestLocationPermission = onRequestLocationPermission
                )
            }
        }
    }
}

@Composable
private fun AssistantHomeTab(
    app: AssistantApp,
    entries: List<ChatEntry>,
    pendingAction: PendingAction?,
    isBusy: Boolean,
    isListening: Boolean,
    partialTranscript: String,
    speechError: String?,
    isSpeaking: Boolean,
    tdReady: Boolean,
    accessibilityReady: Boolean,
    onOpenSetupWizard: () -> Unit,
    onMicClick: () -> Unit,
    onSendTypedCommand: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit
) {
    val listState = rememberLazyListState()
    var typedInput by remember { mutableStateOf("") }

    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) {
            listState.animateScrollToItem(entries.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Live status strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                label = app.preferences.activeAiLabel(),
                ok = app.preferences.hasActiveAiKey()
            )
            StatusPill(
                label = "TDLib",
                ok = tdReady
            )
            StatusPill(
                label = "Accessibility",
                ok = accessibilityReady
            )
            StatusPill(
                label = "OsmAnd",
                ok = app.osmAndController.isInstalled()
            )
        }

        // Helpful reminder banner if AI API key hasn't been configured yet
        if (!app.preferences.hasActiveAiKey()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF3B2F12))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${app.preferences.activeAiLabel()} API key needed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    TextButton(onClick = onOpenSetupWizard) {
                        Text("Open Setup")
                    }
                }
            }
        }

        // Quick-try example chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(
                onClick = {
                    onSendTypedCommand("Text Mander with Telegram: Heading home. Do you need anything sweetheart?")
                },
                label = { Text("Example: Text Mander") }
            )
            AssistChip(
                onClick = {
                    onSendTypedCommand("Text Mander on Telegram immediately: I'm outside now")
                },
                label = { Text("Example: Send Immediately") }
            )
            AssistChip(
                onClick = {
                    onSendTypedCommand("Navigate to Central Park with OsmAnd")
                },
                label = { Text("Example: OsmAnd Navigate") }
            )
        }

        // Conversation feed
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(entries, key = { it.id }) { entry ->
                ChatBubble(entry)
            }
            if (isBusy) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Thinking / executing...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Pending confirmation card
        if (pendingAction != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E3A5F))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        "Awaiting Confirmation",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(pendingAction.summary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onConfirmPending,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Confirm & Send")
                        }
                        OutlinedButton(onClick = onCancelPending) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        // Live speech transcript / error banner
        if (isListening || partialTranscript.isNotBlank() || !speechError.isNullOrBlank()) {
            val bannerText = when {
                isListening && partialTranscript.isNotBlank() -> "Listening: \"$partialTranscript\""
                isListening -> "Listening... speak now"
                !speechError.isNullOrBlank() -> speechError
                else -> ""
            }
            if (bannerText.isNotBlank()) {
                Text(
                    text = bannerText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!isListening && !speechError.isNullOrBlank()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        // Bottom Voice + Text Input Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = typedInput,
                onValueChange = { typedInput = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (isSpeaking) "Speaking..." else "Type or tap mic...") },
                singleLine = true,
                trailingIcon = {
                    if (typedInput.isNotBlank()) {
                        IconButton(
                            onClick = {
                                val cmd = typedInput.trim()
                                typedInput = ""
                                onSendTypedCommand(cmd)
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command")
                        }
                    }
                }
            )
            Spacer(Modifier.width(10.dp))
            val micBg by animateColorAsState(
                targetValue = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                label = "micBg"
            )
            FloatingActionButton(
                onClick = onMicClick,
                containerColor = micBg,
                shape = CircleShape
            ) {
                Icon(
                    painter = painterResource(if (isListening) R.drawable.ic_stop else R.drawable.ic_mic),
                    contentDescription = if (isListening) "Stop listening" else "Start voice command",
                    tint = Color.Black
                )
            }
        }
    }
}

@Composable
private fun ChatBubble(entry: ChatEntry) {
    val isUser = entry.role == ChatRole.USER
    val containerColor = when (entry.role) {
        ChatRole.USER -> MaterialTheme.colorScheme.primaryContainer
        ChatRole.ASSISTANT -> MaterialTheme.colorScheme.surface
        ChatRole.TOOL -> Color(0xFF14332B)
        ChatRole.ERROR -> Color(0xFF451A1A)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = containerColor),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(if (isUser) 0.85f else 0.94f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (!entry.badge.isNullOrBlank()) {
                    Text(
                        text = entry.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, ok: Boolean) {
    val dotColor = if (ok) Color(0xFF34D399) else Color(0xFFFBBF24)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun TelegramSetupTab(
    app: AssistantApp,
    authState: TdAuthUiState,
    isAccessibilityConnected: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tdError by app.tdLibManager.lastError.collectAsState()

    var selectedMode by remember { mutableStateOf(app.preferences.telegramMode) }
    var apiIdText by remember {
        mutableStateOf(app.preferences.telegramApiId.takeIf { it > 0 }?.toString().orEmpty())
    }
    var apiHashText by remember { mutableStateOf(app.preferences.telegramApiHash) }
    var phoneText by remember { mutableStateOf("") }
    var codeText by remember { mutableStateOf("") }
    var passwordText by remember { mutableStateOf("") }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Delivery Mode Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Telegram Delivery Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TelegramDeliveryMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = {
                            selectedMode = mode
                            app.preferences.telegramMode = mode
                        },
                        label = { Text(mode.label) }
                    )
                }
                Text(
                    text = selectedMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Option A: TDLib Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Option A: TDLib (Direct API)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StatusPill(
                        label = when (authState) {
                            is TdAuthUiState.Ready -> authState.userDisplayName
                            is TdAuthUiState.WaitPhoneNumber -> "Enter Phone"
                            is TdAuthUiState.WaitCode -> "Enter Code"
                            is TdAuthUiState.WaitPassword -> "2FA Needed"
                            is TdAuthUiState.Starting -> "Starting"
                            else -> "Offline"
                        },
                        ok = authState is TdAuthUiState.Ready
                    )
                }

                Text(
                    "Instant sending even when locked. Create free API credentials at my.telegram.org.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(onClick = { openUrl(context, "https://my.telegram.org") }) {
                    Text("Open my.telegram.org")
                }

                OutlinedTextField(
                    value = apiIdText,
                    onValueChange = { apiIdText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Telegram api_id") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiHashText,
                    onValueChange = { apiHashText = it },
                    label = { Text("Telegram api_hash") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        val id = apiIdText.toIntOrNull() ?: 0
                        if (id <= 0 || apiHashText.isBlank()) {
                            statusNotice = "Enter a valid numeric api_id and non-empty api_hash."
                        } else {
                            app.preferences.telegramApiId = id
                            app.preferences.telegramApiHash = apiHashText.trim()
                            app.tdLibManager.start(id, apiHashText.trim())
                            statusNotice = "Starting TDLib client..."
                        }
                    }
                ) {
                    Text("Save & Connect TDLib")
                }

                when (authState) {
                    is TdAuthUiState.WaitPhoneNumber -> {
                        OutlinedTextField(
                            value = phoneText,
                            onValueChange = { phoneText = it },
                            label = { Text("Phone number (e.g. +15551234567)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            scope.launch {
                                val res = app.tdLibManager.submitPhoneNumber(phoneText)
                                statusNotice = if (res.isSuccess) "Code sent to Telegram!" else res.exceptionOrNull()?.message
                            }
                        }) { Text("Send Login Code") }
                    }

                    is TdAuthUiState.WaitCode -> {
                        OutlinedTextField(
                            value = codeText,
                            onValueChange = { codeText = it },
                            label = { Text("Telegram verification code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            scope.launch {
                                val res = app.tdLibManager.submitVerificationCode(codeText)
                                statusNotice = if (res.isSuccess) "Verifying code..." else res.exceptionOrNull()?.message
                            }
                        }) { Text("Verify Code") }
                    }

                    is TdAuthUiState.WaitPassword -> {
                        OutlinedTextField(
                            value = passwordText,
                            onValueChange = { passwordText = it },
                            label = {
                                Text(
                                    if (authState.passwordHint.isNotBlank()) {
                                        "2FA Password (hint: ${authState.passwordHint})"
                                    } else {
                                        "2FA Password"
                                    }
                                )
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            scope.launch {
                                val res = app.tdLibManager.submitPassword(passwordText)
                                statusNotice = if (res.isSuccess) "Checking password..." else res.exceptionOrNull()?.message
                            }
                        }) { Text("Submit 2FA Password") }
                    }

                    is TdAuthUiState.Ready -> {
                        OutlinedButton(onClick = {
                            scope.launch {
                                app.tdLibManager.logOut()
                                statusNotice = "Logged out of TDLib."
                            }
                        }) { Text("Log Out of TDLib") }
                    }

                    else -> Unit
                }

                val err = tdError ?: statusNotice
                if (!err.isNullOrBlank()) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (tdError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Option B: Accessibility Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Option B: Accessibility Automation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StatusPill(
                        label = if (isAccessibilityConnected) "Enabled" else "Disabled",
                        ok = isAccessibilityConnected
                    )
                }
                val telegramPkg = app.telegramAutomator.findInstalledTelegramPackage()
                Text(
                    text = if (telegramPkg != null) {
                        "Detected Telegram: $telegramPkg.\n" +
                            "Android 13+ sideloaded apps: first tap 'Open App Info' → ⋮ menu → 'Allow restricted settings', then enable 'Assistant's Assistant UI Control' in Accessibility Settings."
                    } else {
                        "Official Telegram app not detected. Install Telegram or use TDLib above."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openAppInfoSettings(context) }) {
                        Text("1. App Info")
                    }
                    Button(onClick = { openAccessibilitySettings(context) }) {
                        Text("2. Accessibility Settings")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    app: AssistantApp,
    onOpenSetupWizard: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedProvider by remember { mutableStateOf(app.preferences.aiProvider) }
    var geminiApiKey by remember { mutableStateOf(app.preferences.geminiApiKey) }
    var selectedGeminiModel by remember { mutableStateOf(app.preferences.geminiModel) }
    var openRouterApiKey by remember { mutableStateOf(app.preferences.openRouterApiKey) }
    var openRouterModel by remember { mutableStateOf(app.preferences.openRouterModel) }
    var showKey by remember { mutableStateOf(false) }

    var selectedProfile by remember { mutableStateOf(app.preferences.osmandDefaultProfile) }
    var speakResponses by remember { mutableStateOf(app.preferences.speakResponses) }
    var autoListenConfirm by remember { mutableStateOf(app.preferences.autoListenForConfirmation) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val profiles = listOf("car", "pedestrian", "bicycle", "hiking", "motorcycle", "truck")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Setup Guide & Prerequisites Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Prerequisite Setup Guide", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Need step-by-step instructions for permissions, Gemini/OpenRouter keys, Telegram TDLib, Android 13+ Restricted Settings, or OsmAnd?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onOpenSetupWizard) {
                    Text("Open Guided Setup Wizard")
                }
            }
        }

        // AI Provider Card (Gemini OR OpenRouter)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AI Provider & Model", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                Text(
                    text = selectedProvider.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (selectedProvider == AiProvider.GEMINI) {
                    OutlinedTextField(
                        value = geminiApiKey,
                        onValueChange = {
                            geminiApiKey = it
                            app.preferences.geminiApiKey = it
                        },
                        label = { Text("Google AI Studio API Key") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showKey = !showKey }) {
                                Text(if (showKey) "Hide" else "Show")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { openUrl(context, "https://aistudio.google.com/apikey") }) {
                        Text("Get Gemini API Key")
                    }
                    Text("Gemini Model", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppPreferences.GEMINI_MODELS.forEach { model ->
                            FilterChip(
                                selected = selectedGeminiModel == model,
                                onClick = {
                                    selectedGeminiModel = model
                                    app.preferences.geminiModel = model
                                },
                                label = { Text(model) }
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = openRouterApiKey,
                        onValueChange = {
                            openRouterApiKey = it
                            app.preferences.openRouterApiKey = it
                        },
                        label = { Text("OpenRouter API Key (sk-or-...)") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showKey = !showKey }) {
                                Text(if (showKey) "Hide" else "Show")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { openUrl(context, "https://openrouter.ai/keys") }) {
                        Text("Get OpenRouter API Key")
                    }
                    Text("OpenRouter Model Presets", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppPreferences.OPENROUTER_PRESET_MODELS.forEach { model ->
                            FilterChip(
                                selected = openRouterModel == model,
                                onClick = {
                                    openRouterModel = model
                                    app.preferences.openRouterModel = model
                                },
                                label = { Text(model) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = openRouterModel,
                        onValueChange = {
                            openRouterModel = it
                            app.preferences.openRouterModel = it
                        },
                        label = { Text("Custom OpenRouter Model Slug") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // OsmAnd Settings
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val osmandPkg = app.osmAndController.findInstalledPackage()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("OsmAnd Navigation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StatusPill(
                        label = osmandPkg ?: "Not Installed",
                        ok = osmandPkg != null
                    )
                }

                Text("Default Routing Profile", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    profiles.forEach { profile ->
                        FilterChip(
                            selected = selectedProfile == profile,
                            onClick = {
                                selectedProfile = profile
                                app.preferences.osmandDefaultProfile = profile
                            },
                            label = { Text(profile) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val res = app.osmAndController.navigateTo(
                                destination = "Central Park",
                                profile = selectedProfile
                            )
                            feedback = res.message
                        }
                    ) {
                        Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test OsmAnd")
                    }
                    OutlinedButton(onClick = onRequestLocationPermission) {
                        Text("Grant GPS Bias")
                    }
                }
            }
        }

        // Voice Preferences
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Voice & Confirmation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Speak Responses (TTS)")
                        Text(
                            "Read confirmations and tool outcomes aloud.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = speakResponses,
                        onCheckedChange = {
                            speakResponses = it
                            app.preferences.speakResponses = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Listen for Yes/No Confirmation")
                        Text(
                            "Automatically reopen the mic after asking to confirm a Telegram message.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoListenConfirm,
                        onCheckedChange = {
                            autoListenConfirm = it
                            app.preferences.autoListenForConfirmation = it
                        }
                    )
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            app.ttsManager.speakAndAwait("Assistant's Assistant voice check is working.")
                            feedback = "TTS test finished."
                        }
                    }
                ) {
                    Text("Test Text-to-Speech")
                }
            }
        }

        // App Updates via GitHub Releases
        var githubRepo by remember { mutableStateOf(app.preferences.githubRepo) }
        var isCheckingUpdate by remember { mutableStateOf(false) }
        var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("App Updates (GitHub)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    StatusPill(label = "v${BuildConfig.VERSION_NAME}", ok = true)
                }
                Text(
                    "Check your GitHub repository for newer APK releases and install upgrades directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = githubRepo,
                    onValueChange = {
                        githubRepo = it
                        app.preferences.githubRepo = it
                    },
                    label = { Text("GitHub Repo (owner/repo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isCheckingUpdate,
                        onClick = {
                            scope.launch {
                                isCheckingUpdate = true
                                updateResult = app.updateChecker.checkLatestRelease(
                                    githubRepo = githubRepo,
                                    currentVersion = BuildConfig.VERSION_NAME
                                )
                                isCheckingUpdate = false
                            }
                        }
                    ) {
                        Text(if (isCheckingUpdate) "Checking..." else "Check for Updates")
                    }
                    OutlinedButton(
                        onClick = {
                            val repo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
                            openUrl(context, "https://github.com/$repo/releases")
                        }
                    ) {
                        Text("Open Releases")
                    }
                }

                when (val res = updateResult) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        Text(
                            text = "New version ${res.release.tagName} available!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Button(
                            onClick = {
                                val targetUrl = res.release.apkDownloadUrl ?: res.release.releasePageUrl
                                if (targetUrl.isNotBlank()) openUrl(context, targetUrl)
                            }
                        ) {
                            Text("Download ${res.release.tagName} APK")
                        }
                    }

                    is UpdateCheckResult.UpToDate -> {
                        Text(
                            text = "You're up to date (v${res.currentVersion}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    is UpdateCheckResult.Error -> {
                        Text(
                            text = res.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    null -> Unit
                }
            }
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

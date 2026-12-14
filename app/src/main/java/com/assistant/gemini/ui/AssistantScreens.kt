package com.assistant.gemini.ui

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.assistant.gemini.data.ButtonTriggerType
import com.assistant.gemini.data.TelegramDeliveryMode
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.gemini.AssistantTools
import com.assistant.gemini.porter.PorterUiState
import com.assistant.gemini.tasker.TaskerTaskInfo
import com.assistant.gemini.telegram.TdAuthUiState
import com.assistant.gemini.trigger.TriggerCoordinator
import com.assistant.gemini.trigger.WakeWordForegroundService
import com.assistant.gemini.update.UpdateCheckResult
import com.assistant.gemini.voice.TurnOutcome
import kotlinx.coroutines.launch
import java.util.Locale

enum class SettingsScrollSection {
    NONE,
    TRIGGERS,
    GESTURES_BUBBLES,
    AI_PROVIDER,
    PORTER,
    TASKER,
    TELEGRAM,
    OSMAND,
    DIAGNOSTICS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantRootScreen(
    app: AssistantApp,
    hasMicPermission: Boolean,
    hasLocationPermission: Boolean,
    hasTaskerPermission: Boolean,
    onRequestMicPermissionOnly: () -> Unit,
    onRequestMicAndListen: () -> Unit,
    onStopListening: () -> Unit,
    onHandleTurnOutcome: (TurnOutcome) -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestTaskerPermission: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleHandGestures: (Boolean) -> Unit,
    onSelectGesturePowerMode: (com.assistant.gemini.gesture.GesturePowerMode?) -> Unit,
    onToggleFloatingBubbles: (Boolean) -> Unit
) {
    var showSetupWizard by remember { mutableStateOf(!app.preferences.onboardingCompleted) }
    var helpOverlayTopicId by remember { mutableStateOf<String?>(null) }
    var showHelpOverlay by remember { mutableStateOf(false) }
    var showAboutOverlay by remember { mutableStateOf(false) }

    val openHelpTopic: (String) -> Unit = { topicId ->
        showAboutOverlay = false
        helpOverlayTopicId = topicId
        showHelpOverlay = true
    }

    if (showHelpOverlay) {
        HelpCenterScreen(
            initialTopicId = helpOverlayTopicId,
            onClose = { showHelpOverlay = false }
        )
        return
    }

    if (showAboutOverlay) {
        AboutAndLimitationsScreen(
            githubRepo = app.preferences.githubRepo,
            onClose = { showAboutOverlay = false },
            onOpenHelpTopic = openHelpTopic
        )
        return
    }

    if (showSetupWizard) {
        SetupWizardScreen(
            app = app,
            hasMicPermission = hasMicPermission,
            hasLocationPermission = hasLocationPermission,
            hasTaskerPermission = hasTaskerPermission,
            onRequestMicPermission = onRequestMicPermissionOnly,
            onRequestLocationPermission = onRequestLocationPermission,
            onRequestTaskerPermission = onRequestTaskerPermission,
            onFinish = {
                app.preferences.onboardingCompleted = true
                showSetupWizard = false
            }
        )
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var pendingSettingsSection by remember { mutableStateOf(SettingsScrollSection.NONE) }
    val scope = rememberCoroutineScope()

    val openSettingsSection: (SettingsScrollSection) -> Unit = { section ->
        pendingSettingsSection = section
        selectedTab = 2
    }

    val entries by app.orchestrator.entries.collectAsState()
    val pendingAction by app.orchestrator.pendingAction.collectAsState()
    val isBusy by app.orchestrator.isBusy.collectAsState()
    val speechState by app.speechManager.state.collectAsState()
    val isSpeaking by app.ttsManager.isSpeaking.collectAsState()
    val tdAuthState by app.tdLibManager.authState.collectAsState()
    val isAccessibilityConnected by AssistantAccessibilityService.isConnected.collectAsState()
    val wakeWordRunning by WakeWordForegroundService.isRunning.collectAsState()
    val handGestureState by com.assistant.gemini.gesture.HandGestureCameraService.state.collectAsState()
    val bubblesRunning by com.assistant.gemini.overlay.FloatingBubbleOverlayService.isRunning.collectAsState()
    val porterState by app.porterController.uiState.collectAsState()
    val errorCount by AppLogger.errorCount.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (selectedTab) {
                            0 -> "Assistant's Assistant"
                            1 -> "Apps & Controls"
                            else -> "Settings & Integrations"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    TextButton(onClick = {
                        helpOverlayTopicId = null
                        showHelpOverlay = true
                    }) {
                        Text("Help")
                    }
                    if (selectedTab == 0) {
                        TextButton(onClick = { showSetupWizard = true }) {
                            Text("Guide")
                        }
                        IconButton(onClick = { app.orchestrator.clearHistory() }) {
                            Icon(Icons.Default.Delete, contentDescription = "Clear conversation")
                        }
                    } else if (selectedTab == 2) {
                        TextButton(onClick = { showAboutOverlay = true }) {
                            Text("About")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 18.dp)
                ) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(painterResource(R.drawable.ic_mic), contentDescription = "Assistant") },
                        label = { Text("Assistant") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(painterResource(R.drawable.ic_apps), contentDescription = "Apps") },
                        label = { Text("Apps") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") }
                    )
                }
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
                    isFollowUpListening = speechState.isFollowUpListening,
                    isFollowUpContinuous = speechState.isFollowUpContinuous,
                    followUpRemainingSec = speechState.followUpRemainingSec,
                    partialTranscript = speechState.partialTranscript,
                    speechError = speechState.lastError,
                    isSpeaking = isSpeaking,
                    tdReady = tdAuthState is TdAuthUiState.Ready,
                    accessibilityReady = isAccessibilityConnected,
                    wakeWordRunning = wakeWordRunning,
                    handGestureState = handGestureState,
                    bubblesRunning = bubblesRunning,
                    porterState = porterState,
                    errorCount = errorCount,
                    onOpenSetupWizard = { showSetupWizard = true },
                    onOpenSettingsSection = openSettingsSection,
                    onOpenHelpTopic = openHelpTopic,
                    onToggleWakeWord = onToggleWakeWord,
                    onSelectGesturePowerMode = onSelectGesturePowerMode,
                    onToggleFloatingBubbles = onToggleFloatingBubbles,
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
                            val outcome = app.orchestrator.handleUserInput(text)
                            onHandleTurnOutcome(outcome)
                        }
                    },
                    onConfirmPending = {
                        scope.launch { app.orchestrator.confirmPendingAction() }
                    },
                    onCancelPending = {
                        scope.launch { app.orchestrator.cancelPendingAction() }
                    }
                )

                1 -> AppsTab(
                    app = app,
                    onOpenSettingsTab = { openSettingsSection(SettingsScrollSection.TELEGRAM) }
                )

                2 -> SettingsTab(
                    app = app,
                    hasLocationPermission = hasLocationPermission,
                    hasTaskerPermission = hasTaskerPermission,
                    tdAuthState = tdAuthState,
                    isAccessibilityConnected = isAccessibilityConnected,
                    wakeWordRunning = wakeWordRunning,
                    porterState = porterState,
                    scrollTarget = pendingSettingsSection,
                    onConsumedScrollTarget = { pendingSettingsSection = SettingsScrollSection.NONE },
                    onOpenSetupWizard = { showSetupWizard = true },
                    onRequestLocationPermission = onRequestLocationPermission,
                    onRequestTaskerPermission = onRequestTaskerPermission,
                    onToggleWakeWord = onToggleWakeWord,
                    onToggleHandGestures = onToggleHandGestures,
                    onSelectGesturePowerMode = onSelectGesturePowerMode,
                    onToggleFloatingBubbles = onToggleFloatingBubbles,
                    onOpenHelpTopic = openHelpTopic,
                    onOpenAbout = { showAboutOverlay = true }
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
    isFollowUpListening: Boolean,
    isFollowUpContinuous: Boolean,
    followUpRemainingSec: Int,
    partialTranscript: String,
    speechError: String?,
    isSpeaking: Boolean,
    tdReady: Boolean,
    accessibilityReady: Boolean,
    wakeWordRunning: Boolean,
    handGestureState: com.assistant.gemini.gesture.HandGestureUiState,
    bubblesRunning: Boolean,
    porterState: PorterUiState,
    errorCount: Int,
    onOpenSetupWizard: () -> Unit,
    onOpenSettingsSection: (SettingsScrollSection) -> Unit,
    onOpenHelpTopic: (String) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onSelectGesturePowerMode: (com.assistant.gemini.gesture.GesturePowerMode?) -> Unit,
    onToggleFloatingBubbles: (Boolean) -> Unit,
    onMicClick: () -> Unit,
    onSendTypedCommand: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var typedInput by remember { mutableStateOf("") }
    var convEnabled by remember { mutableStateOf(app.preferences.conversationModeEnabled) }
    var convTimeoutSec by remember { mutableIntStateOf(app.preferences.conversationFollowUpTimeoutSec) }
    var showTimingPicker by remember { mutableStateOf(false) }
    var showGestureModeMenu by remember { mutableStateOf(false) }
    val nanoState by app.geminiNanoClient.uiState.collectAsState()
    val installedOfflineModels by app.offlineModelManager.installedModels.collectAsState()

    val aiReady = when (app.preferences.aiProvider) {
        AiProvider.GEMINI_NANO -> nanoState.isReady
        AiProvider.LOCAL_OFFLINE -> installedOfflineModels.isNotEmpty()
        else -> app.preferences.hasActiveAiKey()
    }
    val aiBannerText = when (app.preferences.aiProvider) {
        AiProvider.GEMINI_NANO -> "Gemini Nano not ready yet — check AICore in Settings"
        AiProvider.LOCAL_OFFLINE -> "Download an offline model in Settings → AI Provider"
        AiProvider.CUSTOM_OPENAI -> "Set your Custom / Ollama server URL in Settings → AI Provider"
        else -> "${app.preferences.aiProvider.label} API key needed"
    }

    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) {
            listState.animateScrollToItem(entries.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Selectable / Interactive live status indicators strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.clickable { onOpenSettingsSection(SettingsScrollSection.AI_PROVIDER) }) {
                StatusPill(
                    label = app.preferences.activeAiLabel(),
                    ok = aiReady
                )
            }
            Box(modifier = Modifier.clickable { onToggleWakeWord(!wakeWordRunning) }) {
                StatusPill(
                    label = if (wakeWordRunning) "Wake: On" else "Wake: Off",
                    ok = wakeWordRunning
                )
            }
            Box(modifier = Modifier.clickable { showGestureModeMenu = true }) {
                val activeMode = if (handGestureState.isServiceEnabled) {
                    handGestureState.powerMode
                } else {
                    app.preferences.gesturePowerMode
                }
                val gestureLabel = when {
                    !handGestureState.isServiceEnabled -> "Gestures: Off"
                    handGestureState.isCameraActive -> "Gestures: ${activeMode.shortLabel} ✓"
                    else -> "Gestures: ${activeMode.shortLabel} (Wait)"
                }
                StatusPill(
                    label = gestureLabel,
                    ok = handGestureState.isCameraActive
                )
                androidx.compose.material3.DropdownMenu(
                    expanded = showGestureModeMenu,
                    onDismissRequest = { showGestureModeMenu = false }
                ) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = {
                            Text(
                                text = if (!handGestureState.isServiceEnabled) "● Gestures Off" else "Gestures Off",
                                fontWeight = if (!handGestureState.isServiceEnabled) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            showGestureModeMenu = false
                            onSelectGesturePowerMode(null)
                        }
                    )
                    com.assistant.gemini.gesture.GesturePowerMode.entries.forEach { mode ->
                        val isCurrent = handGestureState.isServiceEnabled && activeMode == mode
                        androidx.compose.material3.DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isCurrent) "● ${mode.label}" else mode.label,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                showGestureModeMenu = false
                                onSelectGesturePowerMode(mode)
                            }
                        )
                    }
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Configure Gestures in Settings →") },
                        onClick = {
                            showGestureModeMenu = false
                            onOpenSettingsSection(SettingsScrollSection.GESTURES_BUBBLES)
                        }
                    )
                }
            }
            Box(modifier = Modifier.clickable { onToggleFloatingBubbles(!bubblesRunning) }) {
                StatusPill(
                    label = if (bubblesRunning) "Bubbles: On" else "Bubbles: Off",
                    ok = bubblesRunning
                )
            }
            Box(modifier = Modifier.clickable { onOpenSettingsSection(SettingsScrollSection.DIAGNOSTICS) }) {
                StatusPill(
                    label = if (errorCount > 0) "Errors: $errorCount" else "Logs",
                    ok = errorCount == 0
                )
            }
            Box(modifier = Modifier.clickable { openAccessibilitySettings(context) }) {
                StatusPill(
                    label = "Accessibility",
                    ok = accessibilityReady
                )
            }
            Box(modifier = Modifier.clickable { onOpenSettingsSection(SettingsScrollSection.TELEGRAM) }) {
                StatusPill(
                    label = "TDLib",
                    ok = tdReady
                )
            }
            Box(modifier = Modifier.clickable { onOpenSettingsSection(SettingsScrollSection.TASKER) }) {
                StatusPill(
                    label = "Tasker",
                    ok = app.preferences.taskerEnabled && app.taskerController.isInstalled() && app.taskerController.hasRunTasksPermission()
                )
            }
            Box(modifier = Modifier.clickable { onOpenSettingsSection(SettingsScrollSection.PORTER) }) {
                StatusPill(
                    label = "Porter",
                    ok = app.preferences.porterEnabled && porterState.isReady
                )
            }
            Box(modifier = Modifier.clickable { onOpenSettingsSection(SettingsScrollSection.OSMAND) }) {
                StatusPill(
                    label = "OsmAnd",
                    ok = app.osmAndController.isInstalled()
                )
            }
        }

        // Helpful reminder banner if active AI backend isn't ready yet
        if (!aiReady) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = aiBannerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { onOpenSettingsSection(SettingsScrollSection.AI_PROVIDER) }
                    ) {
                        Text("Configure")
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
                    onSendTypedCommand("List my Tasker tasks")
                },
                label = { Text("Example: Tasker Tasks") }
            )
            AssistChip(
                onClick = {
                    onSendTypedCommand("Navigate to Central Park with OsmAnd")
                },
                label = { Text("Example: OsmAnd Navigate") }
            )
            AssistChip(
                onClick = {
                    onSendTypedCommand("Check my Porter shell identity")
                },
                label = { Text("Example: Porter Check") }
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
            val confirmLabel = if (pendingAction.toolCall.name == AssistantTools.TOOL_SEND_TELEGRAM) {
                "Confirm & Send"
            } else {
                "Confirm & Run"
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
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
                            Text(confirmLabel)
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

        // Live speech transcript / follow-up countdown / error banner
        if (isListening || partialTranscript.isNotBlank() || !speechError.isNullOrBlank()) {
            val bannerText = when {
                isListening && partialTranscript.isNotBlank() -> "Listening: \"$partialTranscript\""
                isListening && isFollowUpListening && isFollowUpContinuous ->
                    "Follow-up listening (Continuous)... keep talking or tap stop"
                isListening && isFollowUpListening && followUpRemainingSec > 0 ->
                    "Follow-up listening (${AppPreferences.formatFollowUpTimeout(followUpRemainingSec)})... keep talking or tap stop"
                isListening && isFollowUpListening -> "Follow-up listening... speak now"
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
                    } else if (isFollowUpListening) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        // Bottom Voice + Text Input Control Bar with inline Conversational Timing selector
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val timingActive = convEnabled && (convTimeoutSec > 0 || convTimeoutSec == AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = timingActive,
                        onClick = { showTimingPicker = true },
                        label = {
                            Text(
                                text = if (timingActive) {
                                    "Follow-up: ${AppPreferences.formatFollowUpTimeout(convTimeoutSec)}"
                                } else {
                                    "Follow-up: Off"
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_FOLLOW_UP_TIMING,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
                if (isSpeaking) {
                    TextButton(onClick = { app.ttsManager.stop() }) {
                        Text("Mute TTS", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (showTimingPicker) {
                FollowUpTimingDialog(
                    currentEnabled = convEnabled,
                    currentSec = convTimeoutSec,
                    onApply = { enabled, sec ->
                        convEnabled = enabled
                        app.preferences.conversationModeEnabled = enabled
                        if (enabled) {
                            convTimeoutSec = sec
                            app.preferences.conversationFollowUpTimeoutSec = sec
                        }
                    },
                    onDismiss = { showTimingPicker = false }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = typedInput,
                    onValueChange = { typedInput = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            when {
                                isSpeaking -> "Speaking..."
                                isFollowUpListening -> "Speak follow-up or type..."
                                else -> "Type or tap mic..."
                            }
                        )
                    },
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
                    targetValue = when {
                        isListening && isFollowUpListening -> MaterialTheme.colorScheme.secondary
                        isListening -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    },
                    label = "micBg"
                )
                val micTint = when {
                    isListening && isFollowUpListening -> MaterialTheme.colorScheme.onSecondary
                    isListening -> MaterialTheme.colorScheme.onError
                    else -> MaterialTheme.colorScheme.onPrimary
                }
                FloatingActionButton(
                    onClick = onMicClick,
                    containerColor = micBg,
                    shape = CircleShape
                ) {
                    Icon(
                        painter = painterResource(if (isListening) R.drawable.ic_stop else R.drawable.ic_mic),
                        contentDescription = if (isListening) "Stop listening" else "Start voice command",
                        tint = micTint
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(entry: ChatEntry) {
    val isUser = entry.role == ChatRole.USER
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var justCopied by remember(entry.id) { mutableStateOf(false) }

    val containerColor = when (entry.role) {
        ChatRole.USER -> MaterialTheme.colorScheme.primaryContainer
        ChatRole.ASSISTANT -> MaterialTheme.colorScheme.surface
        ChatRole.TOOL -> MaterialTheme.colorScheme.secondaryContainer
        ChatRole.ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    val textColor = when (entry.role) {
        ChatRole.USER -> MaterialTheme.colorScheme.onPrimaryContainer
        ChatRole.ASSISTANT -> MaterialTheme.colorScheme.onSurface
        ChatRole.TOOL -> MaterialTheme.colorScheme.onSecondaryContainer
        ChatRole.ERROR -> MaterialTheme.colorScheme.onErrorContainer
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val headerLabel = entry.badge?.takeIf { it.isNotBlank() }
                        ?: when (entry.role) {
                            ChatRole.USER -> "You"
                            ChatRole.ASSISTANT -> "Assistant"
                            ChatRole.TOOL -> "Action"
                            ChatRole.ERROR -> "Error"
                        }
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.role == ChatRole.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (justCopied) "Copied ✓" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (justCopied) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            textColor.copy(alpha = 0.7f)
                        },
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                clipboardManager.setText(AnnotatedString(entry.text))
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                justCopied = true
                                scope.launch {
                                    kotlinx.coroutines.delay(1800L)
                                    justCopied = false
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        text = entry.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = textColor
                    )
                }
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
private fun SettingsTab(
    app: AssistantApp,
    hasLocationPermission: Boolean,
    hasTaskerPermission: Boolean,
    tdAuthState: TdAuthUiState,
    isAccessibilityConnected: Boolean,
    wakeWordRunning: Boolean,
    porterState: PorterUiState,
    scrollTarget: SettingsScrollSection,
    onConsumedScrollTarget: () -> Unit,
    onOpenSetupWizard: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestTaskerPermission: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleHandGestures: (Boolean) -> Unit,
    onSelectGesturePowerMode: (com.assistant.gemini.gesture.GesturePowerMode?) -> Unit,
    onToggleFloatingBubbles: (Boolean) -> Unit,
    onOpenHelpTopic: (String) -> Unit,
    onOpenAbout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val innerOffsets = remember { mutableMapOf<SettingsScrollSection, Int>() }
    val sectionIdOffsets = remember { mutableMapOf<SettingsSectionId, Int>() }
    val expandedSections = remember { mutableStateMapOf<SettingsSectionId, Boolean>() }
    val sectionContent = remember { mutableMapOf<SettingsSectionId, @Composable () -> Unit>() }
    val settingsRevision by app.settingsRevision.collectAsState()
    val tdError by app.tdLibManager.lastError.collectAsState()
    val wakeStatus by WakeWordForegroundService.lastStatus.collectAsState()
    val osmandFavorites by app.osmAndFavoritesRepository.favorites.collectAsState()
    var osmandFavNotice by remember { mutableStateOf<String?>(null) }
    var isSyncingOsmAndFavs by remember { mutableStateOf(false) }
    var showAddOsmAndFavDialog by remember { mutableStateOf(false) }

    val importOsmAndFavLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isSyncingOsmAndFavs = true
                val res = app.osmAndFavoritesRepository.importFromUri(uri, mergeWithExisting = true)
                osmandFavNotice = res.getOrElse { it.message ?: "OsmAnd favorites import failed." }
                isSyncingOsmAndFavs = false
            }
        }
    }

    LaunchedEffect(scrollTarget) {
        if (scrollTarget != SettingsScrollSection.NONE) {
            val targetId = when (scrollTarget) {
                SettingsScrollSection.TRIGGERS -> SettingsSectionId.TRIGGERS_WAKE
                SettingsScrollSection.GESTURES_BUBBLES -> SettingsSectionId.GESTURES_RIDING
                SettingsScrollSection.AI_PROVIDER -> SettingsSectionId.AI_PROVIDER
                SettingsScrollSection.PORTER -> SettingsSectionId.PORTER
                SettingsScrollSection.TASKER -> SettingsSectionId.TASKER
                SettingsScrollSection.TELEGRAM -> SettingsSectionId.TELEGRAM
                SettingsScrollSection.OSMAND -> SettingsSectionId.OSMAND
                SettingsScrollSection.DIAGNOSTICS -> SettingsSectionId.DIAGNOSTICS
                else -> null
            }
            if (targetId != null) expandedSections[targetId] = true
            kotlinx.coroutines.delay(350L)
            targetId?.let { sectionIdOffsets[it] }?.let { y ->
                scrollState.animateScrollTo((y - 16).coerceAtLeast(0))
            }
            onConsumedScrollTarget()
        }
    }

    // Default Digital Assistant live status
    var isDefaultAssistant by remember {
        mutableStateOf(com.assistant.gemini.voice.DefaultAssistantHelper.isDefaultAssistant(context))
    }
    var currentDefaultAssistantName by remember {
        mutableStateOf(com.assistant.gemini.voice.DefaultAssistantHelper.currentDefaultAssistantLabel(context))
    }

    // Trigger preferences
    var buttonTrigger by remember(settingsRevision) { mutableStateOf(app.preferences.buttonTriggerType) }
    var wakeWordEnabled by remember(wakeWordRunning, settingsRevision) {
        mutableStateOf(app.preferences.wakeWordEnabled || wakeWordRunning)
    }
    var autoWakeOnLaunch by remember(settingsRevision) { mutableStateOf(app.preferences.autoWakeOnAppLaunch) }
    var wakePhrases by remember(settingsRevision) { mutableStateOf(app.preferences.wakePhrasesRaw) }
    var hapticTrigger by remember(settingsRevision) { mutableStateOf(app.preferences.triggerHapticFeedback) }

    // AI provider preferences
    var selectedProvider by remember(settingsRevision) { mutableStateOf(app.preferences.aiProvider) }

    // Telegram preferences (moved from former Telegram bottom tab)
    var selectedTelegramMode by remember(settingsRevision) { mutableStateOf(app.preferences.telegramMode) }
    var telegramAutoRun by remember(settingsRevision) { mutableStateOf(app.preferences.telegramAutoRunWithoutConfirmation) }
    var tdApiIdText by remember(settingsRevision) {
        mutableStateOf(app.preferences.telegramApiId.takeIf { it > 0 }?.toString().orEmpty())
    }
    var tdApiHashText by remember(settingsRevision) { mutableStateOf(app.preferences.telegramApiHash) }
    var phoneText by remember { mutableStateOf("") }
    var codeText by remember { mutableStateOf("") }
    var passwordText by remember { mutableStateOf("") }
    var telegramNotice by remember { mutableStateOf<String?>(null) }

    // Tasker & Porter preferences
    var taskerEnabled by remember(settingsRevision) { mutableStateOf(app.preferences.taskerEnabled) }
    var taskerAutoRun by remember(settingsRevision) { mutableStateOf(app.preferences.taskerAutoRunWithoutConfirmation) }
    var discoveredTaskerTasks by remember { mutableStateOf<List<TaskerTaskInfo>>(emptyList()) }
    var taskerNotice by remember { mutableStateOf<String?>(null) }

    var porterEnabled by remember(settingsRevision) { mutableStateOf(app.preferences.porterEnabled) }
    var porterAutoRun by remember(settingsRevision) { mutableStateOf(app.preferences.porterAutoRunWithoutConfirmation) }
    var porterNotice by remember { mutableStateOf<String?>(null) }

    // OsmAnd & Voice preferences
    var selectedProfile by remember(settingsRevision) { mutableStateOf(app.preferences.osmandDefaultProfile) }
    var osmandAutoRun by remember(settingsRevision) { mutableStateOf(app.preferences.osmandAutoRunWithoutConfirmation) }
    var speakResponses by remember(settingsRevision) { mutableStateOf(app.preferences.speakResponses) }
    var autoListenConfirm by remember(settingsRevision) { mutableStateOf(app.preferences.autoListenForConfirmation) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val profiles = listOf("car", "pedestrian", "bicycle", "hiking", "motorcycle", "truck")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Setup Guide, Searchable Help & About Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Setup Guide, Help & Limitations", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Step-by-step setup wizard, searchable internal Help documentation, privileged-access limitations, and battery warnings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(onClick = onOpenSetupWizard) {
                        Text("Setup Wizard")
                    }
                    OutlinedButton(onClick = { onOpenHelpTopic(HelpContent.TOPIC_DEFAULT_ASSISTANT_DSP) }) {
                        Text("Searchable Help")
                    }
                    OutlinedButton(onClick = onOpenAbout) {
                        Text("About & Limitations")
                    }
                }
            }
        }

        sectionContent[SettingsSectionId.APPEARANCE] = {
        // Appearance: Theme Mode, OLED Black & Custom Accent Color Picker
        androidx.compose.runtime.key(settingsRevision) {
            AppearanceAndThemeCard(app = app)
        }

        }
        sectionContent[SettingsSectionId.TRIGGERS_WAKE] = {
        // 2. Default Digital Assistant, Google DSP & Triggers (Button & Voice)
        Card(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.TRIGGERS] = it.positionInParent().y.toInt()
            },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Text("Default Assistant & Triggers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoIconButton(
                            topicId = HelpContent.TOPIC_DEFAULT_ASSISTANT_DSP,
                            onOpenHelpTopic = onOpenHelpTopic
                        )
                    }
                    StatusPill(
                        label = if (isDefaultAssistant) "Default AI" else if (wakeWordRunning) "Wake On" else buttonTrigger.label,
                        ok = isDefaultAssistant || wakeWordRunning || buttonTrigger != ButtonTriggerType.NONE
                    )
                }

                // Default Digital Assistant & Google DSP section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Android Default Digital Assistant: $currentDefaultAssistantName",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• Set this app as Default Digital Assistant to trigger it with Power-button long-press, corner swipe, or Bluetooth headset buttons.\n" +
                            "• Want Google's low-power hardware DSP ('Hey Google')? Android restricts DSP hotword APIs strictly to OEM system-signed apps, so keep Google/Gemini as Default and use 'Hey Google, open Assistant's Assistant' + Volume Trigger / Wake Phrase below as secondary.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = {
                            com.assistant.gemini.voice.DefaultAssistantHelper.openDefaultAssistantSettings(context)
                        }) {
                            Text(if (isDefaultAssistant) "Manage Default Assistant" else "Set as Default AI")
                        }
                        OutlinedButton(onClick = {
                            isDefaultAssistant = com.assistant.gemini.voice.DefaultAssistantHelper.isDefaultAssistant(context)
                            currentDefaultAssistantName = com.assistant.gemini.voice.DefaultAssistantHelper.currentDefaultAssistantLabel(context)
                        }) {
                            Text("Refresh Status")
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hardware Button Trigger", style = MaterialTheme.typography.labelLarge)
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_TRIGGERS,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ButtonTriggerType.entries.forEach { type ->
                        FilterChip(
                            selected = buttonTrigger == type,
                            onClick = {
                                buttonTrigger = type
                                app.preferences.buttonTriggerType = type
                            },
                            label = { Text(type.label) }
                        )
                    }
                }
                Text(
                    text = buildString {
                        append(buttonTrigger.description)
                        if (buttonTrigger != ButtonTriggerType.NONE) {
                            append(
                                if (isAccessibilityConnected) {
                                    " Active globally across all apps via Accessibility Service."
                                } else {
                                    " Currently active in-app; enable Accessibility Service below for system-wide triggering from any screen."
                                }
                            )
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hands-Free Voice Wake Phrase (Secondary)", fontWeight = FontWeight.Medium)
                        Text(
                            text = if (wakeWordRunning) wakeStatus else "Listen continuously for your custom phrase (e.g. \"okay Friday\"). Tap the top Wake pill anytime to toggle.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = wakeWordEnabled,
                        onCheckedChange = { checked ->
                            wakeWordEnabled = checked
                            onToggleWakeWord(checked)
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Start in Wake On When App Opens", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Automatically turns Wake On whenever the app launches regardless of prior state.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoWakeOnLaunch,
                        onCheckedChange = {
                            autoWakeOnLaunch = it
                            app.preferences.autoWakeOnAppLaunch = it
                        }
                    )
                }

                OutlinedTextField(
                    value = wakePhrases,
                    onValueChange = {
                        wakePhrases = it
                        app.preferences.wakePhrasesRaw = it
                    },
                    label = { Text("Custom Wake Phrases (comma-separated)") },
                    placeholder = { Text("okay friday, hey friday") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Quick Phrase Presets", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppPreferences.WAKE_PHRASE_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = wakePhrases.equals(preset, ignoreCase = true),
                            onClick = {
                                wakePhrases = preset
                                app.preferences.wakePhrasesRaw = preset
                                if (wakeWordRunning) {
                                    app.syncWakeWordService()
                                }
                            },
                            label = { Text(preset.substringBefore(",")) }
                        )
                    }
                }
                Text(
                    text = "Tip: Say your phrase alone (\"okay Friday\") to open the mic, or chain a command directly (\"okay Friday navigate to home\").",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Vibrate on Trigger", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = hapticTrigger,
                        onCheckedChange = {
                            hapticTrigger = it
                            app.preferences.triggerHapticFeedback = it
                        }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                var batteryUnoptimized by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Battery Optimization", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (batteryUnoptimized) {
                                "Unrestricted ✓ — Android will keep Wake Word, Gestures & Bubbles alive."
                            } else {
                                "Currently optimized — unoptimize so Android doesn't kill wake listening in background."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            requestIgnoreBatteryOptimizations(context)
                            batteryUnoptimized = isBatteryOptimizationIgnored(context)
                        }
                    ) {
                        Text(if (batteryUnoptimized) "Unrestricted ✓" else "Unoptimize")
                    }
                }
            }
        }

        }
        sectionContent[SettingsSectionId.GESTURES_RIDING] = {
        // 2B. Front-Camera Gestures (Head Nod/Shake, Nose Touch, 1-5 Fingers) & Movable Floating Bubbles
        Box(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.GESTURES_BUBBLES] = it.positionInParent().y.toInt()
            }
        ) {
            androidx.compose.runtime.key(settingsRevision) {
                HandGesturesAndFloatingBubblesCard(
                    app = app,
                    onToggleHandGestures = onToggleHandGestures,
                    onSelectGesturePowerMode = onSelectGesturePowerMode,
                    onToggleFloatingBubbles = onToggleFloatingBubbles,
                    onOpenHelpTopic = onOpenHelpTopic
                )
            }
        }

        }
        sectionContent[SettingsSectionId.BATTERY_GUARD] = {
        // 2C. Low-Battery Auto-Shutoff (Battery Guard)
        androidx.compose.runtime.key(settingsRevision) {
            BatteryGuardCard(app = app)
        }

        }
        sectionContent[SettingsSectionId.AI_PROVIDER] = {
        // 3. AI Provider Card (Gemini, ChatGPT, Grok, Claude, OpenRouter, DeepSeek, Perplexity, Mistral, Custom/Ollama, Gemini Nano, Offline)
        Card(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.AI_PROVIDER] = it.positionInParent().y.toInt()
            },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("AI Provider & Model", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    InfoIconButton(
                        topicId = if (selectedProvider == AiProvider.LOCAL_OFFLINE) {
                            HelpContent.TOPIC_OFFLINE_MODELS
                        } else {
                            HelpContent.TOPIC_AI_PROVIDERS
                        },
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }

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

                Text(
                    text = selectedProvider.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                androidx.compose.runtime.key(settingsRevision) {
                    AiProviderConfigBody(
                        app = app,
                        provider = selectedProvider
                    )
                }
            }
        }

        }
        sectionContent[SettingsSectionId.MEMORY_DRIVE] = {
        // 3B. Onboard AI Learning & Memory Database + Everyday Google Drive Sync (Separate from Settings Backup)
        androidx.compose.runtime.key(settingsRevision) {
            AiLearningMemoryAndDriveCard(
                app = app,
                onOpenHelpTopic = onOpenHelpTopic
            )
        }

        }
        sectionContent[SettingsSectionId.KNOWLEDGE_BASE] = {
        // 3B2. Controlled AI Capabilities & Knowledge/ Subfolder (Local + Sync Folder + Memory DB Injection)
        androidx.compose.runtime.key(settingsRevision) {
            ControlledKnowledgeBaseCard(
                app = app,
                onOpenHelpTopic = onOpenHelpTopic
            )
        }

        }
        sectionContent[SettingsSectionId.SETTINGS_BACKUP] = {
        // 3C. Settings & App Configuration Backup / Restore (Local, Drive, Nextcloud, MEGA)
        SettingsBackupAndRestoreCard(
            app = app,
            onOpenHelpTopic = onOpenHelpTopic
        )

        }
        sectionContent[SettingsSectionId.PORTER] = {
        // 4. Porter (ADB / Shizuku Privileged Control)
        Card(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.PORTER] = it.positionInParent().y.toInt()
            },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Text("Porter (ADB / Shizuku Control)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoIconButton(
                            topicId = HelpContent.TOPIC_PORTER_SHIZUKU,
                            onOpenHelpTopic = onOpenHelpTopic
                        )
                    }
                    StatusPill(
                        label = porterState.statusLabel,
                        ok = porterState.isReady
                    )
                }
                Text(
                    text = porterState.detailMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Porter AI Tool", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = porterEnabled,
                        onCheckedChange = {
                            porterEnabled = it
                            app.preferences.porterEnabled = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-run without confirmation", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Run Porter commands immediately. Uncheck to ask Yes/No before mutating settings or running shell commands.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = porterAutoRun,
                        onCheckedChange = {
                            porterAutoRun = it
                            app.preferences.porterAutoRunWithoutConfirmation = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (porterState.isConnected && !porterState.isGranted) {
                        Button(onClick = {
                            scope.launch {
                                porterNotice = app.porterController.requestPermission()
                            }
                        }) {
                            Text("Grant Porter Access")
                        }
                    }
                    OutlinedButton(onClick = { app.porterController.openPorterOrSetupPage() }) {
                        Text(if (porterState.isInstalled) "Open ${porterState.backendLabel}" else "Get Porter")
                    }
                    if (porterState.isReady) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val res = app.porterController.execShell("id")
                                porterNotice = res.summary
                            }
                        }) {
                            Text("Test Shell")
                        }
                        if (!isAccessibilityConnected) {
                            Button(onClick = {
                                scope.launch {
                                    val res = app.porterController.enableSelfAccessibility()
                                    porterNotice = if (res.success) {
                                        "Enabled Accessibility Service via Porter!"
                                    } else {
                                        res.summary
                                    }
                                }
                            }) {
                                Text("Enable Accessibility")
                            }
                        }
                    }
                }

                if (!porterNotice.isNullOrBlank()) {
                    Text(
                        text = porterNotice!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        }
        sectionContent[SettingsSectionId.TASKER] = {
        // 5. Tasker Integration Card
        Card(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.TASKER] = it.positionInParent().y.toInt()
            },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val taskerInstalled = app.taskerController.isInstalled()
                var taskerPermGranted by remember { mutableStateOf(app.taskerController.hasRunTasksPermission()) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Text("Tasker Integration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoIconButton(
                            topicId = HelpContent.TOPIC_TASKER,
                            onOpenHelpTopic = onOpenHelpTopic
                        )
                    }
                    StatusPill(
                        label = when {
                            !taskerInstalled -> "Not Installed"
                            taskerPermGranted -> "Ready"
                            else -> "Needs Perm"
                        },
                        ok = taskerInstalled && taskerPermGranted
                    )
                }

                Text(
                    text = "Lets the AI list and run your Tasker tasks (with %par1/%par2). Make sure 'Allow External Access' is checked in Tasker → Preferences → Misc.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Tasker AI Tools", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = taskerEnabled,
                        onCheckedChange = {
                            taskerEnabled = it
                            app.preferences.taskerEnabled = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-run without confirmation", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Run Tasker tasks immediately. Uncheck to ask Yes/No before triggering tasks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = taskerAutoRun,
                        onCheckedChange = {
                            taskerAutoRun = it
                            app.preferences.taskerAutoRunWithoutConfirmation = it
                        }
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val effectiveTaskerGranted = hasTaskerPermission || taskerPermGranted
                    if (taskerInstalled && !effectiveTaskerGranted) {
                        Button(
                            onClick = {
                                onRequestTaskerPermission()
                                taskerPermGranted = app.taskerController.hasRunTasksPermission()
                            }
                        ) {
                            Text("Grant Tasker Perm")
                        }
                    }
                    if (taskerInstalled && !effectiveTaskerGranted && porterState.isReady) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = app.porterController.grantTaskerPermission()
                                    taskerPermGranted = app.taskerController.hasRunTasksPermission()
                                    taskerNotice = if (taskerPermGranted) {
                                        "Tasker permission granted via Porter!"
                                    } else {
                                        res.summary
                                    }
                                }
                            }
                        ) {
                            Text("Grant via Porter")
                        }
                    }
                    Button(
                        enabled = taskerInstalled,
                        onClick = {
                            val listRes = app.taskerController.listTasks()
                            discoveredTaskerTasks = listRes.tasks
                            taskerNotice = listRes.message
                        }
                    ) {
                        Text("Load Tasker Tasks")
                    }
                    OutlinedButton(
                        enabled = taskerInstalled,
                        onClick = { app.taskerController.openExternalAccessSettings() }
                    ) {
                        Text("External Access Prefs")
                    }
                }

                if (discoveredTaskerTasks.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Available Tasks (tap to test):",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            discoveredTaskerTasks.take(20).forEach { task ->
                                AssistChip(
                                    onClick = {
                                        val runRes = app.taskerController.runTask(task.name)
                                        taskerNotice = runRes.message
                                    },
                                    label = {
                                        val label = if (task.projectName.isNotBlank()) {
                                            "${task.name} (${task.projectName})"
                                        } else {
                                            task.name
                                        }
                                        Text(label)
                                    }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Trigger this app FROM Tasker (Send Intent → Broadcast):\n" +
                        "• Voice mic: ${TriggerCoordinator.ACTION_TRIGGER_VOICE}\n" +
                        "• Run text command: ${TriggerCoordinator.ACTION_RUN_COMMAND} (Extra: command:<text>)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!taskerNotice.isNullOrBlank()) {
                    Text(
                        text = taskerNotice!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        }
        sectionContent[SettingsSectionId.TELEGRAM] = {
        // 6. Telegram & Accessibility Configuration (Moved from removed Telegram bottom tab)
        Card(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.TELEGRAM] = it.positionInParent().y.toInt()
            },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Text("Telegram & Accessibility", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoIconButton(
                            topicId = HelpContent.TOPIC_TELEGRAM_ACCESSIBILITY,
                            onOpenHelpTopic = onOpenHelpTopic
                        )
                    }
                    StatusPill(
                        label = when (tdAuthState) {
                            is TdAuthUiState.Ready -> tdAuthState.userDisplayName
                            is TdAuthUiState.WaitPhoneNumber -> "Enter Phone"
                            is TdAuthUiState.WaitCode -> "Enter Code"
                            is TdAuthUiState.WaitPassword -> "2FA Needed"
                            is TdAuthUiState.Starting -> "Starting"
                            else -> if (isAccessibilityConnected) "Accessibility" else "Offline"
                        },
                        ok = tdAuthState is TdAuthUiState.Ready || isAccessibilityConnected
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-send without confirmation", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Off by default so Telegram messages ask Yes/No first. Enable to send immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = telegramAutoRun,
                        onCheckedChange = {
                            telegramAutoRun = it
                            app.preferences.telegramAutoRunWithoutConfirmation = it
                        }
                    )
                }

                Text("Telegram Delivery Mode", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TelegramDeliveryMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedTelegramMode == mode,
                            onClick = {
                                selectedTelegramMode = mode
                                app.preferences.telegramMode = mode
                            },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Text(
                    text = selectedTelegramMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                Text("Option A: TDLib (Direct Telegram API)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Instant sending even when locked. Create free API credentials at my.telegram.org.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = { openUrl(context, "https://my.telegram.org") }) {
                    Text("Open my.telegram.org")
                }

                SecretTextField(
                    value = tdApiIdText,
                    onValueChange = { tdApiIdText = it.filter { ch -> ch.isDigit() } },
                    label = "Telegram api_id",
                    keyboardType = KeyboardType.NumberPassword,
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
                            telegramNotice = "Enter a valid numeric api_id and non-empty api_hash."
                        } else {
                            app.preferences.telegramApiId = id
                            app.preferences.telegramApiHash = tdApiHashText.trim()
                            app.tdLibManager.start(id, tdApiHashText.trim())
                            telegramNotice = "Starting TDLib client..."
                        }
                    }
                ) {
                    Text("Save & Connect TDLib")
                }

                when (tdAuthState) {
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
                                telegramNotice = if (res.isSuccess) "Code sent to Telegram!" else res.exceptionOrNull()?.message
                            }
                        }) { Text("Send Login Code") }
                    }

                    is TdAuthUiState.WaitCode -> {
                        SecretTextField(
                            value = codeText,
                            onValueChange = { codeText = it },
                            label = "Telegram verification code",
                            keyboardType = KeyboardType.NumberPassword,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            scope.launch {
                                val res = app.tdLibManager.submitVerificationCode(codeText)
                                telegramNotice = if (res.isSuccess) "Verifying code..." else res.exceptionOrNull()?.message
                            }
                        }) { Text("Verify Code") }
                    }

                    is TdAuthUiState.WaitPassword -> {
                        SecretTextField(
                            value = passwordText,
                            onValueChange = { passwordText = it },
                            label = if (tdAuthState.passwordHint.isNotBlank()) {
                                "2FA Password (hint: ${tdAuthState.passwordHint})"
                            } else {
                                "2FA Password"
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            scope.launch {
                                val res = app.tdLibManager.submitPassword(passwordText)
                                telegramNotice = if (res.isSuccess) "Checking password..." else res.exceptionOrNull()?.message
                            }
                        }) { Text("Submit 2FA Password") }
                    }

                    is TdAuthUiState.Ready -> {
                        OutlinedButton(onClick = {
                            scope.launch {
                                app.tdLibManager.logOut()
                                telegramNotice = "Logged out of TDLib."
                            }
                        }) { Text("Log Out of TDLib") }
                    }

                    else -> Unit
                }

                val err = tdError ?: telegramNotice
                if (!err.isNullOrBlank()) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (tdError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Option B: Accessibility Service", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    StatusPill(
                        label = if (isAccessibilityConnected) "Enabled" else "Disabled",
                        ok = isAccessibilityConnected
                    )
                }
                val telegramPkg = app.telegramAutomator.findInstalledTelegramPackage()
                Text(
                    text = buildString {
                        if (telegramPkg != null) {
                            append("Detected Telegram: $telegramPkg. ")
                        }
                        append("Powers global hardware button triggers, Telegram UI fallback, and cross-app screen actions. ")
                        append("Android 13+ sideloaded apps: tap '1. App Info' → ⋮ → 'Allow restricted settings', then enable in Accessibility.")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openAppInfoSettings(context) }) {
                        Text("1. App Info")
                    }
                    Button(onClick = { openAccessibilitySettings(context) }) {
                        Text("2. Accessibility")
                    }
                }
            }
        }

        }
        sectionContent[SettingsSectionId.OSMAND] = {
        // 7. OsmAnd Settings
        Card(
            modifier = Modifier.onGloballyPositioned {
                innerOffsets[SettingsScrollSection.OSMAND] = it.positionInParent().y.toInt()
            },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val osmandPkg = app.osmAndController.findInstalledPackage()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Text("OsmAnd Navigation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoIconButton(
                            topicId = HelpContent.TOPIC_OSMAND,
                            onOpenHelpTopic = onOpenHelpTopic
                        )
                    }
                    StatusPill(
                        label = osmandPkg ?: "Not Installed",
                        ok = osmandPkg != null
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-run without confirmation", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Start navigation immediately. Uncheck to ask Yes/No before launching OsmAnd.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = osmandAutoRun,
                        onCheckedChange = {
                            osmandAutoRun = it
                            app.preferences.osmandAutoRunWithoutConfirmation = it
                        }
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
                    OutlinedButton(
                        onClick = {
                            if (hasLocationPermission) {
                                feedback = "GPS Bias (Location permission) is already granted."
                            } else {
                                onRequestLocationPermission()
                                feedback = "Requested Location permission for OsmAnd GPS bias."
                            }
                        }
                    ) {
                        Text(if (hasLocationPermission) "GPS Bias Granted ✓" else "Grant GPS Bias")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "OsmAnd Favorites (${osmandFavorites.size} synced)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    StatusPill(
                        label = if (osmandFavorites.isNotEmpty()) "${osmandFavorites.size} Ready" else "Not Synced",
                        ok = osmandFavorites.isNotEmpty()
                    )
                }
                Text(
                    text = "Sync your OsmAnd Favorites so you can say \"Navigate to Home\" or any saved favorite name and route directly to its exact GPS coordinates!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (porterState.isReady) {
                        Button(
                            enabled = !isSyncingOsmAndFavs,
                            onClick = {
                                scope.launch {
                                    isSyncingOsmAndFavs = true
                                    val res = app.osmAndFavoritesRepository.syncViaPorter(
                                        porterController = app.porterController,
                                        osmandPackage = osmandPkg
                                    )
                                    osmandFavNotice = res.getOrElse { it.message ?: "Porter sync failed." }
                                    isSyncingOsmAndFavs = false
                                }
                            }
                        ) {
                            Text(if (isSyncingOsmAndFavs) "Syncing..." else "Sync from OsmAnd (Porter)")
                        }
                    }
                    OutlinedButton(
                        enabled = !isSyncingOsmAndFavs,
                        onClick = { importOsmAndFavLauncher.launch(arrayOf("*/*")) }
                    ) {
                        Text("Import favorites.gpx / .osf")
                    }
                    OutlinedButton(onClick = { showAddOsmAndFavDialog = true }) {
                        Text("+ Add Favorite")
                    }
                }
                if (!osmandFavNotice.isNullOrBlank()) {
                    Text(
                        text = osmandFavNotice!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (osmandFavorites.isNotEmpty()) {
                    val quickFavoriteNames by app.osmAndFavoritesRepository.quickFavoriteNames.collectAsState()
                    val quickFavorites = remember(osmandFavorites, quickFavoriteNames) {
                        com.assistant.gemini.navigation.OsmAndFavoritesRepository.resolveQuickFavorites(
                            allFavorites = osmandFavorites,
                            curatedNames = quickFavoriteNames
                        )
                    }
                    var menuTargetFav by remember { mutableStateOf<com.assistant.gemini.navigation.OsmAndFavorite?>(null) }
                    var replaceSlotFav by remember { mutableStateOf<com.assistant.gemini.navigation.OsmAndFavorite?>(null) }
                    var showAddQuickSlotPicker by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Synced Favorites (tap to navigate · hold to replace):",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { showAddQuickSlotPicker = true }) {
                                Text("+ Pin", style = MaterialTheme.typography.labelSmall)
                            }
                            if (quickFavoriteNames.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        app.osmAndFavoritesRepository.resetQuickFavorites()
                                        osmandFavNotice = "Reset Quick Favorites bar to default."
                                    }
                                ) {
                                    Text("Reset", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickFavorites.forEach { fav ->
                            @OptIn(ExperimentalFoundationApi::class)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(
                                        onClick = {
                                            val res = app.osmAndController.navigateTo(
                                                destination = fav.name,
                                                profile = selectedProfile,
                                                latitude = fav.latitude,
                                                longitude = fav.longitude
                                            )
                                            osmandFavNotice = res.message
                                        },
                                        onLongClick = {
                                            menuTargetFav = fav
                                        }
                                    )
                            ) {
                                Text(
                                    text = if (fav.category.isNotBlank()) "${fav.name} (${fav.category})" else fav.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Long-press action menu for a Synced Favorite slot
                    menuTargetFav?.let { target ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { menuTargetFav = null },
                            title = { Text(target.name) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (target.category.isNotBlank() || target.address.isNotBlank()) {
                                        Text(
                                            text = listOfNotNull(
                                                target.category.takeIf { it.isNotBlank() },
                                                target.address.takeIf { it.isNotBlank() }
                                            ).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            menuTargetFav = null
                                            replaceSlotFav = target
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Replace with Different Favorite...")
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val res = app.multiAppRouter.navigateWithApp(
                                                    destination = target.name,
                                                    appName = "Google Maps",
                                                    profile = selectedProfile,
                                                    latitude = target.latitude,
                                                    longitude = target.longitude
                                                )
                                                osmandFavNotice = res.message
                                                menuTargetFav = null
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Google Maps", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val res = app.multiAppRouter.navigateWithApp(
                                                    destination = target.name,
                                                    appName = "OsmAnd+",
                                                    profile = selectedProfile,
                                                    latitude = target.latitude,
                                                    longitude = target.longitude
                                                )
                                                osmandFavNotice = res.message
                                                menuTargetFav = null
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("OsmAnd+", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            app.osmAndFavoritesRepository.pinQuickFavoriteToFront(target.name)
                                            osmandFavNotice = "Pinned '${target.name}' to the front."
                                            menuTargetFav = null
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Pin to Front (First Slot)")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            app.osmAndFavoritesRepository.removeFromQuickFavorites(target.name)
                                            osmandFavNotice = "Removed '${target.name}' from quick bar (still available to AI voice)."
                                            menuTargetFav = null
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Remove from Quick Bar")
                                    }
                                    TextButton(
                                        onClick = {
                                            app.osmAndFavoritesRepository.remove(target.name)
                                            osmandFavNotice = "Deleted '${target.name}' from synced favorites."
                                            menuTargetFav = null
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Delete Favorite Permanently", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { menuTargetFav = null }) {
                                    Text("Close")
                                }
                            }
                        )
                    }

                    // Searchable Favorite Picker for Replace or Pin New Slot
                    if (replaceSlotFav != null || showAddQuickSlotPicker) {
                        var favSearch by remember { mutableStateOf("") }
                        val filtered = remember(osmandFavorites, favSearch) {
                            if (favSearch.isBlank()) osmandFavorites
                            else com.assistant.gemini.navigation.OsmAndFavoritesRepository.searchFavorites(favSearch, osmandFavorites)
                        }
                        val titleText = replaceSlotFav?.let { "Replace \"${it.name}\" With..." }
                            ?: "Pin Favorite to Quick Bar"

                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = {
                                replaceSlotFav = null
                                showAddQuickSlotPicker = false
                            },
                            title = { Text(titleText) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = favSearch,
                                        onValueChange = { favSearch = it },
                                        label = { Text("Search ${osmandFavorites.size} synced favorites...") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 280.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (filtered.isEmpty()) {
                                            Text(
                                                "No favorites match \"$favSearch\".",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        } else {
                                            filtered.take(80).forEach { candidate ->
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = MaterialTheme.colorScheme.background,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            val old = replaceSlotFav
                                                            if (old != null) {
                                                                app.osmAndFavoritesRepository.replaceQuickFavoriteSlot(
                                                                    oldName = old.name,
                                                                    newName = candidate.name
                                                                )
                                                                osmandFavNotice = "Replaced '${old.name}' with '${candidate.name}'."
                                                            } else {
                                                                app.osmAndFavoritesRepository.addQuickFavorite(candidate.name)
                                                                osmandFavNotice = "Pinned '${candidate.name}' to quick favorites."
                                                            }
                                                            replaceSlotFav = null
                                                            showAddQuickSlotPicker = false
                                                        }
                                                ) {
                                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                                        Text(
                                                            text = candidate.name,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                        if (candidate.category.isNotBlank() || candidate.address.isNotBlank()) {
                                                            Text(
                                                                text = listOfNotNull(
                                                                    candidate.category.takeIf { it.isNotBlank() },
                                                                    candidate.address.takeIf { it.isNotBlank() }
                                                                ).joinToString(" · "),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        replaceSlotFav = null
                                        showAddQuickSlotPicker = false
                                    }
                                ) {
                                    Text("Cancel")
                                }
                            }
                        )
                    }
                }
            }
        }

        if (showAddOsmAndFavDialog) {
            var favName by remember { mutableStateOf("") }
            var favLat by remember { mutableStateOf("") }
            var favLon by remember { mutableStateOf("") }
            var favCat by remember { mutableStateOf("") }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showAddOsmAndFavDialog = false },
                title = { Text("Add OsmAnd Favorite") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = favName,
                            onValueChange = { favName = it },
                            label = { Text("Favorite Name (e.g. Home, Cabin)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = favLat,
                            onValueChange = { favLat = it },
                            label = { Text("Latitude (e.g. 45.5152)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = favLon,
                            onValueChange = { favLon = it },
                            label = { Text("Longitude (e.g. -122.6784)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = favCat,
                            onValueChange = { favCat = it },
                            label = { Text("Category (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val lat = favLat.trim().toDoubleOrNull()
                            val lon = favLon.trim().toDoubleOrNull()
                            if (favName.isNotBlank() && lat != null && lon != null) {
                                app.osmAndFavoritesRepository.addOrUpdate(
                                    com.assistant.gemini.navigation.OsmAndFavorite(
                                        name = favName.trim(),
                                        latitude = lat,
                                        longitude = lon,
                                        category = favCat.trim()
                                    )
                                )
                                osmandFavNotice = "Saved OsmAnd favorite '${favName.trim()}'."
                                showAddOsmAndFavDialog = false
                            } else {
                                osmandFavNotice = "Enter a name and valid numeric latitude & longitude."
                            }
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddOsmAndFavDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        }
        sectionContent[SettingsSectionId.VOICE_TTS] = {
        // 8. Voice, TTS & Conversation Timing Preferences
        val availableVoices by app.ttsManager.availableVoices.collectAsState()
        var ttsRate by remember(settingsRevision) { mutableFloatStateOf(app.preferences.ttsSpeechRate) }
        var ttsPitch by remember(settingsRevision) { mutableFloatStateOf(app.preferences.ttsPitch) }
        var selectedVoiceName by remember(settingsRevision) { mutableStateOf(app.preferences.ttsVoiceName) }
        var showAllVoiceLanguages by remember { mutableStateOf(false) }
        var convModeEnabled by remember(settingsRevision) { mutableStateOf(app.preferences.conversationModeEnabled) }
        var convTimeoutSec by remember(settingsRevision) { mutableIntStateOf(app.preferences.conversationFollowUpTimeoutSec) }

        val displayedVoices = remember(availableVoices, showAllVoiceLanguages) {
            val filtered = if (showAllVoiceLanguages) {
                availableVoices
            } else {
                availableVoices.filter { it.isCurrentLanguage }.ifEmpty { availableVoices }
            }
            filtered.take(30)
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Voice, TTS & Conversation Timing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_FOLLOW_UP_TIMING,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Speak Responses (TTS)")
                        Text(
                            "Read replies, confirmations, and tool outcomes aloud.",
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

                // TTS Speed (Speech Rate)
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("TTS Speed", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = String.format(Locale.US, "%.2fx", ttsRate),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = ttsRate,
                        onValueChange = {
                            ttsRate = it
                            app.preferences.ttsSpeechRate = it
                            app.ttsManager.applySettings(speechRate = it, pitch = ttsPitch, voiceName = selectedVoiceName)
                        },
                        valueRange = 0.5f..2.0f,
                        steps = 14
                    )
                }

                // TTS Pitch
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("TTS Pitch", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = String.format(Locale.US, "%.2fx", ttsPitch),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = ttsPitch,
                        onValueChange = {
                            ttsPitch = it
                            app.preferences.ttsPitch = it
                            app.ttsManager.applySettings(speechRate = ttsRate, pitch = it, voiceName = selectedVoiceName)
                        },
                        valueRange = 0.5f..2.0f,
                        steps = 14
                    )
                }

                // TTS Voice Picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "TTS Voice (${availableVoices.size} installed)",
                        style = MaterialTheme.typography.labelLarge
                    )
                    TextButton(onClick = { showAllVoiceLanguages = !showAllVoiceLanguages }) {
                        Text(if (showAllVoiceLanguages) "My Language" else "All Languages")
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedVoiceName.isBlank(),
                        onClick = {
                            selectedVoiceName = ""
                            app.preferences.ttsVoiceName = ""
                            app.ttsManager.applySettings(speechRate = ttsRate, pitch = ttsPitch, voiceName = "")
                        },
                        label = { Text("System Default") }
                    )
                    displayedVoices.forEach { voice ->
                        FilterChip(
                            selected = selectedVoiceName == voice.name,
                            onClick = {
                                selectedVoiceName = voice.name
                                app.preferences.ttsVoiceName = voice.name
                                app.ttsManager.applySettings(
                                    speechRate = ttsRate,
                                    pitch = ttsPitch,
                                    voiceName = voice.name
                                )
                            },
                            label = { Text(voice.label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                app.ttsManager.speakAndAwait("Hello! Assistant's Assistant voice speed and pitch check is working.")
                                feedback = "TTS test finished."
                            }
                        }
                    ) {
                        Text("Test Voice")
                    }
                    OutlinedButton(
                        onClick = {
                            ttsRate = AppPreferences.DEFAULT_TTS_SPEECH_RATE
                            ttsPitch = AppPreferences.DEFAULT_TTS_PITCH
                            selectedVoiceName = ""
                            app.preferences.ttsSpeechRate = ttsRate
                            app.preferences.ttsPitch = ttsPitch
                            app.preferences.ttsVoiceName = ""
                            app.ttsManager.applySettings(ttsRate, ttsPitch, "")
                            feedback = "TTS voice reset to system defaults."
                        }
                    ) {
                        Text("Reset Voice")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.background)

                // Conversational Follow-Up Timing
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Conversational Follow-Up Mode")
                        Text(
                            "Automatically reopen the mic after replies so you can keep talking without re-triggering. Say \"thanks\" or \"that's all\" to end.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = convModeEnabled,
                        onCheckedChange = {
                            convModeEnabled = it
                            app.preferences.conversationModeEnabled = it
                        }
                    )
                }

                if (convModeEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Follow-Up Listening Window", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = AppPreferences.formatFollowUpTimeout(convTimeoutSec),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    FollowUpTimingScrollSelector(
                        selectedSec = convTimeoutSec,
                        includeOffOption = false,
                        onSelect = { sec ->
                            convTimeoutSec = sec
                            app.preferences.conversationFollowUpTimeoutSec = sec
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
                            "Automatically reopen the mic after asking to confirm a Telegram or Porter action.",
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

                var askDisambiguation by remember(settingsRevision) { mutableStateOf(app.preferences.askDisambiguationEnabled) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ask Which App for Navigation & Messaging")
                        Text(
                            "When you don't name an app (e.g. \"Navigate to Costco\" or \"Message Amanda\"), ask which nav app or messaging service to use first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = askDisambiguation,
                        onCheckedChange = {
                            askDisambiguation = it
                            app.preferences.askDisambiguationEnabled = it
                        }
                    )
                }
            }
        }

        }
        sectionContent[SettingsSectionId.WEAR_COMPANION] = {
        // 8b. Pixel Watch 3 / Wear OS Zero-Sideload Bridge
        androidx.compose.runtime.key(settingsRevision) {
            WearCompanionCard(
                app = app,
                onOpenHelpTopic = onOpenHelpTopic
            )
        }

        }
        sectionContent[SettingsSectionId.DIAGNOSTICS] = {
        // 9. Built-In Error Log & Bug Report System
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned {
                    innerOffsets[SettingsScrollSection.DIAGNOSTICS] = it.positionInParent().y.toInt()
                }
        ) {
            DiagnosticsAndBugReportCard(
                app = app,
                tdAuthState = tdAuthState,
                isAccessibilityConnected = isAccessibilityConnected,
                wakeWordRunning = wakeWordRunning,
                porterState = porterState
            )
        }

        }
        sectionContent[SettingsSectionId.UPDATES] = {
        // 10. App Updates via GitHub Releases
        var githubRepo by remember(settingsRevision) { mutableStateOf(app.preferences.githubRepo) }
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

                val apkDownloadState by app.apkUpdateInstaller.state.collectAsState()

                when (val res = updateResult) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        Text(
                            text = "New version ${res.release.tagName} available!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        val apkUrl = res.release.apkDownloadUrl
                        val canInstall = app.apkUpdateInstaller.canRequestPackageInstalls()

                        when (val dl = apkDownloadState) {
                            is com.assistant.gemini.update.ApkUpdateDownloadState.Downloading -> {
                                val mbDone = dl.downloadedBytes / (1024f * 1024f)
                                val totalText = if (dl.totalBytes > 0) {
                                    String.format(Locale.US, "%.1f / %.1f MB", mbDone, dl.totalBytes / (1024f * 1024f))
                                } else {
                                    String.format(Locale.US, "%.1f MB", mbDone)
                                }
                                Text(
                                    text = "Downloading ${dl.tagName} ($totalText)...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (dl.totalBytes > 0) {
                                    androidx.compose.material3.LinearProgressIndicator(
                                        progress = { dl.progress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }

                            is com.assistant.gemini.update.ApkUpdateDownloadState.ReadyToInstall -> {
                                Button(
                                    onClick = { app.apkUpdateInstaller.launchPackageInstaller(dl.apkFile) }
                                ) {
                                    Text("Install ${dl.tagName} Update Now")
                                }
                            }

                            is com.assistant.gemini.update.ApkUpdateDownloadState.Error -> {
                                Text(
                                    text = dl.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            com.assistant.gemini.update.ApkUpdateDownloadState.Idle -> Unit
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!apkUrl.isNullOrBlank()) {
                                Button(
                                    enabled = apkDownloadState !is com.assistant.gemini.update.ApkUpdateDownloadState.Downloading,
                                    onClick = {
                                        if (!canInstall) {
                                            app.apkUpdateInstaller.openInstallUnknownAppsSettings()
                                        } else {
                                            scope.launch {
                                                app.apkUpdateInstaller.downloadAndInstall(res.release.tagName, apkUrl)
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        if (canInstall) "Download & Update ${res.release.tagName}"
                                        else "Allow In-App Updates"
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val targetUrl = apkUrl ?: res.release.releasePageUrl
                                    if (targetUrl.isNotBlank()) openUrl(context, targetUrl)
                                }
                            ) {
                                Text("Download in Browser")
                            }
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

        }
        sectionContent[SettingsSectionId.HELP_ABOUT] = {
        // 11. About, Limitations & Battery Warnings Card
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("About, Limitations & Battery Guide", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_LIMITATIONS_DEVICES,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
                Text(
                    text = "Assistant's Assistant v${BuildConfig.VERSION_NAME} (GPL-3.0). Read privileged-access limitations (Porter/Shizuku, ADB, Tasker, Accessibility, DSP hotword), non-Pixel device warnings, and battery impact details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenAbout) {
                        Text("Open About & Limitations")
                    }
                    OutlinedButton(onClick = { onOpenHelpTopic(HelpContent.TOPIC_LIMITATIONS_DEVICES) }) {
                        Text("Search Help")
                    }
                }
            }
        }

        }
        // ---- Re-arrangeable collapsible sections ----
        run {
            var sectionOrder by remember(settingsRevision) { mutableStateOf(SettingsSectionOrderHelper.normalize(app.preferences.getSettingsSectionOrderIds())) }
            var reorderMode by remember { mutableStateOf(false) }
            var sosHeaderEnabled by remember(settingsRevision) { mutableStateOf(app.preferences.crashSosEnabled) }
            sectionContent[SettingsSectionId.CRASH_SOS] = {
                CrashSosCard(app = app, onSosEnabledChanged = { sosHeaderEnabled = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Settings sections", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!reorderMode) {
                        val anyOpen = expandedSections.values.any { it }
                        TextButton(onClick = {
                            SettingsSectionId.entries.forEach { expandedSections[it] = !anyOpen }
                        }) { Text(if (anyOpen) "Collapse all" else "Expand all") }
                    }
                    OutlinedButton(onClick = { reorderMode = !reorderMode }) {
                        Text(if (reorderMode) "Done" else "Reorder")
                    }
                }
            }
            sectionOrder.forEachIndexed { index, id ->
                val body = sectionContent[id] ?: return@forEachIndexed
                val isSos = id == SettingsSectionId.CRASH_SOS
                CollapsibleSettingsSection(
                    title = id.defaultTitle,
                    expanded = expandedSections[id] == true,
                    onToggleExpand = { expandedSections[id] = expandedSections[id] != true },
                    modifier = Modifier.onGloballyPositioned { sectionIdOffsets[id] = it.positionInParent().y.toInt() },
                    toggleChecked = if (isSos) sosHeaderEnabled else null,
                    onToggleCheckedChange = if (isSos) { v ->
                        app.preferences.crashSosEnabled = v
                        sosHeaderEnabled = v
                    } else null,
                    reorderMode = reorderMode,
                    canMoveUp = index > 0,
                    canMoveDown = index < sectionOrder.lastIndex,
                    onMoveUp = {
                        sectionOrder = SettingsSectionOrderHelper.moveUp(sectionOrder, id)
                        app.preferences.saveSettingsSectionOrderIds(sectionOrder.map { it.name })
                    },
                    onMoveDown = {
                        sectionOrder = SettingsSectionOrderHelper.moveDown(sectionOrder, id)
                        app.preferences.saveSettingsSectionOrderIds(sectionOrder.map { it.name })
                    }
                ) { body() }
            }
        }

        if (!feedback.isNullOrBlank()) {
            Text(
                text = feedback!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

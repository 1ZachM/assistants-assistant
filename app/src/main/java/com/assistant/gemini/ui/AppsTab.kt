package com.assistant.gemini.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.apps.InstalledAppEntry
import com.assistant.gemini.data.AppInteractionConfig
import com.assistant.gemini.data.AppInteractionMode
import com.assistant.gemini.porter.PorterCommandBuilder
import kotlinx.coroutines.launch

private enum class AppListFilter(val label: String) {
    ALL("All"),
    SELECTED("Selected"),
    BUILT_IN("Built-in")
}

@Composable
fun AppsTab(
    app: AssistantApp,
    onOpenSettingsTab: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val porterState by app.porterController.uiState.collectAsState()
    val settingsRevision by app.settingsRevision.collectAsState()

    var installedApps by remember(settingsRevision) {
        mutableStateOf(app.installedAppsRepository.loadInstalledApps())
    }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(AppListFilter.ALL) }
    var expandedPackage by remember { mutableStateOf<String?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    fun updateAppConfig(updatedConfig: AppInteractionConfig) {
        app.preferences.saveAppConfig(updatedConfig)
        when (updatedConfig.packageName) {
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram" ->
                app.preferences.telegramAutoRunWithoutConfirmation = !updatedConfig.requireConfirmation

            "net.osmand.plus",
            "net.osmand",
            "net.osmand.dev" ->
                app.preferences.osmandAutoRunWithoutConfirmation = !updatedConfig.requireConfirmation

            "net.dinglisch.android.taskerm",
            "net.dinglisch.android.tasker" ->
                app.preferences.taskerAutoRunWithoutConfirmation = !updatedConfig.requireConfirmation

            "eu.darken.porter",
            "moe.shizuku.privileged.api" ->
                app.preferences.porterAutoRunWithoutConfirmation = !updatedConfig.requireConfirmation
        }
        installedApps = installedApps.map { entry ->
            if (entry.packageName == updatedConfig.packageName) {
                entry.copy(config = updatedConfig)
            } else {
                entry
            }
        }
    }

    val selectedCount = installedApps.count { it.config.enabled }

    val filteredApps = remember(installedApps, searchQuery, activeFilter) {
        val needle = searchQuery.trim().lowercase()
        installedApps.filter { entry ->
            val filterOk = when (activeFilter) {
                AppListFilter.ALL -> true
                AppListFilter.SELECTED -> entry.config.enabled
                AppListFilter.BUILT_IN -> entry.isBuiltInIntegration
            }
            val queryOk = needle.isEmpty() ||
                entry.displayName.lowercase().contains(needle) ||
                entry.packageName.lowercase().contains(needle) ||
                entry.config.aliases.lowercase().contains(needle) ||
                (entry.builtInTag?.lowercase()?.contains(needle) == true)
            filterOk && queryOk
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header + search + filter chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$selectedCount app(s) selected for AI interaction",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Check apps to enable them, then tap any app to configure aliases, mode, and custom AI instructions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        installedApps = app.installedAppsRepository.loadInstalledApps()
                        actionFeedback = "Refreshed ${installedApps.size} installed apps."
                    }
                ) {
                    Text("Refresh")
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search installed apps or packages...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppListFilter.entries.forEach { filter ->
                    val label = when (filter) {
                        AppListFilter.ALL -> "${filter.label} (${installedApps.size})"
                        AppListFilter.SELECTED -> "${filter.label} ($selectedCount)"
                        AppListFilter.BUILT_IN -> filter.label
                    }
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { activeFilter = filter },
                        label = { Text(label) }
                    )
                }
            }

            if (!actionFeedback.isNullOrBlank()) {
                Text(
                    text = actionFeedback!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filteredApps, key = { it.packageName }) { entry ->
                val isExpanded = expandedPackage == entry.packageName
                AppConfigCard(
                    entry = entry,
                    isExpanded = isExpanded,
                    porterReady = porterState.isReady,
                    onToggleExpand = {
                        expandedPackage = if (isExpanded) null else entry.packageName
                    },
                    onToggleChecked = { checked ->
                        updateAppConfig(entry.config.copy(enabled = checked))
                    },
                    onSaveConfig = { updated ->
                        updateAppConfig(updated)
                    },
                    onLaunchApp = {
                        val launched = launchInstalledApp(context, entry.packageName)
                        actionFeedback = if (launched) {
                            "Opened ${entry.displayName}."
                        } else {
                            "Couldn't launch ${entry.displayName}."
                        }
                    },
                    onOpenAndroidAppInfo = {
                        openTargetAppInfo(context, entry.packageName)
                    },
                    onForceStopViaPorter = {
                        scope.launch {
                            val cmd = PorterCommandBuilder.buildCommand(
                                action = "force_stop_app",
                                packageName = entry.packageName
                            ).getOrNull()
                            if (cmd != null) {
                                val res = app.porterController.execShell(cmd)
                                actionFeedback = if (res.success) {
                                    "Force-stopped ${entry.displayName} via Porter."
                                } else {
                                    res.summary
                                }
                            }
                        }
                    },
                    onOpenBuiltInSettings = onOpenSettingsTab
                )
            }
        }
    }
}

@Composable
private fun AppConfigCard(
    entry: InstalledAppEntry,
    isExpanded: Boolean,
    porterReady: Boolean,
    onToggleExpand: () -> Unit,
    onToggleChecked: (Boolean) -> Unit,
    onSaveConfig: (AppInteractionConfig) -> Unit,
    onLaunchApp: () -> Unit,
    onOpenAndroidAppInfo: () -> Unit,
    onForceStopViaPorter: () -> Unit,
    onOpenBuiltInSettings: () -> Unit
) {
    val cfg = entry.config
    var aliasesText by remember(entry.packageName, cfg.aliases) { mutableStateOf(cfg.aliases) }
    var notesText by remember(entry.packageName, cfg.customNotes) { mutableStateOf(cfg.customNotes) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (cfg.enabled) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = cfg.enabled,
                    onCheckedChange = onToggleChecked
                )
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = entry.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (entry.builtInTag != null) {
                            Text(
                                text = entry.builtInTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF34D399),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF12352C))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = entry.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (cfg.enabled) {
                        val meta = buildList {
                            add(cfg.interactionMode.label)
                            add(if (!cfg.requireConfirmation) "Auto-run" else "Ask first")
                            if (cfg.aliases.isNotBlank()) add("Aliases: ${cfg.aliases}")
                            if (cfg.customNotes.isNotBlank()) add("Custom notes")
                        }.joinToString(" • ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                TextButton(onClick = onToggleExpand) {
                    Text(if (isExpanded) "Done" else "Settings")
                }
            }

            if (isExpanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.background)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Interaction Mode",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppInteractionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = cfg.interactionMode == mode,
                                onClick = {
                                    onSaveConfig(cfg.copy(enabled = true, interactionMode = mode))
                                },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Text(
                        text = cfg.interactionMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = aliasesText,
                        onValueChange = {
                            aliasesText = it
                            onSaveConfig(cfg.copy(aliases = it))
                        },
                        label = { Text("Voice Aliases (comma-separated)") },
                        placeholder = { Text("e.g. music, tunes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = notesText,
                        onValueChange = {
                            notesText = it
                            onSaveConfig(cfg.copy(customNotes = it))
                        },
                        label = { Text("Direct AI Instructions for ${entry.displayName}") },
                        placeholder = { Text("e.g. Use the top search bar, or prefer Porter commands...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-run without confirmation", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "When checked, commands for ${entry.displayName} run right away. Uncheck to ask Yes/No before executing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = !cfg.requireConfirmation,
                            onCheckedChange = { autoRun ->
                                onSaveConfig(cfg.copy(requireConfirmation = !autoRun))
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.background)

                    // Direct Functionality / Integrations Builder (like Telegram & OsmAnd!)
                    val context = LocalContext.current
                    var showAddActionDialog by remember { mutableStateOf(false) }
                    var testActionNotice by remember { mutableStateOf<String?>(null) }
                    val suggestedTemplates = remember(entry.packageName, entry.displayName) {
                        com.assistant.gemini.apps.DirectAppTemplates.suggestionsFor(
                            packageName = entry.packageName,
                            displayName = entry.displayName,
                            context = context
                        )
                    }

                    Text(
                        text = "Direct App Actions (${cfg.directActions.size} configured)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Give ${entry.displayName} direct AI actions (deep links, Android Intents, or broadcasts). Only intents exported by ${entry.displayName} are suggested below; for in-app taps/editing (like inside Google Sheets), use Accessibility UI mode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!testActionNotice.isNullOrBlank()) {
                        Text(
                            text = testActionNotice!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Existing configured direct actions
                    cfg.directActions.forEach { action ->
                        val placeholders = com.assistant.gemini.apps.CustomAppActionExecutor.extractPlaceholderNames(action)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = action.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = action.launchType.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (action.description.isNotBlank()) {
                                Text(
                                    text = action.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val targetPreview = action.uriTemplate.ifBlank { action.intentAction }
                            Text(
                                text = "$targetPreview" +
                                    if (placeholders.isNotEmpty()) " · Params: ${placeholders.joinToString(", ")}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val sampleParams = placeholders.associateWith { "test" }
                                        val res = com.assistant.gemini.apps.CustomAppActionExecutor(context)
                                            .execute(cfg, action, sampleParams)
                                        testActionNotice = res.message
                                    }
                                ) {
                                    Text("Test")
                                }
                                TextButton(
                                    onClick = {
                                        val updated = cfg.directActions.filterNot { it.id == action.id }
                                        onSaveConfig(cfg.copy(directActions = updated))
                                    }
                                ) {
                                    Text("Remove")
                                }
                            }
                        }
                    }

                    // One-tap suggested templates for this app
                    val availableTemplates = suggestedTemplates.filter { tpl ->
                        cfg.directActions.none { it.name.equals(tpl.name, ignoreCase = true) }
                    }
                    if (availableTemplates.isNotEmpty()) {
                        Text("Quick Direct Templates (Tap to Add):", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            availableTemplates.forEach { tpl ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        onSaveConfig(
                                            cfg.copy(
                                                enabled = true,
                                                interactionMode = AppInteractionMode.DIRECT_INTEGRATION,
                                                directActions = cfg.directActions + tpl
                                            )
                                        )
                                    },
                                    label = { Text("+ ${tpl.name}") }
                                )
                            }
                        }
                    }

                    OutlinedButton(onClick = { showAddActionDialog = true }) {
                        Text("+ Add Custom Direct Action")
                    }

                    if (showAddActionDialog) {
                        AddCustomDirectActionDialog(
                            appDisplayName = entry.displayName,
                            onAdd = { newAction ->
                                onSaveConfig(
                                    cfg.copy(
                                        enabled = true,
                                        interactionMode = AppInteractionMode.DIRECT_INTEGRATION,
                                        directActions = cfg.directActions + newAction
                                    )
                                )
                                showAddActionDialog = false
                            },
                            onDismiss = { showAddActionDialog = false }
                        )
                    }

                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = onLaunchApp) {
                            Text("Open App")
                        }
                        OutlinedButton(onClick = onOpenAndroidAppInfo) {
                            Text("App Info")
                        }
                        if (porterReady) {
                            OutlinedButton(onClick = onForceStopViaPorter) {
                                Text("Force Stop (Porter)")
                            }
                        }
                        if (entry.isBuiltInIntegration) {
                            OutlinedButton(onClick = onOpenBuiltInSettings) {
                                Text("${entry.builtInTag} Setup")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomDirectActionDialog(
    appDisplayName: String,
    onAdd: (com.assistant.gemini.data.DirectAppAction) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var launchType by remember { mutableStateOf(com.assistant.gemini.data.DirectActionLaunchType.VIEW_URI) }
    var uriTemplate by remember { mutableStateOf("") }
    var intentAction by remember { mutableStateOf(Intent.ACTION_VIEW) }
    var extrasRaw by remember { mutableStateOf("") }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "New Direct Action for $appDisplayName",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    com.assistant.gemini.data.DirectActionLaunchType.entries.forEach { t ->
                        FilterChip(
                            selected = launchType == t,
                            onClick = { launchType = t },
                            label = { Text(t.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Action Name") },
                    placeholder = { Text("e.g. Play Song, Send Message") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("AI Description (when to use)") },
                    placeholder = { Text("Search and play a track or playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = uriTemplate,
                    onValueChange = { uriTemplate = it },
                    label = { Text("URI / Deep Link Template (optional)") },
                    placeholder = { Text("e.g. spotify:search:{query}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = intentAction,
                    onValueChange = { intentAction = it },
                    label = { Text("Android Intent Action") },
                    placeholder = { Text("android.intent.action.VIEW") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = extrasRaw,
                    onValueChange = { extrasRaw = it },
                    label = { Text("Extras (optional, key=value per line)") },
                    placeholder = { Text("query={query}") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (uriTemplate.isNotBlank() || intentAction.isNotBlank()),
                onClick = {
                    val extrasMap = extrasRaw.lineSequence()
                        .map { it.trim() }
                        .filter { it.contains("=") }
                        .associate { line ->
                            val k = line.substringBefore("=").trim()
                            val v = line.substringAfter("=").trim()
                            k to v
                        }
                    onAdd(
                        com.assistant.gemini.data.DirectAppAction(
                            id = "custom_${System.currentTimeMillis()}",
                            name = name.trim(),
                            description = description.trim().ifBlank { "Run ${name.trim()} in $appDisplayName" },
                            launchType = launchType,
                            uriTemplate = uriTemplate.trim(),
                            intentAction = intentAction.trim().ifBlank { Intent.ACTION_VIEW },
                            extrasTemplates = extrasMap
                        )
                    )
                }
            ) {
                Text("Add Action")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun launchInstalledApp(context: Context, packageName: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    } ?: return false
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

private fun openTargetAppInfo(context: Context, packageName: String) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

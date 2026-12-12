package com.assistant.gemini.ui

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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.ai.GeminiNanoAvailability
import com.assistant.gemini.ai.OfflineBackendMode
import com.assistant.gemini.ai.OfflineModelCatalog
import com.assistant.gemini.ai.OfflineModelManager
import kotlinx.coroutines.launch

/**
 * Settings / Setup Wizard UI section for On-Device Gemini Nano (Pixel 9+ / AICore).
 */
@Composable
fun GeminiNanoSettingsSection(app: AssistantApp) {
    val scope = rememberCoroutineScope()
    val nanoState by app.geminiNanoClient.uiState.collectAsState()

    LaunchedEffect(Unit) {
        if (nanoState.availability == GeminiNanoAvailability.UNKNOWN) {
            app.geminiNanoClient.refreshStatus()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Gemini Nano (Android AICore)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            val statusLabel = when (nanoState.availability) {
                GeminiNanoAvailability.AVAILABLE -> "Ready ✓"
                GeminiNanoAvailability.DOWNLOADABLE -> "Downloadable"
                GeminiNanoAvailability.DOWNLOADING -> "Downloading..."
                GeminiNanoAvailability.UNAVAILABLE -> "Unavailable"
                GeminiNanoAvailability.UNKNOWN -> "Checking..."
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (nanoState.isReady) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        }

        Text(
            text = nanoState.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (nanoState.baseModelName.isNotBlank()) {
            Text(
                text = "Detected system model: ${nanoState.baseModelName} (${nanoState.selectedProfileLabel})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (nanoState.diagnosticSummary.isNotBlank()) {
            Text(
                text = "Diagnostics: ${nanoState.diagnosticSummary}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (nanoState.availability == GeminiNanoAvailability.DOWNLOADING) {
            if (nanoState.totalDownloadBytes > 0L) {
                val progress = (nanoState.downloadBytes.toFloat() / nanoState.totalDownloadBytes.toFloat())
                    .coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        val context = androidx.compose.ui.platform.LocalContext.current

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                enabled = !nanoState.isBusy,
                onClick = { scope.launch { app.geminiNanoClient.refreshStatus() } }
            ) {
                Text("Check Status")
            }

            if (nanoState.availability == GeminiNanoAvailability.DOWNLOADABLE ||
                nanoState.availability == GeminiNanoAvailability.DOWNLOADING
            ) {
                Button(
                    enabled = !nanoState.isBusy,
                    onClick = { scope.launch { app.geminiNanoClient.downloadAndWarmup() } }
                ) {
                    Text("Download via AICore")
                }
            }

            if (nanoState.isReady) {
                Button(
                    enabled = !nanoState.isBusy,
                    onClick = { scope.launch { app.geminiNanoClient.warmup() } }
                ) {
                    Text("Warm Up Model")
                }
            }

            if (!nanoState.isReady) {
                OutlinedButton(
                    onClick = {
                        openUrl(context, "https://play.google.com/store/apps/details?id=com.google.android.aicore")
                    }
                ) {
                    Text("Update AICore")
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    }
                ) {
                    Text("Developer Options")
                }
            }
        }

        Text(
            text = "Tip for Pixel 9 Pro XL: Update Android AICore in Play Store, then in Settings → System → Developer options → AICore Settings enable AICore Persistent / Developer Preview and tap Check Status. (Note: AICore requires a locked bootloader; if your bootloader is unlocked, Gemma 4 E2B in 'Offline Model' runs the same Gemma 4 architecture with no bootloader restrictions!)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Settings / Setup Wizard UI section for Downloadable Offline Models (LiteRT-LM)
 * that work on any arm64 Android phone (including Pixel, Samsung, OnePlus, etc.).
 */
@Composable
fun OfflineModelSettingsSection(app: AssistantApp) {
    val scope = rememberCoroutineScope()
    val downloadState by app.offlineModelManager.downloadState.collectAsState()
    val installedModels by app.offlineModelManager.installedModels.collectAsState()
    val engineState by app.localLiteRtClient.uiState.collectAsState()

    var selectedModelId by remember { mutableStateOf(app.preferences.offlineSelectedModelId) }
    var backendMode by remember {
        mutableStateOf(OfflineBackendMode.fromPref(app.preferences.offlineBackendPreference))
    }
    var hfToken by remember { mutableStateOf(app.preferences.huggingFaceToken) }
    var showHfTokenField by remember { mutableStateOf(app.preferences.huggingFaceToken.isNotBlank()) }
    var localNotice by remember { mutableStateOf<String?>(null) }

    val importPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = app.offlineModelManager.importModelFromUri(uri)
                res.onSuccess { imported ->
                    selectedModelId = imported.spec.id
                    localNotice = "Imported ${imported.spec.displayName} (${OfflineModelManager.formatSize(imported.sizeBytes)})."
                }.onFailure { err ->
                    localNotice = "Import failed: ${err.message ?: err.javaClass.simpleName}"
                }
            }
        }
    }

    LaunchedEffect(installedModels) {
        selectedModelId = app.preferences.offlineSelectedModelId
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Offline Local Models (LiteRT-LM)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = when {
                    engineState.isLoading -> "Loading..."
                    engineState.isLoaded -> "Loaded (${engineState.activeBackendLabel})"
                    installedModels.isNotEmpty() -> "${installedModels.size} Ready"
                    else -> "Download Needed"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (engineState.isLoaded || installedModels.isNotEmpty()) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        }

        Text(
            text = engineState.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Accelerator selector
        Text("Hardware Accelerator", style = MaterialTheme.typography.labelMedium)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OfflineBackendMode.entries.forEach { mode ->
                FilterChip(
                    selected = backendMode == mode,
                    onClick = {
                        backendMode = mode
                        app.preferences.offlineBackendPreference = mode.prefValue
                    },
                    label = { Text(mode.label) }
                )
            }
        }

        // Optional Hugging Face Bearer token for gated downloads
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Optional Hugging Face Token (gated models)",
                style = MaterialTheme.typography.labelMedium
            )
            TextButton(onClick = { showHfTokenField = !showHfTokenField }) {
                Text(if (showHfTokenField) "Hide" else "Configure")
            }
        }
        if (showHfTokenField) {
            SecretTextField(
                value = hfToken,
                onValueChange = {
                    hfToken = it
                    app.preferences.huggingFaceToken = it
                },
                label = "Hugging Face Bearer Token (hf_...)",
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Engine warm-up / unload / import controls
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                enabled = installedModels.isNotEmpty() && !engineState.isLoading && !downloadState.isDownloading,
                onClick = {
                    scope.launch {
                        val r = app.localLiteRtClient.warmupSelectedModel()
                        localNotice = r.getOrElse { it.message ?: "Failed to load model." }
                    }
                }
            ) {
                Text(if (engineState.isLoaded) "Reload Model" else "Load / Warm Up")
            }

            if (engineState.isLoaded) {
                OutlinedButton(
                    enabled = !engineState.isLoading,
                    onClick = {
                        scope.launch {
                            app.localLiteRtClient.unloadModel()
                            localNotice = "Unloaded model from RAM."
                        }
                    }
                ) {
                    Text("Unload RAM")
                }
            }

            OutlinedButton(
                enabled = !downloadState.isDownloading,
                onClick = { importPickerLauncher.launch(arrayOf("*/*")) }
            ) {
                Text("Import .litertlm File")
            }
        }

        // Active download / waiting-for-network / paused banner
        if (downloadState.isDownloading || downloadState.isPaused) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = downloadState.statusMessage ?: "Downloading ${downloadState.modelName}...",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (downloadState.waitingForNetwork) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (downloadState.isDownloading) {
                        TextButton(onClick = { app.offlineModelManager.pauseDownload() }) {
                            Text("Pause")
                        }
                    } else if (downloadState.isPaused) {
                        Row {
                            TextButton(onClick = { app.offlineModelManager.resumePausedDownload() }) {
                                Text("Resume")
                            }
                            TextButton(onClick = { app.offlineModelManager.cancelAndDiscardDownload() }) {
                                Text("Discard")
                            }
                        }
                    }
                }
                val progress = downloadState.progressFraction
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (downloadState.isDownloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        val bannerMsg = downloadState.error ?: localNotice ?: if (!downloadState.isPaused) downloadState.statusMessage else null
        if (!downloadState.isDownloading && !bannerMsg.isNullOrBlank()) {
            Text(
                text = bannerMsg,
                style = MaterialTheme.typography.bodySmall,
                color = if (downloadState.error != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.background)

        // Curated downloadable open-weight models + imported files
        Text("Downloadable Open-Weight Models (Resumable · No Account Needed)", style = MaterialTheme.typography.labelLarge)

        val installedById = installedModels.associateBy { it.spec.id }
        val customImported = installedModels.filter { it.spec.isImported }

        OfflineModelCatalog.PRESETS.forEach { preset ->
            val installed = installedById[preset.id]
            val isSelected = selectedModelId == preset.id
            val savedPartialBytes = if (installed == null) app.offlineModelManager.partialBytesFor(preset) else 0L
            OfflineModelRow(
                title = preset.displayName,
                subtitle = "${preset.approxSizeLabel} · ${preset.minRamHint}",
                description = preset.description,
                isInstalled = installed != null,
                installedSizeLabel = installed?.let { OfflineModelManager.formatSize(it.sizeBytes) },
                partialSavedLabel = if (savedPartialBytes > 0L) OfflineModelManager.formatSize(savedPartialBytes) else null,
                isSelected = isSelected,
                isDownloadingThis = downloadState.isDownloading && downloadState.modelId == preset.id,
                anyDownloadBusy = downloadState.isDownloading,
                onDownload = { app.offlineModelManager.startDownload(preset) },
                onDiscardPartial = { app.offlineModelManager.cancelAndDiscardDownload(preset) },
                onSelect = {
                    selectedModelId = preset.id
                    app.preferences.offlineSelectedModelId = preset.id
                    localNotice = "Selected ${preset.displayName} as active offline model."
                },
                onDelete = {
                    scope.launch {
                        if (engineState.isLoaded) app.localLiteRtClient.unloadModel()
                        app.offlineModelManager.deleteModel(preset.id)
                        selectedModelId = app.preferences.offlineSelectedModelId
                        localNotice = "Deleted ${preset.displayName} and cleared its cache."
                    }
                }
            )
        }

        customImported.forEach { imported ->
            val isSelected = selectedModelId == imported.spec.id
            OfflineModelRow(
                title = imported.spec.displayName,
                subtitle = "${OfflineModelManager.formatSize(imported.sizeBytes)} · Imported .litertlm",
                description = imported.spec.description,
                isInstalled = true,
                installedSizeLabel = OfflineModelManager.formatSize(imported.sizeBytes),
                partialSavedLabel = null,
                isSelected = isSelected,
                isDownloadingThis = false,
                anyDownloadBusy = downloadState.isDownloading,
                onDownload = {},
                onDiscardPartial = {},
                onSelect = {
                    selectedModelId = imported.spec.id
                    app.preferences.offlineSelectedModelId = imported.spec.id
                    localNotice = "Selected ${imported.spec.displayName}."
                },
                onDelete = {
                    scope.launch {
                        if (engineState.isLoaded) app.localLiteRtClient.unloadModel()
                        app.offlineModelManager.deleteModel(imported.spec.id)
                        selectedModelId = app.preferences.offlineSelectedModelId
                        localNotice = "Deleted ${imported.spec.displayName}."
                    }
                }
            )
        }
    }
}

@Composable
private fun OfflineModelRow(
    title: String,
    subtitle: String,
    description: String,
    isInstalled: Boolean,
    installedSizeLabel: String?,
    partialSavedLabel: String?,
    isSelected: Boolean,
    isDownloadingThis: Boolean,
    anyDownloadBusy: Boolean,
    onDownload: () -> Unit,
    onDiscardPartial: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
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
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (isInstalled && isSelected) {
                Text(
                    text = "Active ✓",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isInstalled) {
                Button(
                    enabled = !anyDownloadBusy,
                    onClick = onDownload
                ) {
                    Text(
                        when {
                            isDownloadingThis -> "Downloading..."
                            !partialSavedLabel.isNullOrBlank() -> "Resume ($partialSavedLabel saved)"
                            else -> "Download"
                        }
                    )
                }
                if (!partialSavedLabel.isNullOrBlank() && !isDownloadingThis) {
                    OutlinedButton(
                        enabled = !anyDownloadBusy,
                        onClick = onDiscardPartial
                    ) {
                        Text("Discard Partial")
                    }
                }
            } else {
                if (!isSelected) {
                    Button(onClick = onSelect) {
                        Text("Use This Model")
                    }
                }
                OutlinedButton(
                    enabled = !anyDownloadBusy,
                    onClick = onDelete
                ) {
                    Text("Delete (${installedSizeLabel ?: ""})")
                }
            }
        }
    }
}

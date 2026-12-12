package com.assistant.gemini.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.memory.MemoryCategory
import com.assistant.gemini.memory.MemoryFact
import com.assistant.gemini.sync.DriveMemorySyncManager
import com.assistant.gemini.sync.FolderBackupEntry
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Everyday-user zero-OAuth Settings Card for the Onboard AI Learning & Memory Database
 * (`assistant_memory.db`, single-file SQLite TRUNCATE mode) and Google Drive / Cloud Folder Sync.
 *
 * Uses Android's native Storage Access Framework (SAF), which natively exposes EVERY signed-in
 * Google Drive account on the user's phone (plus Nextcloud, MEGA, OneDrive, and Local Storage)
 * with ZERO Google Cloud Console / OAuth / SHA-1 developer setup!
 *
 * Strictly separate from the App Settings Backup card.
 */
@Composable
fun AiLearningMemoryAndDriveCard(
    app: AssistantApp,
    onOpenHelpTopic: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val facts by app.memoryRepository.facts.collectAsState()

    var autoLearnEnabled by remember { mutableStateOf(app.preferences.memoryAutoLearnEnabled) }
    var promptInjectionEnabled by remember { mutableStateOf(app.preferences.memoryPromptInjectionEnabled) }
    var syncTreeUri by remember { mutableStateOf(app.preferences.memorySyncTreeUri) }
    var syncTreeLabel by remember { mutableStateOf(app.preferences.memorySyncTreeLabel) }
    var linkedFileUri by remember { mutableStateOf(app.preferences.memorySyncLinkedFileUri) }
    var linkedFileLabel by remember { mutableStateOf(app.preferences.memorySyncLinkedFileLabel) }
    var subfolderName by remember { mutableStateOf(app.preferences.driveMemorySubfolder) }
    var autoBackupEnabled by remember { mutableStateOf(app.preferences.driveAutoBackupMemory) }
    var lastBackupMs by remember { mutableStateOf(app.preferences.driveLastMemoryBackupMs) }
    var lastBackupSummary by remember { mutableStateOf(app.preferences.driveLastMemoryBackupSummary) }
    var mergeOnRestore by remember { mutableStateOf(true) }

    var isSyncBusy by remember { mutableStateOf(false) }
    var syncNotice by remember { mutableStateOf<String?>(null) }
    var syncIsError by remember { mutableStateOf(false) }

    var showMemoryManagerDialog by remember { mutableStateOf(false) }
    var folderBackupsToPick by remember { mutableStateOf<List<FolderBackupEntry>?>(null) }
    var dbSizeInfo by remember { mutableStateOf(com.assistant.gemini.sync.MemoryDbSizeInfo()) }

    val deviceSubfolder = remember { DriveMemorySyncManager.defaultDeviceSubfolderName() }

    LaunchedEffect(Unit) {
        app.memoryRepository.refreshFacts()
    }

    LaunchedEffect(facts.size, lastBackupMs, linkedFileUri, syncTreeUri, subfolderName) {
        dbSizeInfo = app.folderMemorySyncManager.readDatabaseSizes()
    }

    // 1. Link a Google Drive (or Nextcloud / MEGA / OneDrive / Local) .db file ONCE -> persisted R/W URI!
    val linkDriveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-sqlite3")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            val label = app.folderMemorySyncManager.resolveDisplayName(uri)
            linkedFileUri = uri.toString()
            linkedFileLabel = label
            app.preferences.memorySyncLinkedFileUri = uri.toString()
            app.preferences.memorySyncLinkedFileLabel = label
            scope.launch {
                isSyncBusy = true
                val res = app.folderMemorySyncManager.backupNow()
                syncIsError = res.isFailure
                syncNotice = res.getOrElse { it.message ?: "Linked file backup failed." }
                lastBackupMs = app.preferences.driveLastMemoryBackupMs
                lastBackupSummary = app.preferences.driveLastMemoryBackupSummary
                isSyncBusy = false
            }
        }
    }

    // 2. Choose a Sync Folder (supports Local / SD Card / Nextcloud / Syncthing / Drive folders + subfolders!)
    val pickSyncFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            val label = app.folderMemorySyncManager.resolveDisplayName(treeUri)
            syncTreeUri = treeUri.toString()
            syncTreeLabel = label
            app.preferences.memorySyncTreeUri = treeUri.toString()
            app.preferences.memorySyncTreeLabel = label
            syncIsError = false
            syncNotice = "Linked Sync Folder '$label'. Tap 'Backup Database Now' anytime!"
        }
    }

    // 3. Pick any .db file from Google Drive (all signed-in accounts!), Nextcloud, MEGA, or Local to Restore/Merge
    val pickRestoreFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // Also offer to remember this Drive/cloud file for future one-tap sync if none linked yet
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            scope.launch {
                isSyncBusy = true
                val res = app.memoryRepository.importLocalDbFromUri(uri, mergeOnly = mergeOnRestore)
                syncIsError = res.isFailure
                syncNotice = res.getOrElse { it.message ?: "Restore failed." }
                isSyncBusy = false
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "AI Learning Memory & Drive Sync",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_AI_MEMORY_DRIVE,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
                Text(
                    text = "${facts.size} Facts",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Text(
                text = "Separate from Settings Backup. Stores ONLY learned contact aliases, OsmAnd routing preferences, app rules, and personal facts inside single-file SQLite (assistant_memory.db, TRUNCATE mode) for multi-device sharing and reinstall survival.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Inject Memories into AI Prompts", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Prepends top learned facts to every active AI model (Gemma 4, Gemini, ChatGPT, Grok, Claude, etc.).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = promptInjectionEnabled,
                    onCheckedChange = {
                        promptInjectionEnabled = it
                        app.preferences.memoryPromptInjectionEnabled = it
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Learn Preferences & Corrections", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Automatically extracts permanent aliases, routing prefs, or rules after conversations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoLearnEnabled,
                    onCheckedChange = {
                        autoLearnEnabled = it
                        app.preferences.memoryAutoLearnEnabled = it
                    }
                )
            }

            Button(onClick = { showMemoryManagerDialog = true }) {
                Text("View / Edit Learned Memories (${facts.size})")
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            // Everyday-user Google Drive & Cloud Folder Sync (Zero OAuth / Uses phone's signed-in accounts!)
            Text(
                text = "Google Drive & Cloud Folder Sync (No OAuth Needed)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Uses your phone's built-in file & Google Drive picker (all signed-in Google accounts, Nextcloud, MEGA, OneDrive, or Local Storage) — zero developer setup!",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Active sync target status box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val hasTarget = linkedFileUri.isNotBlank() || syncTreeUri.isNotBlank()
                Text(
                    text = if (hasTarget) "Active Sync Destination ✓" else "No Destination Linked Yet",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasTarget) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                )
                if (linkedFileUri.isNotBlank()) {
                    val linkedSizeText = dbSizeInfo.linkedFileBytes?.let {
                        " (${com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(it)})"
                    }.orEmpty()
                    Text(
                        text = "• Google Drive / Cloud File: ${linkedFileLabel.ifBlank { "assistant_memory_latest.db" }}$linkedSizeText",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (syncTreeUri.isNotBlank()) {
                    val cleanSub = DriveMemorySyncManager.sanitizeSubfolderName(subfolderName)
                    val pathText = if (cleanSub.isNotEmpty()) "${syncTreeLabel.ifBlank { "Folder" }}/$cleanSub/" else "${syncTreeLabel.ifBlank { "Folder" }}/"
                    val folderSizeText = dbSizeInfo.folderLatestBytes?.let {
                        " (${com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(it)})"
                    }.orEmpty()
                    Text(
                        text = "• Sync Folder: $pathText$folderSizeText",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val savedSizeLabel = buildString {
                    append("Saved Memory DB Size: ")
                    append(com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(dbSizeInfo.localDbBytes))
                    append(" local")
                    val remoteBytes = dbSizeInfo.linkedFileBytes ?: dbSizeInfo.folderLatestBytes
                    if (remoteBytes != null) {
                        append(" · ")
                        append(com.assistant.gemini.sync.FolderMemorySyncManager.formatSizeBytes(remoteBytes))
                        append(" synced")
                    }
                }
                Text(
                    text = savedSizeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (lastBackupMs > 0L) {
                    val formatted = remember(lastBackupMs) {
                        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(lastBackupMs))
                    }
                    Text(
                        text = "Last Backup: $formatted${if (lastBackupSummary.isNotBlank()) " · $lastBackupSummary" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Pick Google Drive file or Sync Folder
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !isSyncBusy,
                    onClick = {
                        // Opens system picker showing Google Drive (all accounts!), Nextcloud, MEGA, Local!
                        linkDriveFileLauncher.launch(DriveMemorySyncManager.LATEST_DB_NAME)
                    }
                ) {
                    Text(if (linkedFileUri.isBlank()) "Save / Link to Google Drive" else "Change Linked Drive File")
                }

                OutlinedButton(
                    enabled = !isSyncBusy,
                    onClick = { pickSyncFolderLauncher.launch(null) }
                ) {
                    Text(if (syncTreeUri.isBlank()) "Choose Sync Folder" else "Change Sync Folder")
                }

                if (linkedFileUri.isNotBlank() || syncTreeUri.isNotBlank()) {
                    TextButton(onClick = {
                        linkedFileUri = ""
                        linkedFileLabel = ""
                        syncTreeUri = ""
                        syncTreeLabel = ""
                        app.preferences.memorySyncLinkedFileUri = ""
                        app.preferences.memorySyncLinkedFileLabel = ""
                        app.preferences.memorySyncTreeUri = ""
                        app.preferences.memorySyncTreeLabel = ""
                        syncNotice = "Cleared linked sync targets."
                    }) {
                        Text("Unlink")
                    }
                }
            }

            // Subfolder selector when using Sync Folder
            if (syncTreeUri.isNotBlank()) {
                Text("Subfolder Inside Sync Folder (Multi-Device)", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = subfolderName.isBlank(),
                        onClick = {
                            subfolderName = ""
                            app.preferences.driveMemorySubfolder = ""
                        },
                        label = { Text("Folder Root") }
                    )
                    FilterChip(
                        selected = subfolderName == DriveMemorySyncManager.SHARED_MASTER_SUBFOLDER,
                        onClick = {
                            subfolderName = DriveMemorySyncManager.SHARED_MASTER_SUBFOLDER
                            app.preferences.driveMemorySubfolder = DriveMemorySyncManager.SHARED_MASTER_SUBFOLDER
                        },
                        label = { Text("SharedMaster/") }
                    )
                    FilterChip(
                        selected = subfolderName == deviceSubfolder,
                        onClick = {
                            subfolderName = deviceSubfolder
                            app.preferences.driveMemorySubfolder = deviceSubfolder
                        },
                        label = { Text("$deviceSubfolder/") }
                    )
                }
                OutlinedTextField(
                    value = subfolderName,
                    onValueChange = {
                        subfolderName = it
                        app.preferences.driveMemorySubfolder = it
                    },
                    label = { Text("Optional Subfolder Name") },
                    placeholder = { Text("SharedMaster or Pixel_9_Pro_XL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Backup & Restore action row
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (linkedFileUri.isNotBlank() || syncTreeUri.isNotBlank()) {
                    Button(
                        enabled = !isSyncBusy,
                        onClick = {
                            scope.launch {
                                isSyncBusy = true
                                syncIsError = false
                                syncNotice = "Backing up assistant_memory.db..."
                                val res = app.folderMemorySyncManager.backupNow()
                                syncIsError = res.isFailure
                                syncNotice = res.getOrElse { it.message ?: "Backup failed." }
                                lastBackupMs = app.preferences.driveLastMemoryBackupMs
                                lastBackupSummary = app.preferences.driveLastMemoryBackupSummary
                                isSyncBusy = false
                            }
                        }
                    ) {
                        Text(if (isSyncBusy) "Syncing..." else "Backup Database Now")
                    }
                }

                if (linkedFileUri.isNotBlank()) {
                    OutlinedButton(
                        enabled = !isSyncBusy,
                        onClick = {
                            scope.launch {
                                isSyncBusy = true
                                val res = app.folderMemorySyncManager.restoreFromLinkedFile(mergeOnly = mergeOnRestore)
                                syncIsError = res.isFailure
                                syncNotice = res.getOrElse { it.message ?: "Restore failed." }
                                isSyncBusy = false
                            }
                        }
                    ) {
                        Text(if (mergeOnRestore) "Merge from Linked File" else "Restore Linked File")
                    }
                }

                if (syncTreeUri.isNotBlank()) {
                    OutlinedButton(
                        enabled = !isSyncBusy,
                        onClick = {
                            scope.launch {
                                isSyncBusy = true
                                val res = app.folderMemorySyncManager.listFolderBackups()
                                res.onSuccess { list ->
                                    folderBackupsToPick = list
                                    if (list.isEmpty()) {
                                        syncIsError = false
                                        syncNotice = "No .db files found in selected sync folder yet."
                                    }
                                }.onFailure { err ->
                                    syncIsError = true
                                    syncNotice = err.message ?: "Could not read sync folder."
                                }
                                isSyncBusy = false
                            }
                        }
                    ) {
                        Text("Pick Snapshot from Folder")
                    }
                }

                OutlinedButton(
                    enabled = !isSyncBusy,
                    onClick = { pickRestoreFileLauncher.launch(arrayOf("*/*")) }
                ) {
                    Text(if (mergeOnRestore) "Merge .db from Drive/Device..." else "Restore .db from Drive/Device...")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Merge / Import Memories on Restore", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "When ON, merges incoming facts without erasing local-only rules. Turn OFF to replace completely.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = mergeOnRestore,
                    onCheckedChange = { mergeOnRestore = it }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Backup When New Memories Learned", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Uses WorkManager to automatically update your linked Google Drive file or Sync Folder whenever new facts are learned.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoBackupEnabled,
                    onCheckedChange = {
                        autoBackupEnabled = it
                        app.preferences.driveAutoBackupMemory = it
                    }
                )
            }

            if (!syncNotice.isNullOrBlank()) {
                Text(
                    text = syncNotice!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (syncIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    // Folder snapshot picker dialog
    val backupsList = folderBackupsToPick
    if (backupsList != null) {
        AlertDialog(
            onDismissRequest = { folderBackupsToPick = null },
            title = {
                Text(
                    text = if (mergeOnRestore) "Merge Snapshot from Folder" else "Restore Snapshot from Folder",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                if (backupsList.isEmpty()) {
                    Text("No .db backup files found in this folder.")
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(backupsList, key = { it.uri.toString() }) { entry ->
                            val stamp = remember(entry.lastModifiedMs) {
                                if (entry.lastModifiedMs > 0L) {
                                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(entry.lastModifiedMs))
                                } else ""
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "$stamp · ${entry.sizeBytes / 1024} KB · ${entry.folderLabel}/",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        folderBackupsToPick = null
                                        scope.launch {
                                            isSyncBusy = true
                                            val res = app.memoryRepository.importLocalDbFromUri(entry.uri, mergeOnly = mergeOnRestore)
                                            syncIsError = res.isFailure
                                            syncNotice = res.getOrElse { it.message ?: "Restore failed." }
                                            isSyncBusy = false
                                        }
                                    }
                                ) {
                                    Text(if (mergeOnRestore) "Merge Into Local DB" else "Replace Local DB")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { folderBackupsToPick = null }) { Text("Close") }
            }
        )
    }

    if (showMemoryManagerDialog) {
        MemoryManagerDialog(
            facts = facts,
            onAddFact = { cat, text ->
                scope.launch {
                    app.memoryRepository.upsertFact(
                        category = cat,
                        factText = text,
                        sourceContext = "Manual entry"
                    )
                }
            },
            onDeleteFact = { fact ->
                scope.launch {
                    app.memoryRepository.deleteFact(fact)
                }
            },
            onDismiss = { showMemoryManagerDialog = false }
        )
    }
}

@Composable
private fun MemoryManagerDialog(
    facts: List<MemoryFact>,
    onAddFact: (category: String, factText: String) -> Unit,
    onDeleteFact: (MemoryFact) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf(MemoryCategory.GENERAL_FACT) }
    var newFactText by remember { mutableStateOf("") }
    var filterQuery by remember { mutableStateOf("") }

    val visibleFacts = remember(facts, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) facts
        else facts.filter {
            it.factText.lowercase().contains(q) || it.category.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Learned AI Memories (${facts.size})",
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
                    MemoryCategory.ALL.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(MemoryCategory.label(cat)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = newFactText,
                    onValueChange = { newFactText = it },
                    label = { Text("Add a new preference, alias, or rule") },
                    placeholder = { Text("e.g. Mander is Amanda on Telegram") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = newFactText.trim().length >= 3,
                    onClick = {
                        onAddFact(selectedCategory, newFactText.trim())
                        newFactText = ""
                    }
                ) {
                    Text("Save Memory Fact")
                }

                HorizontalDivider()

                if (facts.size > 4) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        label = { Text("Filter memories...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (visibleFacts.isEmpty()) {
                    Text(
                        text = if (facts.isEmpty()) {
                            "No learned memories yet. Add one above or tell the assistant \"Remember that...\"."
                        } else {
                            "No memories match \"$filterQuery\"."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(visibleFacts, key = { it.id }) { fact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = MemoryCategory.label(fact.category),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = fact.factText,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                IconButton(onClick = { onDeleteFact(fact) }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete memory",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

package com.assistant.gemini.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.memory.MemoryCategory
import com.assistant.gemini.memory.MemoryFact
import com.assistant.gemini.sync.DriveBackupEntry
import com.assistant.gemini.sync.DriveMemorySyncManager
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated Settings Card for the Onboard AI Learning & Memory Database (`assistant_memory.db`)
 * and its separate Google Drive visible folder sync (`AssistantBackups/MemoryDatabase/`).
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
    var signedInEmail by remember {
        mutableStateOf(
            DriveMemorySyncManager.getSignedInEmail(context)
                ?: app.preferences.driveAccountEmail.takeIf { it.isNotBlank() }
        )
    }
    var driveSubfolder by remember { mutableStateOf(app.preferences.driveMemorySubfolder) }
    var driveAutoBackup by remember { mutableStateOf(app.preferences.driveAutoBackupMemory) }
    var lastBackupMs by remember { mutableStateOf(app.preferences.driveLastMemoryBackupMs) }
    var lastBackupSummary by remember { mutableStateOf(app.preferences.driveLastMemoryBackupSummary) }
    var mergeOnRestore by remember { mutableStateOf(true) }

    var isSyncBusy by remember { mutableStateOf(false) }
    var syncNotice by remember { mutableStateOf<String?>(null) }
    var syncIsError by remember { mutableStateOf(false) }

    var showMemoryManagerDialog by remember { mutableStateOf(false) }
    var showOAuthSetupBox by remember { mutableStateOf(false) }
    var driveBackupsList by remember { mutableStateOf<List<DriveBackupEntry>?>(null) }

    val deviceSubfolder = remember { DriveMemorySyncManager.defaultDeviceSubfolderName() }
    val appSha1 = remember { DriveMemorySyncManager.getAppSha1Fingerprint(context) }

    LaunchedEffect(Unit) {
        app.memoryRepository.refreshFacts()
    }

    @Suppress("DEPRECATION")
    val googleSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK || result.data != null) {
            try {
                val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                val account = task.getResult(ApiException::class.java)
                val email = account?.email
                if (!email.isNullOrBlank()) {
                    signedInEmail = email
                    app.preferences.driveAccountEmail = email
                    syncIsError = false
                    syncNotice = "Signed into Google Drive as $email."
                    AppLogger.info("DriveSync", "Signed into Google Drive: $email")
                } else {
                    syncIsError = true
                    syncNotice = "Google Sign-In did not return an account email."
                }
            } catch (e: ApiException) {
                syncIsError = true
                val detail = if (e.statusCode == 10) {
                    "Google Sign-In DEVELOPER_ERROR (code 10): Register package '${context.packageName}' and SHA-1 '$appSha1' in Google Cloud Console OAuth 2.0 Android Client ID (and enable Google Drive API). Expand 'OAuth Setup Info' below to copy SHA-1, or use Local .db Export/Import!"
                } else {
                    "Google Sign-In failed (code ${e.statusCode}): ${e.message ?: "Cancelled"}"
                }
                syncNotice = detail
                showOAuthSetupBox = e.statusCode == 10
                AppLogger.error("DriveSync", detail, e)
            }
        } else {
            syncIsError = false
            syncNotice = "Google Sign-In cancelled."
        }
    }

    // Local / SAF fallback export & import for `assistant_memory.db`
    val exportLocalDbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-sqlite3")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isSyncBusy = true
                val res = app.memoryRepository.exportLocalDbToUri(uri)
                syncIsError = res.isFailure
                syncNotice = res.getOrElse { it.message ?: "Export failed." }
                isSyncBusy = false
            }
        }
    }

    val importLocalDbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isSyncBusy = true
                val res = app.memoryRepository.importLocalDbFromUri(uri, mergeOnly = mergeOnRestore)
                syncIsError = res.isFailure
                syncNotice = res.getOrElse { it.message ?: "Import failed." }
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
                        "Prepends top learned facts to Gemma 4, Gemini Nano, Cloud Gemini, and OpenRouter.",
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

            // Google Drive Sync section (Visible AssistantBackups/MemoryDatabase/ hierarchy)
            Text(
                text = "Cloud Memory Sync (Visible Google Drive Folders)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            val activePathDisplay = buildString {
                append("${DriveMemorySyncManager.ROOT_FOLDER_NAME}/${DriveMemorySyncManager.MEMORY_FOLDER_NAME}/")
                val cleanSub = DriveMemorySyncManager.sanitizeSubfolderName(driveSubfolder)
                if (cleanSub.isNotEmpty()) append("$cleanSub/")
            }

            Text(
                text = if (!signedInEmail.isNullOrBlank()) {
                    "Google Account: $signedInEmail\nDrive Path: $activePathDisplay"
                } else {
                    "Not signed into Google Drive yet.\nTarget Path: $activePathDisplay"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (lastBackupMs > 0L) {
                val formatted = remember(lastBackupMs) {
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(lastBackupMs))
                }
                Text(
                    text = "Last Drive Backup: $formatted${if (lastBackupSummary.isNotBlank()) " · $lastBackupSummary" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Drive Subfolder Selection (Root / SharedMaster / Per-Device / Custom)
            Text("Drive Subfolder (Multi-Device Sharing)", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = driveSubfolder.isBlank(),
                    onClick = {
                        driveSubfolder = ""
                        app.preferences.driveMemorySubfolder = ""
                    },
                    label = { Text("Root (MemoryDatabase/)") }
                )
                FilterChip(
                    selected = driveSubfolder == DriveMemorySyncManager.SHARED_MASTER_SUBFOLDER,
                    onClick = {
                        driveSubfolder = DriveMemorySyncManager.SHARED_MASTER_SUBFOLDER
                        app.preferences.driveMemorySubfolder = DriveMemorySyncManager.SHARED_MASTER_SUBFOLDER
                    },
                    label = { Text("SharedMaster/") }
                )
                FilterChip(
                    selected = driveSubfolder == deviceSubfolder,
                    onClick = {
                        driveSubfolder = deviceSubfolder
                        app.preferences.driveMemorySubfolder = deviceSubfolder
                    },
                    label = { Text("$deviceSubfolder/") }
                )
            }

            OutlinedTextField(
                value = driveSubfolder,
                onValueChange = {
                    driveSubfolder = it
                    app.preferences.driveMemorySubfolder = it
                },
                label = { Text("Optional Subfolder Name (blank = MemoryDatabase root)") },
                placeholder = { Text("SharedMaster or Pixel_9_Pro_XL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Sign-In / Sign-Out & Backup / Restore Buttons
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (signedInEmail.isNullOrBlank()) {
                    Button(
                        enabled = !isSyncBusy,
                        onClick = {
                            val client = DriveMemorySyncManager.buildGoogleSignInClient(context)
                            googleSignInLauncher.launch(client.signInIntent)
                        }
                    ) {
                        Text("Sign In to Google Drive")
                    }
                } else {
                    Button(
                        enabled = !isSyncBusy,
                        onClick = {
                            val acct = signedInEmail ?: return@Button
                            scope.launch {
                                isSyncBusy = true
                                syncNotice = "Uploading assistant_memory.db to Drive..."
                                syncIsError = false
                                val mgr = DriveMemorySyncManager(context, acct, app.preferences, app.memoryRepository)
                                val res = mgr.backupDatabase(subfolder = driveSubfolder)
                                syncIsError = res.isFailure
                                syncNotice = res.getOrElse { it.message ?: "Drive backup failed." }
                                lastBackupMs = app.preferences.driveLastMemoryBackupMs
                                lastBackupSummary = app.preferences.driveLastMemoryBackupSummary
                                isSyncBusy = false
                            }
                        }
                    ) {
                        Text(if (isSyncBusy) "Syncing..." else "Backup Database Now")
                    }

                    OutlinedButton(
                        enabled = !isSyncBusy,
                        onClick = {
                            val acct = signedInEmail ?: return@OutlinedButton
                            scope.launch {
                                isSyncBusy = true
                                syncNotice = "Loading backups from $activePathDisplay..."
                                syncIsError = false
                                val mgr = DriveMemorySyncManager(context, acct, app.preferences, app.memoryRepository)
                                val res = mgr.listBackups(subfolder = driveSubfolder)
                                res.onSuccess { list ->
                                    driveBackupsList = list
                                    if (list.isEmpty()) {
                                        syncNotice = "No .db backup files found in $activePathDisplay yet."
                                    } else {
                                        syncNotice = null
                                    }
                                }.onFailure { err ->
                                    syncIsError = true
                                    syncNotice = err.message ?: "Failed to list Drive backups."
                                }
                                isSyncBusy = false
                            }
                        }
                    ) {
                        Text("Restore from Google Drive")
                    }

                    OutlinedButton(
                        enabled = !isSyncBusy,
                        onClick = {
                            val client = DriveMemorySyncManager.buildGoogleSignInClient(context)
                            client.signOut()
                            signedInEmail = null
                            app.preferences.driveAccountEmail = ""
                            syncIsError = false
                            syncNotice = "Signed out of Google Drive."
                        }
                    ) {
                        Text("Sign Out")
                    }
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
                        "When ON, merges Drive/.db facts into this device without erasing local-only rules. Turn OFF to replace completely.",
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
                    Text("Auto-Backup to Drive When Learned", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Uses WorkManager with network constraint to sync assistant_memory.db automatically whenever a new fact is learned.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = driveAutoBackup,
                    onCheckedChange = {
                        driveAutoBackup = it
                        app.preferences.driveAutoBackupMemory = it
                    }
                )
            }

            // Local SAF fallback for assistant_memory.db (works with Local / Drive App / Nextcloud / MEGA with zero OAuth setup)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    enabled = !isSyncBusy,
                    onClick = { exportLocalDbLauncher.launch("assistant_memory.db") }
                ) {
                    Text("Export .db File (Local/Drive/MEGA)")
                }
                OutlinedButton(
                    enabled = !isSyncBusy,
                    onClick = { importLocalDbLauncher.launch(arrayOf("*/*")) }
                ) {
                    Text(if (mergeOnRestore) "Merge Local .db File" else "Restore Local .db File")
                }
                TextButton(onClick = { showOAuthSetupBox = !showOAuthSetupBox }) {
                    Text(if (showOAuthSetupBox) "Hide OAuth Setup" else "OAuth Setup Info")
                }
            }

            if (showOAuthSetupBox) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Google Cloud Console OAuth 2.0 Setup (for Direct Drive API)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "1. Enable 'Google Drive API' in your Google Cloud project.\n2. Create an Android OAuth 2.0 Client ID with:\n   • Package: ${context.packageName}\n   • SHA-1: $appSha1",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    OutlinedButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("APK SHA-1", appSha1))
                        syncIsError = false
                        syncNotice = "Copied SHA-1 fingerprint to clipboard!"
                    }) {
                        Text("Copy SHA-1 Fingerprint")
                    }
                }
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

    // Drive backup file picker dialog
    val backupsToPick = driveBackupsList
    if (backupsToPick != null) {
        AlertDialog(
            onDismissRequest = { driveBackupsList = null },
            title = {
                Text(
                    text = if (mergeOnRestore) "Merge Memory from Google Drive" else "Restore Memory from Google Drive",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                if (backupsToPick.isEmpty()) {
                    Text("No .db files found in this Drive folder.")
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(backupsToPick, key = { it.id }) { entry ->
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
                                    text = "${entry.modifiedTime} · ${entry.sizeBytes / 1024} KB · ${entry.folderPath}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        val acct = signedInEmail ?: return@Button
                                        driveBackupsList = null
                                        scope.launch {
                                            isSyncBusy = true
                                            syncIsError = false
                                            syncNotice = "Downloading ${entry.name}..."
                                            val mgr = DriveMemorySyncManager(context, acct, app.preferences, app.memoryRepository)
                                            val res = mgr.restoreDatabase(entry.id, mergeOnly = mergeOnRestore)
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
                TextButton(onClick = { driveBackupsList = null }) { Text("Close") }
            }
        )
    }

    // View / Edit Learned Memories dialog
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

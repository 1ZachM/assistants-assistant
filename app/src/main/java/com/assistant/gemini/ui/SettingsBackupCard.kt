package com.assistant.gemini.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.backup.SettingsBackupManager
import com.assistant.gemini.sync.DriveMemorySyncManager
import kotlinx.coroutines.launch

/**
 * Settings & App Configuration Backup / Restore Card (SEPARATE from AI Learning Memory DB).
 * Supports Local Storage, Google Drive, Nextcloud, MEGA, OneDrive (via Android SAF),
 * persistent SAF folder, direct Nextcloud / WebDAV sync, and optional AES-256-GCM encryption.
 */
@Composable
fun SettingsBackupAndRestoreCard(
    app: AssistantApp,
    onOpenHelpTopic: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var includeSecrets by remember { mutableStateOf(app.preferences.settingsBackupIncludeSecrets) }
    var passphrase by remember { mutableStateOf("") }
    var savedFolderUri by remember { mutableStateOf(app.preferences.settingsBackupSafTreeUri) }

    var showWebDavSection by remember { mutableStateOf(app.preferences.webDavUrl.isNotBlank()) }
    var webDavUrl by remember { mutableStateOf(app.preferences.webDavUrl) }
    var webDavUser by remember { mutableStateOf(app.preferences.webDavUsername) }
    var webDavPass by remember { mutableStateOf(app.preferences.webDavPassword) }
    var webDavFolder by remember { mutableStateOf(app.preferences.webDavFolderPath) }

    var isBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf(app.preferences.lastSettingsBackupSummary.ifBlank { null }) }
    var isError by remember { mutableStateOf(false) }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = app.settingsBackupManager.exportToUri(
                    uri = uri,
                    includeSecrets = includeSecrets,
                    passphrase = passphrase
                )
                isError = res.isFailure
                statusMessage = res.getOrElse { it.message ?: "Export failed." }
                isBusy = false
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val res = app.settingsBackupManager.importFromUri(
                    uri = uri,
                    passphrase = passphrase
                )
                isError = res.isFailure
                statusMessage = res.getOrElse { it.message ?: "Restore failed." }
                isBusy = false
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            savedFolderUri = treeUri.toString()
            app.preferences.settingsBackupSafTreeUri = treeUri.toString()
            isError = false
            statusMessage = "Saved default backup folder. Tap 'Quick Save to Folder' anytime."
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
                        text = "Settings Backup & Restore",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_SETTINGS_BACKUP,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
            }

            Text(
                text = "Save or restore all app settings, themes, triggers, TTS voice, and per-app rules to Local Storage, Google Drive, Nextcloud, MEGA, or any Android storage provider. (Separate from the AI Learning Memory database.)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Include API Keys & Telegram Hash", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Off by default for safety. If enabled, enter an encryption passphrase below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = includeSecrets,
                    onCheckedChange = {
                        includeSecrets = it
                        app.preferences.settingsBackupIncludeSecrets = it
                    }
                )
            }

            SecretTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = "Optional AES-256 Passphrase (encrypt / decrypt)",
                modifier = Modifier.fillMaxWidth()
            )

            Text("Local, Google Drive, Nextcloud & MEGA Picker", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        val fileName = SettingsBackupManager.defaultBackupFileName(encrypted = passphrase.isNotBlank())
                        exportFileLauncher.launch(fileName)
                    }
                ) {
                    Text("Export Backup...")
                }

                OutlinedButton(
                    enabled = !isBusy,
                    onClick = { importFileLauncher.launch(arrayOf("*/*")) }
                ) {
                    Text("Restore Backup...")
                }

                OutlinedButton(
                    enabled = !isBusy,
                    onClick = { folderPickerLauncher.launch(null) }
                ) {
                    Text(if (savedFolderUri.isBlank()) "Pick Default Folder" else "Change Folder")
                }

                if (savedFolderUri.isNotBlank()) {
                    Button(
                        enabled = !isBusy,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                val res = app.settingsBackupManager.quickBackupToSavedFolder(
                                    includeSecrets = includeSecrets,
                                    passphrase = passphrase
                                )
                                isError = res.isFailure
                                statusMessage = res.getOrElse { it.message ?: "Quick save failed." }
                                isBusy = false
                            }
                        }
                    ) {
                        Text("Quick Save to Folder")
                    }
                }
            }

            val driveAccount = DriveMemorySyncManager.getSignedInEmail(context)
                ?: app.preferences.driveAccountEmail.takeIf { it.isNotBlank() }
            if (!driveAccount.isNullOrBlank()) {
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val res = app.settingsBackupManager.uploadToGoogleDrive(
                                accountEmail = driveAccount,
                                includeSecrets = includeSecrets,
                                passphrase = passphrase
                            )
                            isError = res.isFailure
                            statusMessage = res.getOrElse { it.message ?: "Drive upload failed." }
                            isBusy = false
                        }
                    }
                ) {
                    Text("Upload Settings to Google Drive (SettingsBackups/)")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Direct Nextcloud / WebDAV Sync", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = showWebDavSection,
                    onCheckedChange = { showWebDavSection = it }
                )
            }

            if (showWebDavSection) {
                OutlinedTextField(
                    value = webDavUrl,
                    onValueChange = {
                        webDavUrl = it
                        app.preferences.webDavUrl = it
                    },
                    label = { Text("Nextcloud / WebDAV Base URL") },
                    placeholder = { Text("https://cloud.example.com/remote.php/dav/files/user") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = webDavUser,
                    onValueChange = {
                        webDavUser = it
                        app.preferences.webDavUsername = it
                    },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SecretTextField(
                    value = webDavPass,
                    onValueChange = {
                        webDavPass = it
                        app.preferences.webDavPassword = it
                    },
                    label = "App Password / WebDAV Password",
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = webDavFolder,
                    onValueChange = {
                        webDavFolder = it
                        app.preferences.webDavFolderPath = it
                    },
                    label = { Text("Remote Folder Path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !isBusy,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                val res = app.settingsBackupManager.uploadToNextcloudWebDav(
                                    includeSecrets = includeSecrets,
                                    passphrase = passphrase
                                )
                                isError = res.isFailure
                                statusMessage = res.getOrElse { it.message ?: "WebDAV upload failed." }
                                isBusy = false
                            }
                        }
                    ) {
                        Text(if (isBusy) "Syncing..." else "Upload to Nextcloud/WebDAV")
                    }

                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                val res = app.settingsBackupManager.downloadFromNextcloudWebDav(
                                    passphrase = passphrase
                                )
                                isError = res.isFailure
                                statusMessage = res.getOrElse { it.message ?: "WebDAV restore failed." }
                                isBusy = false
                            }
                        }
                    ) {
                        Text("Restore from Nextcloud/WebDAV")
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

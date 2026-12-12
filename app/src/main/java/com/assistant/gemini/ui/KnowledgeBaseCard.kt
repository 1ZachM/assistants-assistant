package com.assistant.gemini.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import com.assistant.gemini.memory.KnowledgeDoc
import com.assistant.gemini.sync.FolderMemorySyncManager
import kotlinx.coroutines.launch

/**
 * Settings card for the user-controlled **`Knowledge/`** subfolder & AI Capability Injection.
 *
 * Lets the user directly control what the AI knows about its own app abilities (seeing screens,
 * controlling apps, Porter, Tasker, OsmAnd Favorites, custom workflows) via editable `.md`/`.txt`
 * files synced in a dedicated `Knowledge/` subfolder and optionally injected into `assistant_memory.db`.
 */
@Composable
fun ControlledKnowledgeBaseCard(
    app: AssistantApp,
    onOpenHelpTopic: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val docs by app.knowledgeBaseManager.docs.collectAsState()

    var injectKnowledge by remember { mutableStateOf(app.preferences.knowledgePromptInjectionEnabled) }
    var folderDesc by remember { mutableStateOf(app.knowledgeBaseManager.activeSyncFolderDescription()) }
    var isBusy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    var editingDoc by remember { mutableStateOf<KnowledgeDoc?>(null) }
    var showNewDocDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        app.knowledgeBaseManager.ensureDefaultGuidesSeeded()
        folderDesc = app.knowledgeBaseManager.activeSyncFolderDescription()
    }

    val pickKnowledgeFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            }
            val label = app.folderMemorySyncManager.resolveDisplayName(treeUri)
            app.preferences.knowledgeFolderTreeUri = treeUri.toString()
            app.preferences.knowledgeFolderTreeLabel = label
            folderDesc = app.knowledgeBaseManager.activeSyncFolderDescription()
            isError = false
            notice = "Linked Knowledge/ folder '$label'. Tap 'Sync Knowledge/ Subfolder' to pull & push docs!"
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Capabilities & Knowledge/ Folder",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfoIconButton(
                        topicId = HelpContent.TOPIC_AI_MEMORY_DRIVE,
                        onOpenHelpTopic = onOpenHelpTopic
                    )
                }
                Text(
                    text = "${docs.count { it.enabled }}/${docs.size} Active",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Text(
                text = "Directly control what your AI knows about its own phone capabilities (reading/controlling apps, OsmAnd Favorites, Porter, Tasker) and custom playbooks using plain .md / .txt files in a dedicated Knowledge/ subfolder.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Inject Knowledge/ & Live Capabilities", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Automatically informs every cloud & offline model of live app abilities and enabled Knowledge/ docs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = injectKnowledge,
                    onCheckedChange = {
                        injectKnowledge = it
                        app.preferences.knowledgePromptInjectionEnabled = it
                    }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Controlled Knowledge/ Sync Location",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = folderDesc,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val res = app.knowledgeBaseManager.syncWithSafFolder()
                            isError = res.isFailure
                            notice = res.getOrElse { it.message ?: "Knowledge folder sync failed." }
                            folderDesc = app.knowledgeBaseManager.activeSyncFolderDescription()
                            isBusy = false
                        }
                    }
                ) {
                    Text(if (isBusy) "Syncing..." else "Sync Knowledge/ Folder")
                }
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = { pickKnowledgeFolderLauncher.launch(null) }
                ) {
                    Text("Choose Knowledge Folder")
                }
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val res = app.knowledgeBaseManager.syncKnowledgeIntoMemoryDb(app.memoryRepository)
                            isError = res.isFailure
                            notice = res.getOrElse { it.message ?: "DB injection failed." }
                            isBusy = false
                        }
                    }
                ) {
                    Text("Inject into Memory DB")
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = { showNewDocDialog = true }) {
                    Text("+ New Knowledge Doc")
                }
                OutlinedButton(
                    onClick = {
                        app.knowledgeBaseManager.ensureDefaultGuidesSeeded(forceResetDefaults = true)
                        isError = false
                        notice = "Restored default capability & screen-control guides."
                    }
                ) {
                    Text("Reset Default Guides")
                }
            }

            if (!notice.isNullOrBlank()) {
                Text(
                    text = notice!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            Text(
                text = "Knowledge/ Documents (tap to view or edit):",
                style = MaterialTheme.typography.labelLarge
            )

            docs.forEach { doc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .clickable { editingDoc = doc }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = doc.enabled,
                        onCheckedChange = { checked ->
                            app.knowledgeBaseManager.setDocEnabled(doc.fileName, checked)
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(doc.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = "${doc.fileName} · ${FolderMemorySyncManager.formatSizeBytes(doc.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            app.knowledgeBaseManager.deleteDoc(doc.fileName)
                            notice = "Deleted ${doc.fileName}."
                        }
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete knowledge doc")
                    }
                }
            }
        }
    }

    if (showNewDocDialog) {
        EditKnowledgeDocDialog(
            initialFileName = "",
            initialContent = "# Custom AI Guide\n- ",
            isNew = true,
            onDismiss = { showNewDocDialog = false },
            onSave = { fileName, content ->
                app.knowledgeBaseManager.saveDoc(fileName, content)
                isError = false
                notice = "Saved knowledge doc '$fileName'."
                showNewDocDialog = false
            }
        )
    }

    editingDoc?.let { doc ->
        EditKnowledgeDocDialog(
            initialFileName = doc.fileName,
            initialContent = doc.content,
            isNew = false,
            onDismiss = { editingDoc = null },
            onSave = { fileName, content ->
                app.knowledgeBaseManager.saveDoc(fileName, content)
                isError = false
                notice = "Updated '$fileName'."
                editingDoc = null
            }
        )
    }
}

@Composable
private fun EditKnowledgeDocDialog(
    initialFileName: String,
    initialContent: String,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var fileName by remember { mutableStateOf(initialFileName) }
    var content by remember { mutableStateOf(initialContent) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New Knowledge/ Document" else "Edit ${initialFileName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isNew) {
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("File Name (e.g. my_apps_guide.md)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Knowledge Content (Markdown / Bullet points)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 320.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = if (isNew) fileName.ifBlank { "custom_guide.md" } else initialFileName
                    if (content.isNotBlank()) {
                        onSave(finalName, content)
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

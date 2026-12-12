package com.assistant.gemini.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.BuildConfig
import com.assistant.gemini.ai.AiProvider
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.diagnostics.BugReportBuilder
import com.assistant.gemini.diagnostics.DiagnosticsSnapshot
import com.assistant.gemini.diagnostics.LogEntry
import com.assistant.gemini.diagnostics.LogLevel
import com.assistant.gemini.porter.PorterUiState
import com.assistant.gemini.telegram.TdAuthUiState
import java.util.Locale

private enum class LogFilter(val label: String) {
    ERRORS("Errors"),
    WARNINGS("Warn+"),
    ALL("All")
}

@Composable
fun DiagnosticsAndBugReportCard(
    app: AssistantApp,
    tdAuthState: TdAuthUiState,
    isAccessibilityConnected: Boolean,
    wakeWordRunning: Boolean,
    porterState: PorterUiState
) {
    val context = LocalContext.current
    val entries by AppLogger.entries.collectAsState()
    val errorCount by AppLogger.errorCount.collectAsState()

    var bugTitle by remember { mutableStateOf("") }
    var bugDescription by remember { mutableStateOf("") }
    var logFilter by remember { mutableStateOf(if (errorCount > 0) LogFilter.ERRORS else LogFilter.ALL) }
    var showLogs by remember { mutableStateOf(false) }
    var expandedLogId by remember { mutableStateOf<String?>(null) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    fun buildCurrentSnapshot(): DiagnosticsSnapshot {
        val prefs = app.preferences
        val model = when (prefs.aiProvider) {
            AiProvider.GEMINI -> prefs.geminiModel
            AiProvider.OPENAI -> prefs.openAiModel
            AiProvider.XAI -> prefs.xaiModel
            AiProvider.ANTHROPIC -> prefs.anthropicModel
            AiProvider.OPENROUTER -> prefs.openRouterModel
            AiProvider.DEEPSEEK -> prefs.deepSeekModel
            AiProvider.PERPLEXITY -> prefs.perplexityModel
            AiProvider.MISTRAL -> prefs.mistralModel
            AiProvider.CUSTOM_OPENAI -> prefs.customOpenAiModel
            AiProvider.GEMINI_NANO -> app.geminiNanoClient.uiState.value.baseModelName.ifBlank { "gemini-nano-aicore" }
            AiProvider.LOCAL_OFFLINE -> app.offlineModelManager.getSelectedModelDisplayName()
        }
        val convSummary = if (prefs.conversationModeEnabled && prefs.conversationFollowUpTimeoutSec != 0) {
            "On (${com.assistant.gemini.data.AppPreferences.formatFollowUpTimeout(prefs.conversationFollowUpTimeoutSec)})"
        } else {
            "Off"
        }
        val ttsSummary = String.format(
            Locale.US,
            "rate=%.2fx, pitch=%.2fx, voice=%s",
            prefs.ttsSpeechRate,
            prefs.ttsPitch,
            prefs.ttsVoiceName.ifBlank { "default" }
        )
        val tdStatus = when (tdAuthState) {
            is TdAuthUiState.Ready -> "Ready"
            is TdAuthUiState.WaitPhoneNumber -> "WaitPhone"
            is TdAuthUiState.WaitCode -> "WaitCode"
            is TdAuthUiState.WaitPassword -> "Wait2FA"
            is TdAuthUiState.Starting -> "Starting"
            else -> "Offline"
        }
        val taskerStatus = when {
            !app.taskerController.isInstalled() -> "Not Installed"
            app.taskerController.hasRunTasksPermission() -> "Installed (Perm OK)"
            else -> "Installed (No Perm)"
        }
        return DiagnosticsSnapshot(
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            aiProvider = prefs.aiProvider.name,
            aiModel = model,
            buttonTrigger = prefs.buttonTriggerType.label,
            wakeWordEnabled = prefs.wakeWordEnabled,
            wakeWordRunning = wakeWordRunning,
            conversationModeSummary = convSummary,
            ttsSummary = ttsSummary,
            accessibilityConnected = isAccessibilityConnected,
            tdLibStatus = tdStatus,
            taskerStatus = taskerStatus,
            porterStatus = "${porterState.backendLabel}: ${porterState.statusLabel}"
        )
    }

    fun buildReportText(): String = BugReportBuilder.buildMarkdownReport(
        snapshot = buildCurrentSnapshot(),
        logs = entries,
        userDescription = bugDescription
    )

    val filteredLogs = remember(entries, logFilter) {
        entries.filter { entry ->
            when (logFilter) {
                LogFilter.ERRORS -> entry.level == LogLevel.ERROR || entry.level == LogLevel.CRASH
                LogFilter.WARNINGS -> entry.level != LogLevel.INFO
                LogFilter.ALL -> true
            }
        }.asReversed().take(50)
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Error Log & Bug Report",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (errorCount == 0) "0 errors (${entries.size} logs)" else "$errorCount error(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (errorCount == 0) Color(0xFF34D399) else Color(0xFFF87171),
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "Captures speech, AI, Tasker, Porter, and crash diagnostics locally (API keys & tokens are automatically redacted).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = bugTitle,
                onValueChange = { bugTitle = it },
                label = { Text("Bug Title (optional)") },
                placeholder = { Text("e.g. Mic busy while wake word is running") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = bugDescription,
                onValueChange = { bugDescription = it },
                label = { Text("What happened / steps to reproduce") },
                placeholder = { Text("Describe what you did and what went wrong...") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val report = buildReportText()
                        copyToClipboard(context, "Assistant's Assistant Bug Report", report)
                        val title = bugTitle.ifBlank {
                            val latestErr = entries.lastOrNull {
                                it.level == LogLevel.ERROR || it.level == LogLevel.CRASH
                            }
                            if (latestErr != null) {
                                "[Bug] ${latestErr.tag}: ${latestErr.message.take(60)}"
                            } else {
                                "[Bug] v${BuildConfig.VERSION_NAME} issue report"
                            }
                        }
                        val issueUrl = BugReportBuilder.buildGitHubIssueUrl(
                            githubRepo = app.preferences.githubRepo,
                            title = title,
                            markdownBody = report
                        )
                        openUrl(context, issueUrl)
                        statusFeedback = "Opened GitHub Issue form (full report also copied to clipboard)."
                    }
                ) {
                    Text("Report on GitHub")
                }

                OutlinedButton(
                    onClick = {
                        copyToClipboard(context, "Assistant's Assistant Bug Report", buildReportText())
                        statusFeedback = "Sanitized bug report copied to clipboard."
                    }
                ) {
                    Text("Copy Report")
                }

                OutlinedButton(
                    onClick = {
                        shareTextReport(context, buildReportText())
                    }
                ) {
                    Text("Share")
                }

                TextButton(
                    onClick = {
                        AppLogger.clear()
                        statusFeedback = "Error log cleared."
                    }
                ) {
                    Text("Clear Logs")
                }
            }

            if (!statusFeedback.isNullOrBlank()) {
                Text(
                    text = statusFeedback!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.background)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Built-In Log Viewer (${entries.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = { showLogs = !showLogs }) {
                    Text(if (showLogs) "Hide Logs" else "Show Logs")
                }
            }

            if (showLogs) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LogFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = logFilter == filter,
                            onClick = { logFilter = filter },
                            label = { Text(filter.label) }
                        )
                    }
                }

                if (filteredLogs.isEmpty()) {
                    Text(
                        text = "No matching log entries.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filteredLogs.forEach { entry ->
                            LogEntryRow(
                                entry = entry,
                                expanded = expandedLogId == entry.id,
                                onToggle = {
                                    expandedLogId = if (expandedLogId == entry.id) null else entry.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogEntryRow(
    entry: LogEntry,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val badgeColor = when (entry.level) {
        LogLevel.CRASH -> Color(0xFFEF4444)
        LogLevel.ERROR -> Color(0xFFF87171)
        LogLevel.WARN -> Color(0xFFFBBF24)
        LogLevel.INFO -> Color(0xFF60A5FA)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.background)
            .clickable(enabled = !entry.details.isNullOrBlank(), onClick = onToggle)
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "[${entry.level}] ${entry.tag}",
                style = MaterialTheme.typography.labelSmall,
                color = badgeColor,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = entry.timestamp.substringAfter(" "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = entry.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!entry.details.isNullOrBlank()) {
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = entry.details,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "Tap to view details / stack trace",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

private fun shareTextReport(context: Context, text: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Assistant's Assistant v${BuildConfig.VERSION_NAME} Bug Report")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, "Share Bug Report").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}

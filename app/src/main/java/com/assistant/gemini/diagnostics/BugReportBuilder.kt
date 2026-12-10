package com.assistant.gemini.diagnostics

import java.net.URLEncoder

data class DiagnosticsSnapshot(
    val appVersion: String,
    val versionCode: Int,
    val androidVersion: String,
    val deviceModel: String,
    val aiProvider: String,
    val aiModel: String,
    val buttonTrigger: String,
    val wakeWordEnabled: Boolean,
    val wakeWordRunning: Boolean,
    val conversationModeSummary: String,
    val ttsSummary: String,
    val accessibilityConnected: Boolean,
    val tdLibStatus: String,
    val taskerStatus: String,
    val porterStatus: String
)

/**
 * Pure Markdown bug report and pre-filled GitHub Issue URL builder.
 */
object BugReportBuilder {

    fun buildMarkdownReport(
        snapshot: DiagnosticsSnapshot,
        logs: List<LogEntry>,
        userDescription: String = ""
    ): String {
        val errorLogs = logs.filter { it.level == LogLevel.ERROR || it.level == LogLevel.CRASH }
            .takeLast(15)
        val recentLogs = logs.takeLast(25)

        val raw = buildString {
            appendLine("## Bug Description")
            appendLine(userDescription.trim().ifEmpty { "_Describe what happened and how to reproduce it._" })
            appendLine()
            appendLine("## Environment & Configuration")
            appendLine("- **App Version:** v${snapshot.appVersion} (code ${snapshot.versionCode})")
            appendLine("- **Android:** ${snapshot.androidVersion} (${snapshot.deviceModel})")
            appendLine("- **AI Backend:** ${snapshot.aiProvider} (`${snapshot.aiModel}`)")
            appendLine("- **Button Trigger:** ${snapshot.buttonTrigger}")
            appendLine("- **Wake Word:** enabled=${snapshot.wakeWordEnabled}, running=${snapshot.wakeWordRunning}")
            appendLine("- **Conversation Timing:** ${snapshot.conversationModeSummary}")
            appendLine("- **TTS Settings:** ${snapshot.ttsSummary}")
            appendLine("- **Accessibility:** ${if (snapshot.accessibilityConnected) "Connected" else "Disabled"}")
            appendLine("- **TDLib:** ${snapshot.tdLibStatus}")
            appendLine("- **Tasker:** ${snapshot.taskerStatus}")
            appendLine("- **Porter / Shizuku:** ${snapshot.porterStatus}")
            appendLine()

            if (errorLogs.isNotEmpty()) {
                appendLine("## Recent Errors (${errorLogs.size})")
                appendLine("```")
                errorLogs.forEach { entry ->
                    appendLine("[${entry.timestamp}] [${entry.level}] [${entry.tag}] ${entry.message}")
                    if (!entry.details.isNullOrBlank()) {
                        appendLine(entry.details.lines().take(6).joinToString("\n"))
                    }
                }
                appendLine("```")
                appendLine()
            }

            appendLine("## Recent Activity Log (last ${recentLogs.size})")
            appendLine("```")
            if (recentLogs.isEmpty()) {
                appendLine("(No log entries recorded yet)")
            } else {
                recentLogs.forEach { entry ->
                    appendLine("[${entry.timestamp}] [${entry.level}] [${entry.tag}] ${entry.message}")
                }
            }
            appendLine("```")
        }

        return SecretRedactor.redact(raw)
    }

    fun buildGitHubIssueUrl(
        githubRepo: String,
        title: String,
        markdownBody: String
    ): String {
        val cleanedRepo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
            .ifBlank { "1ZachM/assistants-assistant" }
        val safeTitle = title.trim().ifBlank { "Bug report" }.take(120)
        // Keep URL length comfortable for Android browsers (~3500 chars body)
        val safeBody = if (markdownBody.length > 3200) {
            markdownBody.take(3200) + "\n\n_(Truncated for URL length — paste full report from clipboard if needed.)_"
        } else {
            markdownBody
        }
        val encodedTitle = URLEncoder.encode(safeTitle, "UTF-8")
        val encodedBody = URLEncoder.encode(safeBody, "UTF-8")
        return "https://github.com/$cleanedRepo/issues/new?labels=bug&title=$encodedTitle&body=$encodedBody"
    }
}

package com.assistant.gemini.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BugReportBuilderTest {

    @Test
    fun redactsApiKeysAndBearerTokens() {
        val raw = "Failed with AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz12345 and sk-or-v1-abcdef1234567890abcdef and Bearer tok_1234567890abcdef"
        val scrubbed = SecretRedactor.redact(raw)

        assertFalse(scrubbed.contains("AIzaSy"))
        assertFalse(scrubbed.contains("sk-or-v1-"))
        assertFalse(scrubbed.contains("tok_1234567890abcdef"))
        assertTrue(scrubbed.contains("[REDACTED_GEMINI_KEY]"))
        assertTrue(scrubbed.contains("[REDACTED_OPENROUTER_KEY]"))
        assertTrue(scrubbed.contains("[REDACTED_TOKEN]"))
    }

    @Test
    fun buildsSanitizedMarkdownReportAndGitHubIssueUrl() {
        val snapshot = DiagnosticsSnapshot(
            appVersion = "1.2.0",
            versionCode = 3,
            androidVersion = "Android 15 (API 35)",
            deviceModel = "Google Pixel",
            aiProvider = "GEMINI",
            aiModel = "gemini-3.5-flash-lite",
            buttonTrigger = "Double-tap Vol Up",
            wakeWordEnabled = true,
            wakeWordRunning = true,
            conversationModeSummary = "On (8s)",
            ttsSummary = "rate=1.10x, pitch=1.00x, voice=default",
            accessibilityConnected = true,
            tdLibStatus = "Ready",
            taskerStatus = "Installed (Perm OK)",
            porterStatus = "Porter: Ready (ADB Shell UID 2000)"
        )
        val logs = listOf(
            LogEntry(
                timestamp = "2026-12-10 05:55:00",
                level = LogLevel.ERROR,
                tag = "Speech",
                message = "Speech recognizer is busy (key AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz12345)"
            )
        )

        val report = BugReportBuilder.buildMarkdownReport(
            snapshot = snapshot,
            logs = logs,
            userDescription = "Mic failed while wake word was active"
        )

        assertTrue(report.contains("Mic failed while wake word was active"))
        assertTrue(report.contains("v1.2.0"))
        assertTrue(report.contains("Recent Errors (1)"))
        assertFalse(report.contains("AIzaSyAbCdEf"))

        val issueUrl = BugReportBuilder.buildGitHubIssueUrl(
            githubRepo = "1ZachM/assistants-assistant",
            title = "[Bug] Speech busy",
            markdownBody = report
        )
        assertTrue(issueUrl.startsWith("https://github.com/1ZachM/assistants-assistant/issues/new?labels=bug&title="))
    }
}

package com.assistant.gemini.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String?
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val currentVersion: String, val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

class UpdateChecker(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun checkLatestRelease(
        githubRepo: String,
        currentVersion: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanedRepo = githubRepo.trim().removePrefix("https://github.com/").trim('/')
        if (!cleanedRepo.contains("/")) {
            return@withContext UpdateCheckResult.Error(
                "Enter a GitHub repository in 'owner/repo' format (e.g. 1ZachM/assistants-assistant)."
            )
        }

        val url = "https://api.github.com/repos/$cleanedRepo/releases/latest"
        val request = Request.Builder()
            .url(url)
            .addHeader("Accept", "application/vnd.github+json")
            .addHeader("User-Agent", "AssistantsAssistant/$currentVersion")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 404) {
                    return@withContext UpdateCheckResult.Error(
                        "No published GitHub releases found yet for $cleanedRepo (or repository is private)."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error(
                        "GitHub update check failed (HTTP ${response.code})."
                    )
                }
                val release = parseReleaseJson(body)
                    ?: return@withContext UpdateCheckResult.Error("Could not parse GitHub release response.")

                if (isNewerVersion(release.tagName, currentVersion)) {
                    UpdateCheckResult.UpdateAvailable(currentVersion, release)
                } else {
                    UpdateCheckResult.UpToDate(currentVersion, release.tagName.removePrefix("v"))
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("Update check failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun parseReleaseJson(body: String): ReleaseInfo? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tag.isEmpty()) return null

        val name = root["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { tag }
        val notes = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        val apkUrl = root["assets"]?.jsonArray
            ?.map { it.jsonObject }
            ?.firstOrNull { asset ->
                val assetName = asset["name"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                assetName.endsWith(".apk")
            }
            ?.get("browser_download_url")
            ?.jsonPrimitive
            ?.contentOrNull

        ReleaseInfo(
            tagName = tag,
            title = name,
            releaseNotes = notes,
            releasePageUrl = htmlUrl,
            apkDownloadUrl = apkUrl
        )
    }.getOrNull()

    companion object {
        fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
            val latestParts = parseSemver(latestTag)
            val currentParts = parseSemver(currentVersion)
            val maxLen = maxOf(latestParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l != c) return l > c
            }
            return false
        }

        private fun parseSemver(raw: String): List<Int> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
            return cleaned.split(".").map { it.toIntOrNull() ?: 0 }
        }
    }
}

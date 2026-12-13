package com.assistant.gemini.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class ApkUpdateDownloadState {
    data object Idle : ApkUpdateDownloadState()
    data class Downloading(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ApkUpdateDownloadState() {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(val tagName: String, val apkFile: File) : ApkUpdateDownloadState()
    data class Error(val message: String) : ApkUpdateDownloadState()
}

/**
 * In-app self-updater that downloads the signed GitHub Release APK directly inside the app and
 * launches Android's native PackageInstaller in-place update prompt via `FileProvider` +
 * `REQUEST_INSTALL_PACKAGES` (so users never have to hunt in Chrome Downloads or Files!).
 */
class ApkUpdateInstaller(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val _state = MutableStateFlow<ApkUpdateDownloadState>(ApkUpdateDownloadState.Idle)
    val state: StateFlow<ApkUpdateDownloadState> = _state.asStateFlow()

    fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallUnknownAppsSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
            }
        }
    }

    suspend fun downloadAndInstall(tagName: String, apkUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean previous cached APKs so cache stays small
            updatesDir.listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".apk") || old.name.endsWith(".part")) {
                    old.delete()
                }
            }

            val safeTag = tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val finalApk = File(updatesDir, "assistants-assistant-$safeTag.apk")
            val partFile = File(updatesDir, "assistants-assistant-$safeTag.apk.part")

            _state.value = ApkUpdateDownloadState.Downloading(tagName, 0L, -1L)
            AppLogger.info("Updater", "Downloading in-app update $tagName from $apkUrl")

            val req = Request.Builder()
                .url(apkUrl)
                .addHeader("User-Agent", "AssistantsAssistant-Updater")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("APK download failed (HTTP ${resp.code}).")
                }
                val body = resp.body ?: throw IllegalStateException("Empty APK response body.")
                val total = body.contentLength()
                var downloaded = 0L
                var lastEmitMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs > 180L || (total > 0 && downloaded >= total)) {
                                lastEmitMs = now
                                _state.value = ApkUpdateDownloadState.Downloading(tagName, downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
            }

            require(partFile.exists() && partFile.length() > 1_000_000L) {
                "Downloaded APK file appears incomplete (${partFile.length()} bytes)."
            }
            if (finalApk.exists()) finalApk.delete()
            require(partFile.renameTo(finalApk)) { "Could not finalize downloaded APK file." }

            _state.value = ApkUpdateDownloadState.ReadyToInstall(tagName, finalApk)
            AppLogger.info("Updater", "Downloaded $tagName (${finalApk.length() / (1024 * 1024)} MB); launching PackageInstaller.")
            launchPackageInstaller(finalApk)
            Unit
        }.onFailure { err ->
            val msg = err.message ?: "APK update download failed."
            AppLogger.error("Updater", msg, err)
            _state.value = ApkUpdateDownloadState.Error(msg)
        }
    }

    fun launchPackageInstaller(apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (!canRequestPackageInstalls()) {
            openInstallUnknownAppsSettings()
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_RETURN_RESULT, false)
            }
            context.startActivity(installIntent)
            true
        }.onFailure { err ->
            AppLogger.error("Updater", "Failed launching PackageInstaller: ${err.message}", err)
        }.getOrDefault(false)
    }
}

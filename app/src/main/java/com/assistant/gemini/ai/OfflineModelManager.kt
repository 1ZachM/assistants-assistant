package com.assistant.gemini.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class OfflineDownloadState(
    val isDownloading: Boolean = false,
    val modelId: String? = null,
    val modelName: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val statusMessage: String? = null,
    val error: String? = null
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
}

data class InstalledOfflineModel(
    val spec: OfflineModelSpec,
    val file: File,
    val sizeBytes: Long
)

/**
 * Manages downloading, importing, listing, and deleting `.litertlm` offline LLM bundles
 * in app-private external storage (`offline_models/`).
 */
class OfflineModelManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _downloadState = MutableStateFlow(OfflineDownloadState())
    val downloadState: StateFlow<OfflineDownloadState> = _downloadState.asStateFlow()

    private val _installedModels = MutableStateFlow<List<InstalledOfflineModel>>(emptyList())
    val installedModels: StateFlow<List<InstalledOfflineModel>> = _installedModels.asStateFlow()

    private var activeDownloadJob: Job? = null

    init {
        refreshInstalledModels()
    }

    fun modelsDir(): File {
        val primary = File(context.filesDir, "models")
        if (!primary.exists()) primary.mkdirs()
        return primary
    }

    private fun allModelDirs(): List<File> = buildList {
        add(modelsDir())
        context.getExternalFilesDir("offline_models")?.let { legacy ->
            if (legacy.exists() && legacy.absolutePath != modelsDir().absolutePath) {
                add(legacy)
            }
        }
    }

    fun cacheDirFor(modelFile: File, backendTag: String): File {
        val safeKey = "${modelFile.nameWithoutExtension}_$backendTag"
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(context.cacheDir, "litertlm_cache/$safeKey")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun refreshInstalledModels(): List<InstalledOfflineModel> {
        val seenNames = linkedSetOf<String>()
        val files = allModelDirs()
            .flatMap { dir ->
                dir.listFiles { f ->
                    f.isFile && f.name.endsWith(".litertlm", ignoreCase = true) && f.length() > 1024L * 1024L
                }.orEmpty().toList()
            }
            .filter { seenNames.add(it.name.lowercase()) }
            .sortedBy { it.name.lowercase() }

        val presetByFileName = OfflineModelCatalog.PRESETS.associateBy { it.fileName }
        val result = files.map { file ->
            val preset = presetByFileName[file.name]
            val spec = preset ?: OfflineModelSpec(
                id = "custom:${file.name}",
                displayName = file.nameWithoutExtension,
                fileName = file.name,
                downloadUrl = "",
                approxSizeLabel = formatSize(file.length()),
                approxSizeBytes = file.length(),
                minRamHint = "Imported local file",
                description = "User-imported LiteRT-LM bundle (${file.name}).",
                isImported = true
            )
            InstalledOfflineModel(spec = spec, file = file, sizeBytes = file.length())
        }
        _installedModels.value = result

        // Ensure selected model points to an existing file if one is installed
        val currentSelected = preferences.offlineSelectedModelId
        if (result.isNotEmpty() && result.none { it.spec.id == currentSelected }) {
            preferences.offlineSelectedModelId = result.first().spec.id
        }
        return result
    }

    fun isModelDownloaded(modelId: String): Boolean =
        _installedModels.value.any { it.spec.id == modelId }

    fun getSelectedModelFile(): File? {
        val list = refreshInstalledModels()
        if (list.isEmpty()) return null
        val preferred = list.firstOrNull { it.spec.id == preferences.offlineSelectedModelId }
        return (preferred ?: list.first()).file
    }

    fun getSelectedModelDisplayName(): String {
        val list = _installedModels.value
        val match = list.firstOrNull { it.spec.id == preferences.offlineSelectedModelId }
            ?: list.firstOrNull()
        return match?.spec?.displayName ?: "No model downloaded"
    }

    fun hasAnyDownloadedModel(): Boolean = refreshInstalledModels().isNotEmpty()

    fun startDownload(spec: OfflineModelSpec) {
        if (_downloadState.value.isDownloading) {
            return
        }
        activeDownloadJob = scope.launch {
            val targetFile = File(modelsDir(), spec.fileName)
            val partFile = File(modelsDir(), "${spec.fileName}.part")
            _downloadState.value = OfflineDownloadState(
                isDownloading = true,
                modelId = spec.id,
                modelName = spec.displayName,
                downloadedBytes = 0L,
                totalBytes = spec.approxSizeBytes,
                statusMessage = "Connecting to Hugging Face..."
            )
            AppLogger.info("OfflineModel", "Starting download: ${spec.displayName} (${spec.fileName})")

            try {
                val requestBuilder = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", "AssistantsAssistant-Android")

                val hfToken = preferences.huggingFaceToken.trim()
                if (hfToken.isNotEmpty()) {
                    requestBuilder.header("Authorization", "Bearer $hfToken")
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        val hint = if (response.code == 401 || response.code == 403) {
                            " (If downloading a gated model, add your Hugging Face token above.)"
                        } else {
                            ""
                        }
                        throw IllegalStateException("Download failed with HTTP ${response.code}$hint")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty download body.")
                    val contentLength = body.contentLength().takeIf { it > 0L } ?: spec.approxSizeBytes

                    var downloaded = 0L
                    var lastReportMs = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= 250L) {
                                    lastReportMs = now
                                    _downloadState.value = OfflineDownloadState(
                                        isDownloading = true,
                                        modelId = spec.id,
                                        modelName = spec.displayName,
                                        downloadedBytes = downloaded,
                                        totalBytes = contentLength,
                                        statusMessage = "Downloading ${spec.displayName}: ${formatSize(downloaded)} / ${formatSize(contentLength)}"
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    // Validate downloaded file size so HTML error pages / truncated transfers are caught
                    val minValidBytes = minOf(10L * 1024L * 1024L, (spec.approxSizeBytes * 0.5).toLong())
                        .coerceAtLeast(1024L * 1024L)
                    if (partFile.length() < minValidBytes) {
                        throw IllegalStateException(
                            "Downloaded file is unexpectedly small (${formatSize(partFile.length())}). Check network or Hugging Face token."
                        )
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    preferences.offlineSelectedModelId = spec.id
                    refreshInstalledModels()
                    AppLogger.info("OfflineModel", "Downloaded ${spec.displayName} (${formatSize(targetFile.length())}).")
                    _downloadState.value = OfflineDownloadState(
                        isDownloading = false,
                        statusMessage = "Downloaded ${spec.displayName} (${formatSize(targetFile.length())}). Ready for offline use!"
                    )
                }
            } catch (ce: CancellationException) {
                runCatching { partFile.delete() }
                AppLogger.info("OfflineModel", "Download cancelled: ${spec.displayName}")
                _downloadState.value = OfflineDownloadState(
                    isDownloading = false,
                    statusMessage = "Download cancelled."
                )
            } catch (e: Exception) {
                runCatching { partFile.delete() }
                val msg = "Download failed: ${e.message ?: e.javaClass.simpleName}"
                AppLogger.error("OfflineModel", msg, e)
                _downloadState.value = OfflineDownloadState(
                    isDownloading = false,
                    error = msg
                )
            }
        }
    }

    fun cancelDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
    }

    suspend fun importModelFromUri(uri: Uri): Result<InstalledOfflineModel> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri) ?: "imported_model_${System.currentTimeMillis()}.litertlm"
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_").let {
                if (it.endsWith(".litertlm", ignoreCase = true)) it else "$it.litertlm"
            }
            val destFile = File(modelsDir(), safeName)
            val partFile = File(modelsDir(), "$safeName.part")

            _downloadState.value = OfflineDownloadState(
                isDownloading = true,
                modelId = "custom:$safeName",
                modelName = safeName,
                statusMessage = "Importing $safeName..."
            )
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("Could not open selected file.")

                if (destFile.exists()) destFile.delete()
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }
                val newId = "custom:${destFile.name}"
                preferences.offlineSelectedModelId = newId
                val installed = refreshInstalledModels().first { it.file.absolutePath == destFile.absolutePath }
                AppLogger.info("OfflineModel", "Imported local model: ${destFile.name} (${formatSize(destFile.length())})")
                _downloadState.value = OfflineDownloadState(
                    isDownloading = false,
                    statusMessage = "Imported ${destFile.name} (${formatSize(destFile.length())})."
                )
                installed
            } catch (e: Exception) {
                runCatching { partFile.delete() }
                _downloadState.value = OfflineDownloadState(
                    isDownloading = false,
                    error = "Import failed: ${e.message ?: e.javaClass.simpleName}"
                )
                throw e
            }
        }
    }

    fun deleteModel(modelId: String): Boolean {
        val target = _installedModels.value.firstOrNull { it.spec.id == modelId } ?: return false
        val deleted = runCatching { target.file.delete() }.getOrDefault(false)
        // Clean associated LiteRT-LM compiled caches (CPU & GPU)
        listOf("cpu", "gpu").forEach { tag ->
            runCatching { cacheDirFor(target.file, tag).deleteRecursively() }
        }
        refreshInstalledModels()
        AppLogger.info("OfflineModel", "Deleted offline model ${target.spec.displayName} (ok=$deleted).")
        return deleted
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    companion object {
        fun formatSize(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            return if (gb >= 1.0) {
                String.format("%.2f GB", gb)
            } else {
                val mb = bytes / (1024.0 * 1024.0)
                String.format("%.0f MB", mb)
            }
        }
    }
}

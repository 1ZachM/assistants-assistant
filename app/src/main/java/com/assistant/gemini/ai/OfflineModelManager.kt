package com.assistant.gemini.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class OfflineDownloadState(
    val isDownloading: Boolean = false,
    val isPaused: Boolean = false,
    val waitingForNetwork: Boolean = false,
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
 * Manages resumable downloading, importing, listing, and deleting `.litertlm` offline LLM bundles
 * in `context.filesDir/models/` (also scanning legacy `offline_models/`).
 *
 * Network resilience:
 * - Never deletes `.part` files on `Connection reset` / Wi-Fi↔5G handoffs / temporary dropouts.
 * - Uses HTTP `Range: bytes=<offset>-` (`206 Partial Content`) to resume right where it left off.
 * - Waits automatically for Android validated network connectivity (`ConnectivityManager`) and
 *   resumes without starting over from byte 0.
 */
class OfflineModelManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _downloadState = MutableStateFlow(OfflineDownloadState())
    val downloadState: StateFlow<OfflineDownloadState> = _downloadState.asStateFlow()

    private val _installedModels = MutableStateFlow<List<InstalledOfflineModel>>(emptyList())
    val installedModels: StateFlow<List<InstalledOfflineModel>> = _installedModels.asStateFlow()

    private var activeDownloadJob: Job? = null
    @Volatile
    private var activeCall: okhttp3.Call? = null
    @Volatile
    private var activeSpec: OfflineModelSpec? = null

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

    fun partFileFor(spec: OfflineModelSpec): File = File(modelsDir(), "${spec.fileName}.part")

    fun partialBytesFor(spec: OfflineModelSpec): Long {
        val part = partFileFor(spec)
        return if (part.exists() && part.isFile) part.length() else 0L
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

    /**
     * Starts or automatically resumes a model download from existing `.part` bytes.
     * Survives network handoffs (`Connection reset`, Wi-Fi↔5G drops) without restarting from 0.
     */
    fun startDownload(spec: OfflineModelSpec) {
        if (_downloadState.value.isDownloading) {
            return
        }
        activeSpec = spec
        activeDownloadJob = scope.launch {
            val targetFile = File(modelsDir(), spec.fileName)
            val partFile = partFileFor(spec)
            var totalBytesExpected = spec.approxSizeBytes
            var networkRetryCount = 0

            AppLogger.info(
                "OfflineModel",
                "Starting/resuming download: ${spec.displayName} (existing=${formatSize(partFile.length())})"
            )

            try {
                while (isActive) {
                    val existingBytes = if (partFile.exists()) partFile.length() else 0L

                    // Wait cleanly if phone currently has no validated internet connection
                    if (!isNetworkAvailable()) {
                        _downloadState.value = OfflineDownloadState(
                            isDownloading = true,
                            waitingForNetwork = true,
                            modelId = spec.id,
                            modelName = spec.displayName,
                            downloadedBytes = existingBytes,
                            totalBytes = totalBytesExpected,
                            statusMessage = "Paused — waiting for network (${formatSize(existingBytes)} / ${formatSize(totalBytesExpected)} saved)..."
                        )
                        AppLogger.info("OfflineModel", "Network offline; waiting to resume ${spec.displayName} at ${formatSize(existingBytes)}.")
                        waitForNetworkAvailable(timeoutMs = 120_000L)
                        continue
                    }

                    _downloadState.value = OfflineDownloadState(
                        isDownloading = true,
                        waitingForNetwork = false,
                        modelId = spec.id,
                        modelName = spec.displayName,
                        downloadedBytes = existingBytes,
                        totalBytes = totalBytesExpected,
                        statusMessage = if (existingBytes > 0L) {
                            "Resuming ${spec.displayName} from ${formatSize(existingBytes)}..."
                        } else {
                            "Connecting to Hugging Face..."
                        }
                    )

                    val requestBuilder = Request.Builder()
                        .url(spec.downloadUrl)
                        .header("User-Agent", "AssistantsAssistant-Android")
                        .header("Accept-Encoding", "identity")

                    val hfToken = preferences.huggingFaceToken.trim()
                    if (hfToken.isNotEmpty()) {
                        requestBuilder.header("Authorization", "Bearer $hfToken")
                    }
                    if (existingBytes > 0L) {
                        requestBuilder.header("Range", "bytes=$existingBytes-")
                    }

                    var finishedCleanly = false
                    try {
                        val call = httpClient.newCall(requestBuilder.build())
                        activeCall = call
                        call.execute().use { response ->
                            if (response.code == 416) {
                                // Range not satisfiable: either already complete or corrupt partial
                                val rangeTotal = parseContentRangeTotalBytes(response.header("Content-Range"))
                                if (rangeTotal != null && existingBytes == rangeTotal) {
                                    finishedCleanly = true
                                    totalBytesExpected = rangeTotal
                                } else {
                                    AppLogger.warn("OfflineModel", "HTTP 416 at $existingBytes; restarting partial file cleanly.")
                                    partFile.delete()
                                    return@use
                                }
                            } else if (!response.isSuccessful) {
                                val hint = if (response.code == 401 || response.code == 403) {
                                    " (If downloading a gated model, add your Hugging Face token above.)"
                                } else {
                                    ""
                                }
                                throw IllegalStateException("Download failed with HTTP ${response.code}$hint")
                            } else {
                                val body = response.body ?: throw IOException("Empty download body.")
                                val isPartialAppend = response.code == 206 && existingBytes > 0L
                                var downloaded = if (isPartialAppend) existingBytes else 0L

                                val parsedRangeTotal = parseContentRangeTotalBytes(response.header("Content-Range"))
                                val contentLength = body.contentLength()
                                totalBytesExpected = when {
                                    parsedRangeTotal != null && parsedRangeTotal > 0L -> parsedRangeTotal
                                    isPartialAppend && contentLength > 0L -> existingBytes + contentLength
                                    !isPartialAppend && contentLength > 0L -> contentLength
                                    else -> spec.approxSizeBytes
                                }

                                var lastReportMs = 0L
                                body.byteStream().use { input ->
                                    FileOutputStream(partFile, isPartialAppend).use { output ->
                                        val buffer = ByteArray(64 * 1024)
                                        while (isActive) {
                                            val read = input.read(buffer)
                                            if (read == -1) break
                                            output.write(buffer, 0, read)
                                            downloaded += read
                                            networkRetryCount = 0 // Progress made -> reset retry counter
                                            val now = System.currentTimeMillis()
                                            if (now - lastReportMs >= 250L) {
                                                lastReportMs = now
                                                _downloadState.value = OfflineDownloadState(
                                                    isDownloading = true,
                                                    waitingForNetwork = false,
                                                    modelId = spec.id,
                                                    modelName = spec.displayName,
                                                    downloadedBytes = downloaded,
                                                    totalBytes = totalBytesExpected,
                                                    statusMessage = "Downloading ${spec.displayName}: ${formatSize(downloaded)} / ${formatSize(totalBytesExpected)}"
                                                )
                                            }
                                        }
                                        output.flush()
                                    }
                                }

                                if (isActive && (contentLength <= 0L || downloaded >= totalBytesExpected)) {
                                    finishedCleanly = true
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (ioe: IOException) {
                        // Network drop / Connection reset / Wi-Fi↔5G switch: KEEP .part file & resume!
                        val savedBytes = if (partFile.exists()) partFile.length() else 0L
                        networkRetryCount++
                        if (networkRetryCount > MAX_AUTO_RESUME_RETRIES) {
                            _downloadState.value = OfflineDownloadState(
                                isDownloading = false,
                                isPaused = true,
                                modelId = spec.id,
                                modelName = spec.displayName,
                                downloadedBytes = savedBytes,
                                totalBytes = totalBytesExpected,
                                statusMessage = "Paused after connection drops (${formatSize(savedBytes)} saved). Tap Resume when network stabilizes.",
                                error = null
                            )
                            AppLogger.warn("OfflineModel", "Paused ${spec.displayName} after $networkRetryCount network drops (${formatSize(savedBytes)} saved).")
                            return@launch
                        }

                        val backoffMs = (1500L * networkRetryCount.coerceAtMost(8))
                        _downloadState.value = OfflineDownloadState(
                            isDownloading = true,
                            waitingForNetwork = true,
                            modelId = spec.id,
                            modelName = spec.displayName,
                            downloadedBytes = savedBytes,
                            totalBytes = totalBytesExpected,
                            statusMessage = "Connection interrupted (${ioe.message ?: "reset"}). Keeping ${formatSize(savedBytes)} — auto-resuming..."
                        )
                        AppLogger.warn(
                            "OfflineModel",
                            "Transient network drop (${ioe.message}) at ${formatSize(savedBytes)}; retry $networkRetryCount/$MAX_AUTO_RESUME_RETRIES."
                        )
                        if (!isNetworkAvailable()) {
                            waitForNetworkAvailable(timeoutMs = 90_000L)
                        } else {
                            delay(backoffMs)
                        }
                        continue
                    } finally {
                        activeCall = null
                    }

                    if (finishedCleanly) {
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
                            isPaused = false,
                            statusMessage = "Downloaded ${spec.displayName} (${formatSize(targetFile.length())}). Ready for offline use!"
                        )
                        return@launch
                    }
                }
            } catch (ce: CancellationException) {
                // User paused cleanly -> KEEP .part file so Resume picks up from exact offset!
                val savedBytes = if (partFile.exists()) partFile.length() else 0L
                AppLogger.info("OfflineModel", "Download paused: ${spec.displayName} (${formatSize(savedBytes)} saved).")
                _downloadState.value = OfflineDownloadState(
                    isDownloading = false,
                    isPaused = savedBytes > 0L,
                    modelId = spec.id,
                    modelName = spec.displayName,
                    downloadedBytes = savedBytes,
                    totalBytes = totalBytesExpected,
                    statusMessage = if (savedBytes > 0L) {
                        "Paused ${spec.displayName} (${formatSize(savedBytes)} saved). Tap Resume anytime."
                    } else {
                        "Download paused."
                    }
                )
            } catch (e: Exception) {
                val savedBytes = if (partFile.exists()) partFile.length() else 0L
                val msg = "Download failed: ${e.message ?: e.javaClass.simpleName}"
                AppLogger.error("OfflineModel", msg, e)
                _downloadState.value = OfflineDownloadState(
                    isDownloading = false,
                    isPaused = savedBytes > 0L,
                    modelId = spec.id,
                    modelName = spec.displayName,
                    downloadedBytes = savedBytes,
                    totalBytes = totalBytesExpected,
                    error = msg
                )
            }
        }
    }

    /** Pauses the active download while preserving `.part` bytes on disk for instant resume. */
    fun pauseDownload() {
        runCatching { activeCall?.cancel() }
        activeDownloadJob?.cancel()
        activeDownloadJob = null
    }

    /** Resumes the paused download if a spec is active. */
    fun resumePausedDownload() {
        val spec = activeSpec
            ?: _downloadState.value.modelId?.let { OfflineModelCatalog.findPresetById(it) }
            ?: return
        startDownload(spec)
    }

    /** Stops and deletes the `.part` file to start completely fresh. */
    fun cancelAndDiscardDownload(spec: OfflineModelSpec? = null) {
        runCatching { activeCall?.cancel() }
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        val targetSpec = spec ?: activeSpec
        if (targetSpec != null) {
            runCatching { partFileFor(targetSpec).delete() }
        }
        _downloadState.value = OfflineDownloadState(
            isDownloading = false,
            isPaused = false,
            statusMessage = "Download cancelled and partial file discarded."
        )
    }

    fun cancelDownload() = pauseDownload()

    private fun isNetworkAvailable(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

    private suspend fun waitForNetworkAvailable(timeoutMs: Long) {
        if (isNetworkAvailable()) return
        val cm = runCatching {
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        }.getOrNull() ?: run {
            delay(3000L)
            return
        }
        val ready = CompletableDeferred<Unit>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!ready.isCompleted) ready.complete(Unit)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                    !ready.isCompleted
                ) {
                    ready.complete(Unit)
                }
            }
        }
        val registered = runCatching { cm.registerDefaultNetworkCallback(callback); true }.getOrDefault(false)
        try {
            if (registered) {
                withTimeoutOrNull(timeoutMs) { ready.await() }
                // Brief settle pause after network handover (Wi-Fi <-> 5G)
                delay(1200L)
            } else {
                delay(3000L)
            }
        } finally {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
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
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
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
        private const val MAX_AUTO_RESUME_RETRIES = 25
        private val CONTENT_RANGE_REGEX = Regex("""bytes\s+(?:\d+-\d+|\*)/(\d+)""", RegexOption.IGNORE_CASE)

        fun parseContentRangeTotalBytes(contentRangeHeader: String?): Long? {
            if (contentRangeHeader.isNullOrBlank()) return null
            val match = CONTENT_RANGE_REGEX.find(contentRangeHeader.trim()) ?: return null
            return match.groupValues.getOrNull(1)?.toLongOrNull()
        }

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

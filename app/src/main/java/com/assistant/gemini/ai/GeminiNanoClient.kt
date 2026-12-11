package com.assistant.gemini.ai

import com.assistant.gemini.diagnostics.AppLogger
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class GeminiNanoAvailability {
    UNKNOWN,
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE
}

data class GeminiNanoUiState(
    val availability: GeminiNanoAvailability = GeminiNanoAvailability.UNKNOWN,
    val baseModelName: String = "",
    val statusMessage: String = "Tap 'Check Status' to verify Pixel / AICore Gemini Nano support.",
    val downloadBytes: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val isBusy: Boolean = false
) {
    val isReady: Boolean get() = availability == GeminiNanoAvailability.AVAILABLE
}

/**
 * On-device Gemini Nano client powered by Google's ML Kit GenAI Prompt API (AICore).
 * Runs 100% locally on supported devices (Pixel 9 / 9 Pro / 9 Pro XL / 10+, Galaxy S25+, etc.)
 * with zero API key and zero extra app storage.
 */
class GeminiNanoClient {

    private var generativeModel: GenerativeModel? = null

    private val _uiState = MutableStateFlow(GeminiNanoUiState())
    val uiState: StateFlow<GeminiNanoUiState> = _uiState.asStateFlow()

    @Synchronized
    private fun getOrCreateModel(): GenerativeModel {
        return generativeModel ?: Generation.getClient().also { generativeModel = it }
    }

    suspend fun refreshStatus(): GeminiNanoUiState = withContext(Dispatchers.IO) {
        _uiState.value = _uiState.value.copy(isBusy = true)
        try {
            val model = getOrCreateModel()
            val status = model.checkStatus()
            val baseName = runCatching { model.getBaseModelName() }.getOrDefault("")
            val mapped = when (status) {
                FeatureStatus.AVAILABLE -> GeminiNanoUiState(
                    availability = GeminiNanoAvailability.AVAILABLE,
                    baseModelName = baseName,
                    statusMessage = if (baseName.isNotBlank()) {
                        "Gemini Nano ready on-device ($baseName)."
                    } else {
                        "Gemini Nano ready on-device via AICore."
                    },
                    isBusy = false
                )

                FeatureStatus.DOWNLOADABLE -> GeminiNanoUiState(
                    availability = GeminiNanoAvailability.DOWNLOADABLE,
                    baseModelName = baseName,
                    statusMessage = "Gemini Nano is supported on this phone and ready to download via Android AICore.",
                    isBusy = false
                )

                FeatureStatus.DOWNLOADING -> GeminiNanoUiState(
                    availability = GeminiNanoAvailability.DOWNLOADING,
                    baseModelName = baseName,
                    statusMessage = "Android AICore is currently downloading Gemini Nano...",
                    isBusy = false
                )

                else -> GeminiNanoUiState(
                    availability = GeminiNanoAvailability.UNAVAILABLE,
                    baseModelName = baseName,
                    statusMessage = "Gemini Nano (AICore) is unavailable on this device. Requires a supported phone (e.g. Pixel 9+ / Galaxy S25+) with updated Android AICore and a locked bootloader. Use 'Offline Model' below for any phone.",
                    isBusy = false
                )
            }
            _uiState.value = mapped
            AppLogger.info("GeminiNano", "Status=${mapped.availability}, baseModel=$baseName")
            mapped
        } catch (e: Exception) {
            val msg = "Failed to check Gemini Nano status: ${e.message ?: e.javaClass.simpleName}"
            AppLogger.warn("GeminiNano", msg)
            val errState = GeminiNanoUiState(
                availability = GeminiNanoAvailability.UNAVAILABLE,
                statusMessage = msg,
                isBusy = false
            )
            _uiState.value = errState
            errState
        }
    }

    suspend fun downloadAndWarmup(): GeminiNanoUiState = withContext(Dispatchers.IO) {
        try {
            val model = getOrCreateModel()
            val currentStatus = model.checkStatus()
            if (currentStatus == FeatureStatus.AVAILABLE) {
                _uiState.value = _uiState.value.copy(
                    isBusy = true,
                    statusMessage = "Warming up Gemini Nano..."
                )
                runCatching { model.warmup() }
                return@withContext refreshStatus()
            }

            if (currentStatus != FeatureStatus.DOWNLOADABLE && currentStatus != FeatureStatus.DOWNLOADING) {
                return@withContext refreshStatus()
            }

            _uiState.value = _uiState.value.copy(
                availability = GeminiNanoAvailability.DOWNLOADING,
                statusMessage = "Requesting Gemini Nano download from Android AICore...",
                isBusy = true
            )

            var totalBytes = 0L
            model.download().collect { dl ->
                when (dl) {
                    is DownloadStatus.DownloadStarted -> {
                        totalBytes = dl.bytesToDownload
                        _uiState.value = _uiState.value.copy(
                            availability = GeminiNanoAvailability.DOWNLOADING,
                            totalDownloadBytes = totalBytes,
                            downloadBytes = 0L,
                            statusMessage = "Downloading Gemini Nano via AICore...",
                            isBusy = true
                        )
                    }

                    is DownloadStatus.DownloadProgress -> {
                        val mb = dl.totalBytesDownloaded / (1024L * 1024L)
                        val totalMb = totalBytes / (1024L * 1024L)
                        val label = if (totalMb > 0) {
                            "Downloading Gemini Nano: ${mb}MB / ${totalMb}MB"
                        } else {
                            "Downloading Gemini Nano: ${mb}MB"
                        }
                        _uiState.value = _uiState.value.copy(
                            availability = GeminiNanoAvailability.DOWNLOADING,
                            downloadBytes = dl.totalBytesDownloaded,
                            totalDownloadBytes = totalBytes,
                            statusMessage = label,
                            isBusy = true
                        )
                    }

                    DownloadStatus.DownloadCompleted -> {
                        AppLogger.info("GeminiNano", "Gemini Nano download completed.")
                        runCatching { model.warmup() }
                    }

                    is DownloadStatus.DownloadFailed -> {
                        val errMsg = dl.e.message ?: "AICore download failed."
                        AppLogger.error("GeminiNano", "Download failed: $errMsg", dl.e)
                        _uiState.value = _uiState.value.copy(
                            availability = GeminiNanoAvailability.DOWNLOADABLE,
                            statusMessage = "Download failed: $errMsg",
                            isBusy = false
                        )
                    }
                }
            }
            refreshStatus()
        } catch (e: Exception) {
            val msg = "Gemini Nano download error: ${e.message ?: e.javaClass.simpleName}"
            AppLogger.error("GeminiNano", msg, e)
            val errState = _uiState.value.copy(statusMessage = msg, isBusy = false)
            _uiState.value = errState
            errState
        }
    }

    suspend fun warmup(): Boolean = withContext(Dispatchers.IO) {
        try {
            val model = getOrCreateModel()
            if (model.checkStatus() != FeatureStatus.AVAILABLE) return@withContext false
            model.warmup()
            AppLogger.info("GeminiNano", "Gemini Nano warmed up in memory.")
            true
        } catch (e: Exception) {
            AppLogger.warn("GeminiNano", "Warmup skipped: ${e.message}")
            false
        }
    }

    suspend fun generate(
        systemInstruction: String,
        history: List<AiTurn>
    ): AiReply = withContext(Dispatchers.IO) {
        try {
            val model = getOrCreateModel()
            when (val status = model.checkStatus()) {
                FeatureStatus.AVAILABLE -> Unit
                FeatureStatus.DOWNLOADABLE -> {
                    refreshStatus()
                    return@withContext AiReply.Error(
                        "Gemini Nano needs to be downloaded first. Tap 'Download via AICore' in Settings → AI Provider."
                    )
                }
                FeatureStatus.DOWNLOADING -> {
                    return@withContext AiReply.Error(
                        "Gemini Nano is still downloading via Android AICore. Please wait a moment and try again."
                    )
                }
                else -> {
                    refreshStatus()
                    return@withContext AiReply.Error(
                        "Gemini Nano (AICore) is unavailable on this device (status=$status). Switch to 'Offline Model' to download a local model that works on any phone."
                    )
                }
            }

            val prompt = OnDeviceToolProtocol.buildSinglePromptTranscript(
                systemInstruction = systemInstruction,
                history = history
            )
            val response = model.generateContent(prompt)
            val text = response.candidates.firstOrNull()?.text.orEmpty()
            if (text.isBlank()) {
                return@withContext AiReply.Error("Gemini Nano returned an empty response.")
            }
            OnDeviceToolProtocol.parseModelOutput(text)
        } catch (e: Exception) {
            val raw = e.message ?: e.javaClass.simpleName
            val friendly = when {
                raw.contains("BACKGROUND_USE_BLOCKED", ignoreCase = true) ->
                    "Gemini Nano can only run while the app is open in the foreground. Switch to 'Offline Model' for background use."
                raw.contains("PER_APP_BATTERY_USE_QUOTA_EXCEEDED", ignoreCase = true) ->
                    "Android AICore hit its daily Gemini Nano battery quota. Switch to Offline Model or Cloud Gemini."
                raw.contains("BUSY", ignoreCase = true) ->
                    "Gemini Nano (AICore) is busy right now. Please try again in a second."
                else -> "Gemini Nano error: $raw"
            }
            AppLogger.error("GeminiNano", friendly, e)
            AiReply.Error(friendly)
        }
    }

    fun close() {
        runCatching { generativeModel?.close() }
        generativeModel = null
    }
}

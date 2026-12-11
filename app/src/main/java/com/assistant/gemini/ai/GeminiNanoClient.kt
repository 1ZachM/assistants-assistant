package com.assistant.gemini.ai

import android.content.Context
import com.assistant.gemini.diagnostics.AppLogger
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerationConfig
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ModelConfig
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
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
    val selectedProfileLabel: String = "",
    val diagnosticSummary: String = "",
    val statusMessage: String = "Tap 'Check Status' to verify Pixel / AICore Gemini Nano support.",
    val downloadBytes: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val isBusy: Boolean = false
) {
    val isReady: Boolean get() = availability == GeminiNanoAvailability.AVAILABLE
}

/**
 * On-device Gemini Nano client powered by Google's ML Kit GenAI Prompt API (AICore).
 * Automatically probes both STABLE and PREVIEW AICore model channels (FULL & FAST) so
 * Pixel 9 / 9 Pro / 9 Pro XL / 10+ devices work whether running stable AICore or
 * AICore Developer Preview (e.g. Android 17).
 */
class GeminiNanoClient(private val context: Context) {

    private data class CandidateProfile(
        val label: String,
        val useDefaultClient: Boolean = false,
        val releaseStage: Int = ModelReleaseStage.STABLE,
        val preference: Int = ModelPreference.FULL
    )

    private val probeProfiles = listOf(
        CandidateProfile("Stable / Default", useDefaultClient = true),
        CandidateProfile("Stable / Fast", releaseStage = ModelReleaseStage.STABLE, preference = ModelPreference.FAST),
        CandidateProfile("Preview / Full", releaseStage = ModelReleaseStage.PREVIEW, preference = ModelPreference.FULL),
        CandidateProfile("Preview / Fast", releaseStage = ModelReleaseStage.PREVIEW, preference = ModelPreference.FAST)
    )

    private var generativeModel: GenerativeModel? = null
    private var activeProfileLabel: String = "Stable / Default"

    private val _uiState = MutableStateFlow(GeminiNanoUiState())
    val uiState: StateFlow<GeminiNanoUiState> = _uiState.asStateFlow()

    private fun createClientFor(profile: CandidateProfile): GenerativeModel {
        if (profile.useDefaultClient) {
            return Generation.getClient()
        }
        val mc = ModelConfig.builder().apply {
            releaseStage = profile.releaseStage
            preference = profile.preference
        }.build()
        val gc = GenerationConfig.Builder().apply {
            modelConfig = mc
        }.build()
        return Generation.getClient(gc)
    }

    @Synchronized
    private fun setActiveModel(model: GenerativeModel, profileLabel: String) {
        if (generativeModel !== model) {
            runCatching { generativeModel?.close() }
            generativeModel = model
        }
        activeProfileLabel = profileLabel
    }

    @Synchronized
    private fun getOrCreateModel(): GenerativeModel {
        return generativeModel ?: Generation.getClient().also { generativeModel = it }
    }

    private fun getAiCorePackageInfo(): String = runCatching {
        val info = context.packageManager.getPackageInfo("com.google.android.aicore", 0)
        "AICore v${info.versionName ?: "installed"}"
    }.getOrDefault("AICore not found")

    suspend fun refreshStatus(): GeminiNanoUiState = withContext(Dispatchers.IO) {
        _uiState.value = _uiState.value.copy(isBusy = true)
        val aicoreInfo = getAiCorePackageInfo()
        val trace = mutableListOf(aicoreInfo)

        var bestModel: GenerativeModel? = null
        var bestProfile: CandidateProfile? = null
        var bestStatus: Int = FeatureStatus.UNAVAILABLE
        var lastErrorDetail: String? = null

        for (profile in probeProfiles) {
            val candidate = runCatching { createClientFor(profile) }.getOrNull() ?: continue
            val status = try {
                candidate.checkStatus()
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                lastErrorDetail = msg
                trace += "${profile.label}:ERR($msg)"
                runCatching { candidate.close() }
                continue
            }

            trace += "${profile.label}:${statusName(status)}"

            if (status == FeatureStatus.AVAILABLE) {
                if (bestModel != null && bestModel !== candidate) runCatching { bestModel.close() }
                bestModel = candidate
                bestProfile = profile
                bestStatus = status
                break
            } else if ((status == FeatureStatus.DOWNLOADABLE || status == FeatureStatus.DOWNLOADING) &&
                bestStatus == FeatureStatus.UNAVAILABLE
            ) {
                bestModel = candidate
                bestProfile = profile
                bestStatus = status
            } else {
                runCatching { candidate.close() }
            }
        }

        if (bestModel != null && bestProfile != null) {
            setActiveModel(bestModel, bestProfile.label)
        }

        val activeModel = bestModel ?: getOrCreateModel()
        val baseName = runCatching { activeModel.getBaseModelName() }.getOrElse { err ->
            if (lastErrorDetail == null) lastErrorDetail = err.message
            ""
        }
        val diagLine = buildString {
            append(trace.joinToString(" · "))
            if (!lastErrorDetail.isNullOrBlank()) {
                append(" | detail: ${lastErrorDetail.take(140)}")
            }
        }

        val mapped = when (bestStatus) {
            FeatureStatus.AVAILABLE -> GeminiNanoUiState(
                availability = GeminiNanoAvailability.AVAILABLE,
                baseModelName = baseName,
                selectedProfileLabel = activeProfileLabel,
                diagnosticSummary = diagLine,
                statusMessage = if (baseName.isNotBlank()) {
                    "Gemini Nano ready on-device ($baseName · $activeProfileLabel)."
                } else {
                    "Gemini Nano ready on-device via AICore ($activeProfileLabel)."
                },
                isBusy = false
            )

            FeatureStatus.DOWNLOADABLE -> GeminiNanoUiState(
                availability = GeminiNanoAvailability.DOWNLOADABLE,
                baseModelName = baseName,
                selectedProfileLabel = activeProfileLabel,
                diagnosticSummary = diagLine,
                statusMessage = "Gemini Nano is supported ($activeProfileLabel) and ready to download via Android AICore.",
                isBusy = false
            )

            FeatureStatus.DOWNLOADING -> GeminiNanoUiState(
                availability = GeminiNanoAvailability.DOWNLOADING,
                baseModelName = baseName,
                selectedProfileLabel = activeProfileLabel,
                diagnosticSummary = diagLine,
                statusMessage = "Android AICore is currently downloading Gemini Nano...",
                isBusy = false
            )

            else -> {
                val hint = when {
                    lastErrorDetail?.contains("606", ignoreCase = true) == true ||
                        lastErrorDetail?.contains("FEATURE_NOT_FOUND", ignoreCase = true) == true ->
                        "AICore returned 606 FEATURE_NOT_FOUND. On Pixel 9+, check: (1) Update Android AICore in Play Store, (2) Developer Options → AICore Settings → Enable AICore Persistent / Developer Preview, and note that unlocked bootloaders are blocked by AICore."

                    aicoreInfo == "AICore not found" ->
                        "Android AICore app is not installed or disabled. Tap 'Update Android AICore' below to install/enable it."

                    else ->
                        "AICore reported UNAVAILABLE across Stable & Preview channels. Try updating Android AICore in Play Store, enabling AICore Settings in Developer Options, or check if your bootloader is unlocked (AICore blocks unlocked bootloaders)."
                }
                GeminiNanoUiState(
                    availability = GeminiNanoAvailability.UNAVAILABLE,
                    baseModelName = baseName,
                    selectedProfileLabel = activeProfileLabel,
                    diagnosticSummary = diagLine,
                    statusMessage = hint,
                    isBusy = false
                )
            }
        }

        _uiState.value = mapped
        AppLogger.info("GeminiNano", "Status=${mapped.availability}, diag=$diagLine")
        mapped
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
            if (_uiState.value.availability != GeminiNanoAvailability.AVAILABLE) {
                refreshStatus()
            }
            val model = getOrCreateModel()
            when (val status = model.checkStatus()) {
                FeatureStatus.AVAILABLE -> Unit
                FeatureStatus.DOWNLOADABLE -> {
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
                    return@withContext AiReply.Error(
                        "Gemini Nano (AICore) is unavailable on this device (status=${statusName(status)}). Check AICore in Settings → AI Provider or switch to Offline Model."
                    )
                }
            }

            val latestUserText = OnDeviceToolProtocol.extractLatestUserText(history)
            val afterToolResult = history.lastOrNull() is AiTurn.ToolResult
            val effectiveIntent = if (afterToolResult) "" else latestUserText

            val prompt = OnDeviceToolProtocol.buildSinglePromptTranscript(
                systemInstruction = systemInstruction,
                history = history
            )
            val response = model.generateContent(prompt)
            val text = response.candidates.firstOrNull()?.text.orEmpty()
            if (text.isBlank()) {
                return@withContext AiReply.Error("Gemini Nano returned an empty response.")
            }
            OnDeviceToolProtocol.parseModelOutput(text, effectiveIntent)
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

    private fun statusName(status: Int): String = when (status) {
        FeatureStatus.AVAILABLE -> "AVAILABLE"
        FeatureStatus.DOWNLOADABLE -> "DOWNLOADABLE"
        FeatureStatus.DOWNLOADING -> "DOWNLOADING"
        FeatureStatus.UNAVAILABLE -> "UNAVAILABLE"
        else -> "CODE_$status"
    }
}

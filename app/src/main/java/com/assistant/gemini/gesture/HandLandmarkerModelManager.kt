package com.assistant.gemini.gesture

import android.content.Context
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

data class HandModelDownloadState(
    val isInstalled: Boolean = false,
    val isDownloading: Boolean = false,
    val progressFraction: Float = 0f,
    val statusMessage: String = ""
)

/**
 * Manages the lightweight (~7.8 MB) official MediaPipe `hand_landmarker.task` on-device vision
 * model used for exact 1–5 finger counting and 1-finger nose-touch detection.
 *
 * Stored in `context.filesDir/models/hand_landmarker.task` so the APK stays lean while enabling
 * 100% offline hand landmark tracking immediately once downloaded.
 */
class HandLandmarkerModelManager(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow(
        HandModelDownloadState(
            isInstalled = modelFile().exists() && modelFile().length() > MIN_VALID_BYTES,
            statusMessage = if (modelFile().exists() && modelFile().length() > MIN_VALID_BYTES) {
                "Hand & Finger model ready (offline)"
            } else {
                "Optional 7.8 MB download enables 1–5 finger counting & precision nose-touch"
            }
        )
    )
    val state: StateFlow<HandModelDownloadState> = _state.asStateFlow()

    fun modelFile(): File {
        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, MODEL_FILE_NAME)
    }

    fun isInstalled(): Boolean {
        val f = modelFile()
        val ok = f.exists() && f.length() > MIN_VALID_BYTES
        if (_state.value.isInstalled != ok && !_state.value.isDownloading) {
            _state.value = _state.value.copy(
                isInstalled = ok,
                statusMessage = if (ok) "Hand & Finger model ready (offline)" else _state.value.statusMessage
            )
        }
        return ok
    }

    suspend fun ensureDownloaded(): Result<File> = withContext(Dispatchers.IO) {
        val dest = modelFile()
        if (dest.exists() && dest.length() > MIN_VALID_BYTES) {
            _state.value = HandModelDownloadState(
                isInstalled = true,
                isDownloading = false,
                progressFraction = 1f,
                statusMessage = "Hand & Finger model ready (offline)"
            )
            return@withContext Result.success(dest)
        }

        if (_state.value.isDownloading) {
            return@withContext Result.failure(IllegalStateException("Download already in progress."))
        }

        _state.value = HandModelDownloadState(
            isInstalled = false,
            isDownloading = true,
            progressFraction = 0f,
            statusMessage = "Downloading MediaPipe Hand Landmarker (~7.8 MB)..."
        )

        val part = File(dest.parentFile, "$MODEL_FILE_NAME.part")
        runCatching {
            val request = Request.Builder()
                .url(MODEL_DOWNLOAD_URL)
                .header("User-Agent", "AssistantsAssistant-Android")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("HTTP ${response.code} downloading hand model")
                }
                val body = response.body ?: throw IllegalStateException("Empty response body")
                val total = body.contentLength().takeIf { it > 0L } ?: EXPECTED_BYTES
                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            out.write(buf, 0, read)
                            downloaded += read
                            _state.value = _state.value.copy(
                                progressFraction = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                                statusMessage = "Downloading hand model (${downloaded / (1024 * 1024)} / ${total / (1024 * 1024)} MB)..."
                            )
                        }
                        out.flush()
                    }
                }
            }

            require(part.length() > MIN_VALID_BYTES) { "Downloaded hand model file was incomplete." }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
            AppLogger.info("HandGesture", "Downloaded MediaPipe hand_landmarker.task (${dest.length()} bytes).")
            _state.value = HandModelDownloadState(
                isInstalled = true,
                isDownloading = false,
                progressFraction = 1f,
                statusMessage = "Hand & Finger model ready (offline)"
            )
            dest
        }.onFailure { err ->
            runCatching { part.delete() }
            AppLogger.warn("HandGesture", "Hand landmarker download failed: ${err.message}")
            _state.value = HandModelDownloadState(
                isInstalled = false,
                isDownloading = false,
                progressFraction = 0f,
                statusMessage = "Hand model download failed: ${err.message ?: "Network error"}"
            )
        }
    }

    companion object {
        const val MODEL_FILE_NAME = "hand_landmarker.task"
        const val MODEL_DOWNLOAD_URL =
            "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/latest/hand_landmarker.task"
        private const val MIN_VALID_BYTES = 1_000_000L
        private const val EXPECTED_BYTES = 7_819_000L
    }
}

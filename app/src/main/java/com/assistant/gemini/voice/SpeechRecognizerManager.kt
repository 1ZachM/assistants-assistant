package com.assistant.gemini.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.trigger.WakeWordForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class SpeechUiState(
    val isListening: Boolean = false,
    val isFollowUpListening: Boolean = false,
    val followUpRemainingSec: Int = 0,
    val partialTranscript: String = "",
    val rmsDb: Float = 0f,
    val lastError: String? = null
)

class SpeechRecognizerManager(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer = false
    private var forceCloudFallback = false

    private val _state = MutableStateFlow(SpeechUiState())
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    private var onFinalResult: ((String) -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var onSilentTimeoutCallback: (() -> Unit)? = null

    private var currentIsFollowUp = false
    private var currentFollowUpTimeoutSec = 0
    private var speechDetectedInSession = false
    private var recoveryRetryCount = 0
    private var activeSessionToken = 0L
    private var pendingRetryRunnable: Runnable? = null

    private val followUpTickRunnable = object : Runnable {
        override fun run() {
            val st = _state.value
            if (!st.isListening || !st.isFollowUpListening || speechDetectedInSession) return
            val next = st.followUpRemainingSec - 1
            if (next <= 0) {
                AppLogger.info("Speech", "Conversational follow-up window ended silently.")
                finishFollowUpSilently()
            } else {
                _state.value = st.copy(followUpRemainingSec = next)
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    fun isAvailable(): Boolean {
        val onDeviceOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        return onDeviceOk || SpeechRecognizer.isRecognitionAvailable(context)
    }

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit = {},
        onSilentTimeout: () -> Unit = {},
        isFollowUp: Boolean = false,
        followUpTimeoutSec: Int = 0
    ) {
        // Always release the passive wake-word SpeechRecognizer BEFORE starting active capture
        WakeWordForegroundService.pauseAndReleaseRecognizer {
            mainHandler.post {
                clearTimers()
                if (!isAvailable()) {
                    val msg = "Android Speech Recognition is unavailable on this device."
                    _state.value = SpeechUiState(isListening = false, lastError = msg)
                    AppLogger.error("Speech", msg)
                    onError(msg)
                    return@post
                }

                onFinalResult = onResult
                onErrorCallback = onError
                onSilentTimeoutCallback = onSilentTimeout
                currentIsFollowUp = isFollowUp
                currentFollowUpTimeoutSec = if (isFollowUp) followUpTimeoutSec.coerceIn(3, 60) else 0
                speechDetectedInSession = false
                recoveryRetryCount = 0

                startRecognizerInternal(forceRecreate = false)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            clearTimers()
            runCatching { recognizer?.stopListening() }
            _state.value = _state.value.copy(
                isListening = false,
                isFollowUpListening = false,
                followUpRemainingSec = 0,
                rmsDb = 0f
            )
        }
    }

    fun cancel() {
        mainHandler.post {
            activeSessionToken++
            clearTimers()
            runCatching { recognizer?.cancel() }
            _state.value = SpeechUiState()
        }
    }

    fun destroy() {
        mainHandler.post {
            activeSessionToken++
            clearTimers()
            runCatching { recognizer?.destroy() }
            recognizer = null
            _state.value = SpeechUiState()
        }
    }

    private fun startRecognizerInternal(forceRecreate: Boolean) {
        clearTimers()
        val sessionToken = ++activeSessionToken
        if (forceRecreate || recognizer == null) {
            recreateRecognizer(sessionToken)
        } else {
            attachListener(recognizer!!, sessionToken)
        }

        val completeSilenceMs = if (currentIsFollowUp) {
            (currentFollowUpTimeoutSec * 1000L).coerceIn(3000L, 15000L)
        } else {
            2200L
        }
        val possibleSilenceMs = if (currentIsFollowUp) {
            (completeSilenceMs - 500L).coerceAtLeast(1800L)
        } else {
            1600L
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, completeSilenceMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, possibleSilenceMs)
        }

        _state.value = SpeechUiState(
            isListening = true,
            isFollowUpListening = currentIsFollowUp,
            followUpRemainingSec = currentFollowUpTimeoutSec,
            partialTranscript = "",
            lastError = null
        )

        if (currentIsFollowUp && currentFollowUpTimeoutSec > 0) {
            mainHandler.postDelayed(followUpTickRunnable, 1000L)
        }

        runCatching {
            recognizer?.startListening(intent)
        }.onFailure { err ->
            clearTimers()
            val msg = "Failed to start speech recognizer: ${err.message ?: err.javaClass.simpleName}"
            AppLogger.error("Speech", msg, err)
            _state.value = SpeechUiState(isListening = false, lastError = msg)
            onErrorCallback?.invoke(msg)
        }
    }

    private fun finishFollowUpSilently() {
        activeSessionToken++
        clearTimers()
        runCatching { recognizer?.cancel() }
        _state.value = SpeechUiState(isListening = false)
        onSilentTimeoutCallback?.invoke()
    }

    private fun clearTimers() {
        mainHandler.removeCallbacks(followUpTickRunnable)
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
    }

    private fun createRecognizerInstance(): SpeechRecognizer {
        if (!forceCloudFallback &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context.applicationContext)
        ) {
            val onDevice = runCatching {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context.applicationContext)
            }.getOrNull()
            if (onDevice != null) {
                usingOnDeviceRecognizer = true
                AppLogger.info("Speech", "Using Android On-Device SpeechRecognizer (offline-capable).")
                return onDevice
            }
        }
        usingOnDeviceRecognizer = false
        AppLogger.info("Speech", "Using standard Android SpeechRecognizer.")
        return SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
    }

    private fun recreateRecognizer(sessionToken: Long) {
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        val instance = createRecognizerInstance()
        recognizer = instance
        attachListener(instance, sessionToken)
    }

    private fun attachListener(instance: SpeechRecognizer, sessionToken: Long) {
        instance.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (sessionToken != activeSessionToken) return
                _state.value = _state.value.copy(isListening = true, lastError = null)
            }

            override fun onBeginningOfSpeech() {
                if (sessionToken != activeSessionToken) return
                speechDetectedInSession = true
                clearTimers()
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (sessionToken != activeSessionToken) return
                _state.value = _state.value.copy(rmsDb = rmsdB.coerceIn(0f, 12f))
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                if (sessionToken != activeSessionToken) return
                clearTimers()
                _state.value = _state.value.copy(isListening = false, rmsDb = 0f)
            }

            override fun onError(error: Int) {
                // Ignore stale error callbacks fired by an old cancelled/destroyed recognizer
                if (sessionToken != activeSessionToken) return
                clearTimers()

                // If on-device speech lacks a language pack on this device, automatically fall back to standard recognizer
                if (usingOnDeviceRecognizer &&
                    (error == ERROR_LANGUAGE_UNAVAILABLE || error == ERROR_LANGUAGE_NOT_SUPPORTED) &&
                    !forceCloudFallback
                ) {
                    forceCloudFallback = true
                    activeSessionToken++
                    AppLogger.warn("Speech", "On-device speech pack unavailable (code $error); switching to standard recognizer.")
                    val retry = Runnable {
                        pendingRetryRunnable = null
                        startRecognizerInternal(forceRecreate = true)
                    }
                    pendingRetryRunnable = retry
                    mainHandler.postDelayed(retry, 250L)
                    return
                }

                // Auto-recover from transient Android 12-17 RecognitionService disconnect / busy
                val isRecoverable = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == ERROR_SERVER_DISCONNECTED ||
                    error == SpeechRecognizer.ERROR_CLIENT
                if (isRecoverable && recoveryRetryCount < MAX_RECOVERY_RETRIES) {
                    recoveryRetryCount++
                    activeSessionToken++
                    // If standard recognizer hit server disconnect on retry 2+, try flipping backend if possible
                    val backoffMs = when (recoveryRetryCount) {
                        1 -> 550L
                        2 -> 1050L
                        else -> 1550L
                    }
                    AppLogger.warn(
                        "Speech",
                        "SpeechRecognizer ${mapSpeechError(error)} (code $error, retry $recoveryRetryCount/$MAX_RECOVERY_RETRIES in ${backoffMs}ms)."
                    )
                    WakeWordForegroundService.pauseAndReleaseRecognizer {
                        val retry = Runnable {
                            pendingRetryRunnable = null
                            startRecognizerInternal(forceRecreate = true)
                        }
                        pendingRetryRunnable = retry
                        mainHandler.postDelayed(retry, backoffMs)
                    }
                    return
                }

                // In conversational follow-up mode, silence / no match / disconnect closes cleanly
                if (currentIsFollowUp &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == ERROR_SERVER_DISCONNECTED ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
                ) {
                    AppLogger.info("Speech", "Follow-up window closed cleanly (code $error).")
                    _state.value = SpeechUiState(isListening = false)
                    onSilentTimeoutCallback?.invoke()
                    return
                }

                val message = mapSpeechError(error)
                if (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH) {
                    AppLogger.info("Speech", "$message (code $error)")
                } else {
                    AppLogger.error("Speech", "$message (code $error)")
                }
                _state.value = SpeechUiState(isListening = false, lastError = message)
                onErrorCallback?.invoke(message)
            }

            override fun onResults(results: Bundle?) {
                if (sessionToken != activeSessionToken) return
                clearTimers()
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull()?.trim().orEmpty()
                _state.value = SpeechUiState(isListening = false, partialTranscript = transcript)
                if (transcript.isNotEmpty()) {
                    onFinalResult?.invoke(transcript)
                } else if (currentIsFollowUp) {
                    onSilentTimeoutCallback?.invoke()
                } else {
                    onErrorCallback?.invoke("Didn't catch anything. Try speaking again.")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (sessionToken != activeSessionToken) return
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    speechDetectedInSession = true
                    clearTimers()
                    _state.value = _state.value.copy(partialTranscript = partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
    }

    companion object {
        private const val MAX_RECOVERY_RETRIES = 3
        private const val ERROR_TOO_MANY_REQUESTS = 10
        private const val ERROR_SERVER_DISCONNECTED = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
        private const val ERROR_CANNOT_CHECK_SUPPORT = 14
        private const val ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS = 15

        fun mapSpeechError(code: Int): String = when (code) {
            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio recording error."
            SpeechRecognizer.ERROR_CLIENT -> "Speech client error."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
            SpeechRecognizer.ERROR_NETWORK -> "Network error during speech recognition."
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network timed out."
            SpeechRecognizer.ERROR_NO_MATCH -> "Couldn't understand speech. Please try again."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy."
            SpeechRecognizer.ERROR_SERVER -> "Speech recognition server error."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
            ERROR_TOO_MANY_REQUESTS -> "Too many speech requests — pausing briefly."
            ERROR_SERVER_DISCONNECTED -> "Speech service disconnected — reconnecting."
            ERROR_LANGUAGE_NOT_SUPPORTED -> "Selected speech language is not supported."
            ERROR_LANGUAGE_UNAVAILABLE -> "Speech language pack is unavailable."
            ERROR_CANNOT_CHECK_SUPPORT -> "Cannot check speech recognition support."
            ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> "Cannot listen to speech model download."
            else -> "Speech recognition failed (code $code)."
        }
    }
}

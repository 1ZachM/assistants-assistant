package com.assistant.gemini.trigger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.MainActivity
import com.assistant.gemini.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Foreground microphone service that continuously listens for user-configured wake phrases
 * (e.g. "okay Friday", "hey Jarvis") using Android's SpeechRecognizer and automatically pauses
 * while active command recognition or TTS is running.
 */
class WakeWordForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isStopped = false
    private var lastTriggerMs = 0L

    private val restartRunnable = Runnable {
        if (!isStopped) {
            beginPassiveListening()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val app = application as? AssistantApp
            app?.preferences?.wakeWordEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        isStopped = false
        val app = application as AssistantApp
        val notification = buildNotification(app.preferences.wakePhrasesList())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        _isRunning.value = true
        _lastStatus.value = "Listening for wake phrase..."
        scheduleRestart(delayMs = 250L)
        return START_STICKY
    }

    override fun onDestroy() {
        isStopped = true
        mainHandler.removeCallbacks(restartRunnable)
        runCatching { recognizer?.destroy() }
        recognizer = null
        _isRunning.value = false
        _lastStatus.value = "Stopped"
        super.onDestroy()
    }

    private fun beginPassiveListening() {
        if (isStopped) return
        val app = application as AssistantApp

        // Pause cleanly while main command recognizer or TTS is active
        if (_isPausedForActiveSession.value ||
            app.speechManager.state.value.isListening ||
            app.ttsManager.isSpeaking.value
        ) {
            scheduleRestart(delayMs = 800L)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            _lastStatus.value = "Speech recognition unavailable on device."
            stopSelf()
            return
        }

        runCatching {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _lastStatus.value = "Listening for: ${app.preferences.wakePhrasesRaw}"
                    }

                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        val backoff = when (error) {
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1200L
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                _lastStatus.value = "Microphone permission required."
                                stopSelf()
                                return
                            }

                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 2000L

                            else -> 450L
                        }
                        scheduleRestart(backoff)
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val candidates = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()
                        // On partial results, only trigger immediately if there is no trailing command
                        // or wait briefly for final result so inline commands aren't cut off.
                        for (text in candidates) {
                            val match = WakeWordMatcher.match(text, app.preferences.wakePhrasesList())
                            if (match != null && match.trailingCommand.isEmpty()) {
                                // Let onResults capture any immediate follow-up words
                                _lastStatus.value = "Heard \"${match.matchedPhrase}\"..."
                                break
                            }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val candidates = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()

                        val phrases = app.preferences.wakePhrasesList()
                        val match = candidates.firstNotNullOfOrNull { WakeWordMatcher.match(it, phrases) }

                        if (match != null && System.currentTimeMillis() - lastTriggerMs > 1500L) {
                            lastTriggerMs = System.currentTimeMillis()
                            _lastStatus.value = "Triggered by \"${match.matchedPhrase}\""
                            runCatching { recognizer?.cancel() }
                            if (match.trailingCommand.isNotBlank()) {
                                TriggerCoordinator.fireDirectCommand(
                                    context = this@WakeWordForegroundService,
                                    preferences = app.preferences,
                                    command = match.trailingCommand,
                                    source = "wake_word:${match.matchedPhrase}"
                                )
                            } else {
                                TriggerCoordinator.fireVoiceTrigger(
                                    context = this@WakeWordForegroundService,
                                    preferences = app.preferences,
                                    source = "wake_word:${match.matchedPhrase}"
                                )
                            }
                            scheduleRestart(delayMs = 2200L)
                        } else {
                            scheduleRestart(delayMs = 350L)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }

            val listenIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            }
            recognizer?.startListening(listenIntent)
        }.onFailure {
            scheduleRestart(delayMs = 1500L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isStopped) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Voice Wake Trigger",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Listens in the background for your custom assistant wake phrase."
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(phrases: List<String>): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, WakeWordForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val primaryPhrase = phrases.firstOrNull() ?: "okay Friday"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Voice trigger active")
            .setContentText("Say \"$primaryPhrase\" to wake Assistant's Assistant")
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(R.drawable.ic_stop, "Stop", stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "wake_word_channel"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_STOP = "com.assistant.gemini.ACTION_STOP_WAKE_WORD"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastStatus = MutableStateFlow("Off")
        val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

        private val _isPausedForActiveSession = MutableStateFlow(false)

        fun setPausedForActiveSession(paused: Boolean) {
            _isPausedForActiveSession.value = paused
        }

        fun start(context: Context) {
            val intent = Intent(context, WakeWordForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordForegroundService::class.java))
        }
    }
}

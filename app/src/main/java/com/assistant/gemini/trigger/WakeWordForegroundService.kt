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
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Foreground microphone service that continuously listens for user-configured wake phrases
 * (e.g. "okay Friday", "hey Jarvis") using Android's SpeechRecognizer and IMMEDIATELY releases
 * its SpeechRecognizer whenever the user taps the mic button or triggers an active command session.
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
        activeInstance = this
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val app = application as? AssistantApp
            app?.preferences?.wakeWordEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        activeInstance = this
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
        AppLogger.info("WakeWord", "Wake-word listener started (phrases: ${app.preferences.wakePhrasesRaw}).")
        scheduleRestart(delayMs = 250L)
        return START_STICKY
    }

    override fun onDestroy() {
        isStopped = true
        mainHandler.removeCallbacks(restartRunnable)
        releaseRecognizerNow()
        if (activeInstance === this) {
            activeInstance = null
        }
        _isRunning.value = false
        _lastStatus.value = "Stopped"
        AppLogger.info("WakeWord", "Wake-word listener stopped.")
        super.onDestroy()
    }

    /**
     * Immediately cancels and destroys the passive SpeechRecognizer on the main thread so another
     * SpeechRecognizer (like the main mic button) does not hit ERROR_RECOGNIZER_BUSY.
     *
     * @return true if a passive recognizer instance was active and had to be released.
     */
    internal fun releaseRecognizerNow(): Boolean {
        mainHandler.removeCallbacks(restartRunnable)
        val existing = recognizer ?: return false
        recognizer = null
        runCatching { existing.cancel() }
        runCatching { existing.destroy() }
        _lastStatus.value = "Paused for active mic..."
        return true
    }

    private fun beginPassiveListening() {
        if (isStopped) return
        val app = application as AssistantApp

        // Do not hold the RecognitionService while an active voice session or TTS is running
        if (_isPausedForActiveSession.value ||
            app.speechManager.state.value.isListening ||
            app.ttsManager.isSpeaking.value
        ) {
            releaseRecognizerNow()
            scheduleRestart(delayMs = 700L)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            _lastStatus.value = "Speech recognition unavailable on device."
            AppLogger.error("WakeWord", "Speech recognition unavailable on device; stopping wake service.")
            stopSelf()
            return
        }

        runCatching {
            releaseRecognizerNow()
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
                        if (_isPausedForActiveSession.value) {
                            releaseRecognizerNow()
                            return
                        }
                        val backoff = when (error) {
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                AppLogger.warn("WakeWord", "Passive recognizer hit ERROR_RECOGNIZER_BUSY; backing off.")
                                1200L
                            }

                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                _lastStatus.value = "Microphone permission required."
                                AppLogger.error("WakeWord", "Microphone permission missing for wake service.")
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
                        for (text in candidates) {
                            val match = WakeWordMatcher.match(text, app.preferences.wakePhrasesList())
                            if (match != null && match.trailingCommand.isEmpty()) {
                                _lastStatus.value = "Heard \"${match.matchedPhrase}\"..."
                                break
                            }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        if (_isPausedForActiveSession.value) {
                            releaseRecognizerNow()
                            return
                        }
                        val candidates = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()

                        val phrases = app.preferences.wakePhrasesList()
                        val match = candidates.firstNotNullOfOrNull { WakeWordMatcher.match(it, phrases) }

                        if (match != null && System.currentTimeMillis() - lastTriggerMs > 1500L) {
                            lastTriggerMs = System.currentTimeMillis()
                            _lastStatus.value = "Triggered by \"${match.matchedPhrase}\""
                            AppLogger.info(
                                "WakeWord",
                                "Wake phrase matched: \"${match.matchedPhrase}\" (inline=${match.trailingCommand.isNotBlank()})."
                            )
                            // Immediately free SpeechRecognizer before firing active command capture
                            _isPausedForActiveSession.value = true
                            releaseRecognizerNow()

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
        }.onFailure { err ->
            AppLogger.warn("WakeWord", "Passive listen restart failed: ${err.message}")
            scheduleRestart(delayMs = 1500L)
        }
    }

    internal fun scheduleRestart(delayMs: Long) {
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

        @Volatile
        private var activeInstance: WakeWordForegroundService? = null
        private val staticMainHandler = Handler(Looper.getMainLooper())

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastStatus = MutableStateFlow("Off")
        val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

        private val _isPausedForActiveSession = MutableStateFlow(false)

        /**
         * Immediately pauses passive wake listening, destroys its active SpeechRecognizer so
         * Android's RecognitionService is freed, and invokes [onReleased] on the main thread once
         * safe for active mic capture.
         */
        fun pauseAndReleaseRecognizer(onReleased: () -> Unit) {
            _isPausedForActiveSession.value = true
            staticMainHandler.post {
                val instance = activeInstance
                val releasedActive = instance?.releaseRecognizerNow() ?: false
                if (releasedActive) {
                    AppLogger.info("WakeWord", "Released passive SpeechRecognizer for active mic handoff.")
                    staticMainHandler.postDelayed({ onReleased() }, 240L)
                } else {
                    onReleased()
                }
            }
        }

        fun resumeAfterActiveSession() {
            _isPausedForActiveSession.value = false
            staticMainHandler.post {
                activeInstance?.scheduleRestart(450L)
            }
        }

        fun setPausedForActiveSession(paused: Boolean) {
            if (paused) {
                pauseAndReleaseRecognizer {}
            } else {
                resumeAfterActiveSession()
            }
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

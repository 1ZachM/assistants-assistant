package com.assistant.gemini.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.diagnostics.AppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class TtsVoiceOption(
    val name: String,
    val label: String,
    val localeTag: String,
    val isNetwork: Boolean,
    val isCurrentLanguage: Boolean
)

class TtsManager(
    context: Context,
    private val preferences: AppPreferences
) {
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        AppLogger.error("TTS", "Text-to-Speech synthesis failed.")
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                        AppLogger.error("TTS", "Text-to-Speech synthesis failed (code $errorCode).")
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _isSpeaking.value = false
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }
                })
                refreshVoices()
                applySettings(
                    speechRate = preferences.ttsSpeechRate,
                    pitch = preferences.ttsPitch,
                    voiceName = preferences.ttsVoiceName
                )
                _isReady.value = true
                AppLogger.info("TTS", "Text-to-Speech ready (${_availableVoices.value.size} voices detected).")
            } else {
                AppLogger.error("TTS", "Text-to-Speech initialization failed (status $status).")
            }
        }
    }

    fun refreshVoices() {
        val engine = tts ?: return
        val currentLang = Locale.getDefault().language
        val rawVoices: Set<Voice> = runCatching { engine.voices }.getOrNull().orEmpty()
        val mapped = rawVoices
            .filter { !it.isNetworkConnectionRequired || it.locale != null }
            .map { voice ->
                val locale = voice.locale ?: Locale.getDefault()
                val localeTag = locale.toLanguageTag()
                val isSameLang = locale.language.equals(currentLang, ignoreCase = true)
                val shortCode = voice.name
                    .substringAfterLast('#')
                    .substringAfterLast('-')
                    .ifBlank { voice.name }
                val networkTag = if (voice.isNetworkConnectionRequired) "Net" else "Local"
                TtsVoiceOption(
                    name = voice.name,
                    label = "${locale.displayLanguage} ($localeTag) · $shortCode [$networkTag]",
                    localeTag = localeTag,
                    isNetwork = voice.isNetworkConnectionRequired,
                    isCurrentLanguage = isSameLang
                )
            }
            .sortedWith(
                compareByDescending<TtsVoiceOption> { it.isCurrentLanguage }
                    .thenBy { it.isNetwork }
                    .thenBy { it.label.lowercase() }
            )
        _availableVoices.value = mapped
    }

    fun applySettings(
        speechRate: Float = preferences.ttsSpeechRate,
        pitch: Float = preferences.ttsPitch,
        voiceName: String = preferences.ttsVoiceName
    ) {
        val engine = tts ?: return
        runCatching {
            engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
            if (voiceName.isBlank()) {
                engine.language = Locale.getDefault()
            } else {
                val match = engine.voices?.firstOrNull { it.name == voiceName }
                if (match != null) {
                    engine.voice = match
                } else {
                    engine.language = Locale.getDefault()
                }
            }
        }.onFailure { err ->
            AppLogger.warn("TTS", "Failed to apply TTS voice settings: ${err.message}")
        }
    }

    /** Fire-and-forget speech (flushes queue); used for urgent SOS warnings. */
    fun speak(text: String) {
        val engine = tts ?: return
        if (!_isReady.value || text.isBlank()) return
        applySettings()
        val id = UUID.randomUUID().toString()
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    suspend fun speakAndAwait(text: String) {
        val engine = tts ?: return
        if (!_isReady.value || text.isBlank()) return

        applySettings()

        val utteranceId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Unit>()
        pendingUtterances[utteranceId] = deferred

        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            pendingUtterances.remove(utteranceId)
            AppLogger.error("TTS", "TextToSpeech.speak() returned ERROR.")
            return
        }
        try {
            deferred.await()
        } finally {
            pendingUtterances.remove(utteranceId)
        }
    }

    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        _isReady.value = false
    }
}

package com.assistant.gemini.sos

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import com.assistant.gemini.diagnostics.AppLogger
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Escalating alarm audio engine for [SosAlertActivity].
 *
 * Plays either a built-in synthesized emergency waveform (`SIREN_SWEEP`, `RAPID_STROBE_BEEP`,
 * `EMERGENCY_HORN`), the device default `SYSTEM_ALARM`, or a user-imported custom MP3/WAV/OGG file
 * on `USAGE_ALARM`, steadily ramping both track gain and device alarm volume from ~35% up to 100%
 * to wake a dazed or knocked-out rider.
 */
class SosAlarmAudioPlayer(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private var synthThread: Thread? = null
    @Volatile private var running = false
    @Volatile private var currentGain = 0.35f
    private var previousAlarmVolume: Int? = null

    fun start(
        sound: SosAlarmSound,
        customPath: String,
        initialGain: Float = 0.35f
    ) {
        stop()
        running = true
        currentGain = initialGain.coerceIn(0.25f, 1.0f)

        // Save current STREAM_ALARM volume so we can ramp it cleanly and restore on cancel
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            previousAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            applyStreamAlarmVolume(am, currentGain)
        }

        when (sound) {
            SosAlarmSound.CUSTOM_AUDIO -> {
                val file = File(customPath)
                if (customPath.isNotBlank() && file.exists() && file.length() > 0L) {
                    if (!startMediaPlayer(Uri.fromFile(file))) {
                        startSynthAlarm(SosAlarmSound.SIREN_SWEEP)
                    }
                } else {
                    startSynthAlarm(SosAlarmSound.SIREN_SWEEP)
                }
            }

            SosAlarmSound.SYSTEM_ALARM -> {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                if (uri == null || !startMediaPlayer(uri)) {
                    startSynthAlarm(SosAlarmSound.SIREN_SWEEP)
                }
            }

            SosAlarmSound.SIREN_SWEEP,
            SosAlarmSound.RAPID_STROBE_BEEP,
            SosAlarmSound.EMERGENCY_HORN -> {
                startSynthAlarm(sound)
            }
        }
    }

    /**
     * Smoothly escalates alarm loudness (`0.35f..1.0f`) as the SOS countdown progresses.
     */
    fun updateEscalation(fractionElapsed: Float) {
        val clamped = fractionElapsed.coerceIn(0f, 1f)
        val gain = (0.35f + clamped * 0.65f).coerceIn(0.35f, 1.0f)
        currentGain = gain
        runCatching { mediaPlayer?.setVolume(gain, gain) }
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            applyStreamAlarmVolume(am, gain)
        }
    }

    fun stop() {
        running = false
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        synthThread?.interrupt()
        synthThread = null

        previousAlarmVolume?.let { prev ->
            runCatching {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
            }
        }
        previousAlarmVolume = null
    }

    private fun applyStreamAlarmVolume(am: AudioManager, gain: Float) {
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        val targetVol = (maxVol * gain).roundToInt().coerceIn(1, maxVol)
        am.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)
    }

    private fun startMediaPlayer(uri: Uri): Boolean {
        return runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = true
                prepare()
                setVolume(currentGain, currentGain)
                start()
            }
            mediaPlayer = mp
            true
        }.onFailure { err ->
            AppLogger.warn("CrashSOS", "Custom/System alarm playback failed, falling back to siren: ${err.message}")
        }.getOrDefault(false)
    }

    private fun startSynthAlarm(sound: SosAlarmSound) {
        val thread = Thread({
            val sampleRate = 22_050
            val chunkSamples = sampleRate / 10 // 100ms chunks
            val pcm = ShortArray(chunkSamples)
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunkSamples * 2)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return@Thread

            try {
                track.play()
                var sampleIndex = 0L
                var phase = 0.0
                var phase2 = 0.0
                while (running && !Thread.currentThread().isInterrupted) {
                    val amp = (Short.MAX_VALUE * 0.90f * currentGain)
                    for (i in 0 until chunkSamples) {
                        val tSec = sampleIndex.toDouble() / sampleRate.toDouble()
                        val sample = when (sound) {
                            SosAlarmSound.SIREN_SWEEP -> {
                                // Urgent 700 Hz <-> 1650 Hz wailing siren every 1.1s
                                val cycle = (tSec % 1.1) / 1.1
                                val tri = if (cycle < 0.5) cycle * 2.0 else (1.0 - cycle) * 2.0
                                val freq = 700.0 + tri * 950.0
                                phase += 2.0 * PI * freq / sampleRate
                                sin(phase)
                            }

                            SosAlarmSound.RAPID_STROBE_BEEP -> {
                                // Sharp 2100 Hz piercing triple-beep strobe
                                val cycle = tSec % 0.60
                                val on = cycle < 0.14 || (cycle in 0.22..0.36)
                                phase += 2.0 * PI * 2100.0 / sampleRate
                                if (on) sin(phase) else 0.0
                            }

                            SosAlarmSound.EMERGENCY_HORN -> {
                                // Dual-tone high-low European/air emergency horn (660 Hz + 880 Hz)
                                val cycle = tSec % 0.90
                                val on = cycle < 0.65
                                phase += 2.0 * PI * 660.0 / sampleRate
                                phase2 += 2.0 * PI * 880.0 / sampleRate
                                if (on) (sin(phase) * 0.55 + sin(phase2) * 0.45) else 0.0
                            }

                            else -> {
                                phase += 2.0 * PI * 1200.0 / sampleRate
                                sin(phase)
                            }
                        }
                        pcm[i] = (sample * amp).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        sampleIndex++
                    }
                    track.write(pcm, 0, pcm.size)
                }
            } catch (_: InterruptedException) {
                // Expected on stop()
            } catch (e: Exception) {
                AppLogger.warn("CrashSOS", "Synth alarm stopped: ${e.message}")
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }, "SosAlarmSynthThread")
        synthThread = thread
        thread.start()
    }

    companion object {
        /**
         * Imports a user-selected MP3 / WAV / OGG audio file into app-private storage so the SOS
         * alarm works reliably offline without temporary SAF permission expiry.
         */
        fun importCustomAlarmAudio(context: Context, uri: Uri): Result<Pair<String, String>> = runCatching {
            val displayName = resolveDisplayName(context, uri).ifBlank { "custom_sos_alarm.mp3" }
            val ext = displayName.substringAfterLast('.', "mp3").lowercase().take(6)
            val dir = File(context.filesDir, "sos_alarm").apply { mkdirs() }
            val outFile = File(dir, "custom_sos_alarm.$ext")
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Could not open selected audio file." }
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            require(outFile.exists() && outFile.length() > 0L) { "Imported audio file was empty." }
            outFile.absolutePath to displayName
        }

        private fun resolveDisplayName(context: Context, uri: Uri): String {
            return runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull().orEmpty()
        }
    }
}

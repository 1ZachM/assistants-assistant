package com.assistant.gemini.sos

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.gesture.HandGestureCameraService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Full-screen, lockscreen-waking **Flashing Red Crash SOS Alert Activity**.
 *
 * Plays an ever-increasing alarm sound (built-in siren/horn, system alarm, or user MP3),
 * pulses device vibration, speaks escalating TTS countdown warnings to wake a dazed rider,
 * and requires deliberate 2-tap gloved-hand confirmation to cancel before dispatching SOS.
 */
class SosAlertActivity : ComponentActivity() {

    private lateinit var alarmPlayer: SosAlarmAudioPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Wake the screen and display directly over the lock screen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val app = application as AssistantApp
        val config = app.preferences.currentCrashSosConfig()
        val peakShockG = intent.getFloatExtra(EXTRA_PEAK_SHOCK_G, 0f)
        val peakGyroDegS = intent.getFloatExtra(EXTRA_PEAK_GYRO_DEG_S, 0f)
        val sourceLabel = intent.getStringExtra(EXTRA_SOURCE_LABEL).orEmpty().ifBlank { "Phone IMU" }
        val isTestDrill = intent.getBooleanExtra(EXTRA_TEST_DRILL, false)

        alarmPlayer = SosAlarmAudioPlayer(this)

        setContent {
            SosAlertScreen(
                app = app,
                config = config,
                peakShockG = peakShockG,
                peakGyroDegS = peakGyroDegS,
                sourceLabel = sourceLabel,
                isTestDrill = isTestDrill,
                alarmPlayer = alarmPlayer,
                onPulseVibrate = { pulseVibration() },
                onCancelSos = {
                    alarmPlayer.stop()
                    HandGestureCameraService.acknowledgeSosReset()
                    app.ttsManager.stop()
                    app.ttsManager.speak("S O S cancelled. Glad you are okay.")
                    finish()
                },
                onCloseAfterSent = {
                    alarmPlayer.stop()
                    HandGestureCameraService.acknowledgeSosReset()
                    finish()
                }
            )
        }
    }

    override fun onDestroy() {
        runCatching { alarmPlayer.stop() }
        super.onDestroy()
    }

    private fun pulseVibration() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(320L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(320L)
            }
        }
    }

    companion object {
        private const val EXTRA_PEAK_SHOCK_G = "extra_peak_shock_g"
        private const val EXTRA_PEAK_GYRO_DEG_S = "extra_peak_gyro_deg_s"
        private const val EXTRA_SOURCE_LABEL = "extra_source_label"
        private const val EXTRA_TEST_DRILL = "extra_test_drill"

        fun launch(
            context: Context,
            event: CrashSosTriggerEvent
        ) {
            val intent = Intent(context, SosAlertActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(EXTRA_PEAK_SHOCK_G, event.peakShockG)
                putExtra(EXTRA_PEAK_GYRO_DEG_S, event.peakGyroDegS)
                putExtra(EXTRA_SOURCE_LABEL, event.sourceLabel)
                putExtra(EXTRA_TEST_DRILL, event.isTestDrill)
            }
            context.startActivity(intent)
        }
    }
}

@Composable
private fun SosAlertScreen(
    app: AssistantApp,
    config: CrashSosConfig,
    peakShockG: Float,
    peakGyroDegS: Float,
    sourceLabel: String,
    isTestDrill: Boolean,
    alarmPlayer: SosAlarmAudioPlayer,
    onPulseVibrate: () -> Unit,
    onCancelSos: () -> Unit,
    onCloseAfterSent: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val totalSec = config.clampedCountdownSec
    var remainingSec by remember { mutableIntStateOf(totalSec) }
    var flashBright by remember { mutableStateOf(true) }
    var cancelArmed by remember { mutableStateOf(false) }
    var sosDispatched by remember { mutableStateOf(false) }
    var dispatchReport by remember { mutableStateOf<SosDispatchReport?>(null) }

    fun triggerDispatchNow() {
        if (sosDispatched) return
        sosDispatched = true
        if (isTestDrill) {
            alarmPlayer.stop()
            app.ttsManager.stop()
            app.ttsManager.speak("Safe S O S test drill complete. No emergency messages were sent.")
            dispatchReport = SosDispatchReport(
                messageBody = "SAFE TEST DRILL COMPLETE — No emergency SMS, Telegram, or Tasker messages were sent.",
                channelsAttempted = listOf("Test Drill Only"),
                channelsSucceeded = listOf("Test Drill Verified"),
                errors = emptyList()
            )
            return
        }
        alarmPlayer.updateEscalation(1.0f)
        app.ttsManager.stop()
        app.ttsManager.speak("Emergency S O S sent now. Help has been alerted with your location.")
        scope.launch {
            dispatchReport = SosDispatcher.dispatchSos(
                context = app,
                config = config,
                peakShockG = peakShockG,
                peakGyroDegS = peakGyroDegS
            )
        }
    }

    // Flashing bright red strobe loop (420ms)
    LaunchedEffect(sosDispatched) {
        while (true) {
            flashBright = !flashBright
            delay(if (sosDispatched) 750L else 420L)
        }
    }

    // Auto-reset 2-tap cancel confirmation after 4 seconds if rider doesn't confirm
    LaunchedEffect(cancelArmed) {
        if (cancelArmed) {
            delay(4_000L)
            cancelArmed = false
        }
    }

    // Escalating alarm + TTS verbal warnings + countdown loop
    LaunchedEffect(Unit) {
        alarmPlayer.start(
            sound = config.alarmSound,
            customPath = config.customAlarmPath,
            initialGain = 0.35f
        )
        val drillPrefix = if (isTestDrill) "Test drill. " else ""
        app.ttsManager.stop()
        app.ttsManager.speak(
            "${drillPrefix}Crash detected! Emergency S O S will be sent in $totalSec seconds. Tap cancel twice if you are okay!"
        )

        val halfwaySec = totalSec / 2
        while (remainingSec > 0 && !sosDispatched) {
            val elapsedFraction = (totalSec - remainingSec).toFloat() / totalSec.coerceAtLeast(1).toFloat()
            alarmPlayer.updateEscalation(elapsedFraction)
            onPulseVibrate()

            delay(1_000L)
            if (sosDispatched) break
            remainingSec = (remainingSec - 1).coerceAtLeast(0)

            when {
                remainingSec == 0 -> {
                    triggerDispatchNow()
                }
                remainingSec == halfwaySec && totalSec >= 24 && halfwaySec > 10 -> {
                    app.ttsManager.speak("Warning! Emergency S O S will be sent in $remainingSec seconds. Tap cancel if you are okay!")
                }
                remainingSec == 10 -> {
                    app.ttsManager.speak("Ten seconds until emergency S O S is sent! Wake up and tap cancel!")
                }
                remainingSec in 1..5 -> {
                    app.ttsManager.speak("$remainingSec")
                }
            }
        }
    }

    val bgColor = when {
        sosDispatched && isTestDrill -> Color(0xFF14532D)
        sosDispatched -> if (flashBright) Color(0xFFB91C1C) else Color(0xFF450A0A)
        flashBright -> Color(0xFFFF0000)
        else -> Color(0xFF7F0000)
    }

    val volumePct = (((0.35f + ((totalSec - remainingSec).toFloat() / totalSec.coerceAtLeast(1).toFloat()) * 0.65f) * 100f).toInt()).coerceIn(35, 100)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isTestDrill) {
                    Text(
                        text = "SAFE TEST DRILL — NO REAL SOS SENT",
                        color = Color.Black,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFFACC15))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                Text(
                    text = if (sosDispatched) "EMERGENCY SOS DISPATCHED" else "CRASH DETECTED — SOS",
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = 28.sp,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Impact: %.1fG · %.0f°/s (%s) · Alarm %d%%",
                        peakShockG,
                        peakGyroDegS,
                        sourceLabel,
                        volumePct
                    ),
                    color = Color.White.copy(alpha = 0.92f),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )
            }

            if (!sosDispatched) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "$remainingSec",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 112.sp
                    )
                    Text(
                        text = "SECONDS UNTIL SOS IS SENT",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center
                    )
                    LinearProgressIndicator(
                        progress = { (remainingSec.toFloat() / totalSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(6.dp)),
                        color = Color.White,
                        trackColor = Color.Black.copy(alpha = 0.35f)
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Gloved-hand friendly 2-tap confirmation button to stop SOS
                    Button(
                        onClick = {
                            if (cancelArmed) {
                                onCancelSos()
                            } else {
                                cancelArmed = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(86.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (cancelArmed) Color(0xFFFACC15) else Color.White,
                            contentColor = Color.Black
                        )
                    ) {
                        Text(
                            text = if (cancelArmed) {
                                "TAP AGAIN NOW TO CONFIRM CANCEL"
                            } else {
                                "I'M OKAY — STOP SOS"
                            },
                            fontWeight = FontWeight.Black,
                            fontSize = 20.sp,
                            textAlign = TextAlign.Center
                        )
                    }

                    OutlinedButton(
                        onClick = { triggerDispatchNow() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Text(
                            text = if (isTestDrill) "Finish Test Drill Now" else "SEND SOS IMMEDIATELY",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val rep = dispatchReport
                    if (rep == null) {
                        Text("Dispatching emergency SOS with GPS...", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    } else {
                        if (rep.channelsSucceeded.isNotEmpty()) {
                            Text(
                                text = "Sent via: ${rep.channelsSucceeded.joinToString(", ")}",
                                color = Color(0xFF86EFAC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                        if (rep.errors.isNotEmpty()) {
                            Text(
                                text = rep.errors.joinToString("\n"),
                                color = Color(0xFFFDE047),
                                fontSize = 13.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = rep.messageBody,
                            color = Color.White,
                            fontSize = 13.sp
                        )
                    }
                }

                Button(
                    onClick = onCloseAfterSent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                ) {
                    Text(
                        text = "SILENCE ALARM & CLOSE",
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp
                    )
                }
            }
        }
    }
}

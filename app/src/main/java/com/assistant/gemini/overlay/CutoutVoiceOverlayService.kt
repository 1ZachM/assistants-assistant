package com.assistant.gemini.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.MainActivity
import com.assistant.gemini.R
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.voice.VoiceOverlayState
import com.assistant.gemini.voice.VoiceSessionPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Dynamic oblong overlay pill centered cleanly around the top front-camera cutout!
 *
 * Visual feedback without ever stealing focus from the current app (`FLAG_NOT_FOCUSABLE`):
 * - **Green gentle waveform** when listening to your voice (driven by real mic RMS dB).
 * - **Blue / Red / Violet gentle waveform** when the assistant is speaking (TTS).
 * - **Amber shimmer** when thinking or running a tool.
 * - **Tap the pill** to interrupt TTS & speak immediately (long-press to open the main app).
 * - **Tap the "✕" button** on the right end to immediately kill the voice session & hide the pill.
 *
 * Also holds a lightweight `FOREGROUND_SERVICE_TYPE_MICROPHONE` notification while active so
 * Android 14–16 never revokes background mic access when moving between apps during conversation mode!
 */
class CutoutVoiceOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var pillContainer: LinearLayout? = null
    private var leftWaveform: CutoutWaveformView? = null
    private var rightWaveform: CutoutWaveformView? = null
    private var statusBadge: TextView? = null
    private var pillBackground: GradientDrawable? = null
    private var isCollecting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) {
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as AssistantApp
        startMicrophoneForegroundIfPossible()

        if (Settings.canDrawOverlays(this) && pillContainer == null) {
            attachCutoutPill(app)
        }

        if (!isCollecting) {
            isCollecting = true
            scope.launch {
                app.voiceController.overlayState.collect { st ->
                    updatePillVisuals(app, st)
                }
            }
        }

        _isRunning.value = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        leftWaveform?.stopAnimation()
        rightWaveform?.stopAnimation()
        pillContainer?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        pillContainer = null
        leftWaveform = null
        rightWaveform = null
        statusBadge = null
        scope.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun startMicrophoneForegroundIfPossible() {
        val notification = buildNotification()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            // Still allow overlay window to render even if Android restricted FGS promotion
            AppLogger.warn("CutoutPill", "Could not promote cutout service to mic FGS: ${err.message}")
        }
    }

    private fun attachCutoutPill(app: AssistantApp) {
        val dp = resources.displayMetrics.density
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val pillWidthPx = (242 * dp).toInt()
        val pillHeightPx = (38 * dp).toInt()
        val topOffsetPx = (6 * dp).toInt()

        val params = WindowManager.LayoutParams(
            pillWidthPx,
            pillHeightPx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = topOffsetPx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = pillHeightPx / 2f
            setColor(Color.parseColor("#EC0B1120"))
            setStroke((1.5f * dp).toInt().coerceAtLeast(2), Color.parseColor("#22C55E"))
        }
        pillBackground = bg

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            elevation = 12 * dp
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
        }

        // Left wing: gentle animated waveform (to the left of the front camera punch-hole)
        val leftWave = CutoutWaveformView(this, phaseOffset = 0f).apply {
            layoutParams = LinearLayout.LayoutParams((70 * dp).toInt(), (24 * dp).toInt())
        }
        leftWaveform = leftWave

        // Center cutout clearance zone (wraps the front camera lens cleanly; displays short status/countdown if needed)
        val centerSpacer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        val badge = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTextColor(Color.parseColor("#CBD5E1"))
            text = ""
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        statusBadge = badge
        centerSpacer.addView(badge)

        // Right wing: mirror waveform + crisp "✕" kill button
        val rightWave = CutoutWaveformView(this, phaseOffset = 1.8f).apply {
            layoutParams = LinearLayout.LayoutParams((44 * dp).toInt(), (24 * dp).toInt())
        }
        rightWaveform = rightWave

        val closeBtnBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#33EF4444"))
            setStroke((1 * dp).toInt().coerceAtLeast(1), Color.parseColor("#99EF4444"))
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(Color.parseColor("#FCA5A5"))
            background = closeBtnBg
            contentDescription = "Kill voice assistant service"
            layoutParams = LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt()).apply {
                marginStart = (6 * dp).toInt()
            }
            setOnClickListener {
                app.voiceController.killActiveSession()
            }
        }

        // Tap anywhere on the pill body (left/center/right wave) to interrupt TTS & speak immediately;
        // long-press to bring Assistant's Assistant forward if desired.
        val bodyClick = View.OnClickListener {
            app.voiceController.interruptAndListen()
        }
        val bodyLongClick = View.OnLongClickListener {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            runCatching { startActivity(openIntent) }
            true
        }
        leftWave.setOnClickListener(bodyClick)
        leftWave.setOnLongClickListener(bodyLongClick)
        centerSpacer.setOnClickListener(bodyClick)
        centerSpacer.setOnLongClickListener(bodyLongClick)
        rightWave.setOnClickListener(bodyClick)
        rightWave.setOnLongClickListener(bodyLongClick)

        container.addView(leftWave)
        container.addView(centerSpacer)
        container.addView(rightWave)
        container.addView(closeBtn)

        runCatching {
            windowManager.addView(container, params)
            pillContainer = container
            leftWave.startAnimation()
            rightWave.startAnimation()
            updatePillVisuals(app, app.voiceController.overlayState.value)
        }.onFailure { err ->
            AppLogger.error("CutoutPill", "Failed adding camera-cutout overlay pill: ${err.message}", err)
        }
    }

    private fun updatePillVisuals(app: AssistantApp, state: VoiceOverlayState) {
        val assistantColor = when (app.preferences.cutoutAssistantColor.uppercase()) {
            "RED" -> Color.parseColor("#F87171")
            "VIOLET", "PURPLE" -> Color.parseColor("#A78BFA")
            else -> Color.parseColor("#38BDF8") // Calm luminous sky-blue default
        }
        val listeningGreen = Color.parseColor("#22C55E")
        val thinkingAmber = Color.parseColor("#FBBF24")

        val activeColor = when (state.phase) {
            VoiceSessionPhase.LISTENING,
            VoiceSessionPhase.FOLLOW_UP -> listeningGreen
            VoiceSessionPhase.SPEAKING -> assistantColor
            VoiceSessionPhase.THINKING -> thinkingAmber
            VoiceSessionPhase.IDLE -> Color.parseColor("#64748B")
        }

        val dp = resources.displayMetrics.density
        pillBackground?.setStroke((1.5f * dp).toInt().coerceAtLeast(2), activeColor)

        val targetAmplitude = when {
            state.isPreview -> 0.65f
            state.phase == VoiceSessionPhase.LISTENING || state.phase == VoiceSessionPhase.FOLLOW_UP -> {
                // Smoothly scale mic RMS (0..12 dB) while keeping a gentle visible breathing wave
                (0.28f + (state.rmsDb / 10f) * 0.72f).coerceIn(0.26f, 1.0f)
            }
            state.phase == VoiceSessionPhase.SPEAKING -> 0.78f
            state.phase == VoiceSessionPhase.THINKING -> 0.36f
            else -> 0.14f
        }

        val waveSpeed = when (state.phase) {
            VoiceSessionPhase.SPEAKING -> 1.35f
            VoiceSessionPhase.LISTENING,
            VoiceSessionPhase.FOLLOW_UP -> 1.0f
            VoiceSessionPhase.THINKING -> 0.85f
            VoiceSessionPhase.IDLE -> 0.5f
        }

        leftWaveform?.updateStyle(color = activeColor, amplitude = targetAmplitude, speed = waveSpeed)
        rightWaveform?.updateStyle(color = activeColor, amplitude = targetAmplitude * 0.9f, speed = waveSpeed)

        // Keep center clean over camera lens; only show tiny badge when needed
        statusBadge?.text = when {
            state.isPreview -> ""
            state.phase == VoiceSessionPhase.FOLLOW_UP && state.followUpRemainingSec > 0 -> ""
            else -> ""
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Background Voice Pill",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps voice conversation active in the background over other apps."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CutoutVoiceOverlayService::class.java).apply { action = ACTION_HIDE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Assistant voice active in background")
            .setContentText("Tap X on the top camera pill to stop listening")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_stop, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "cutout_voice_overlay_channel"
        private const val NOTIFICATION_ID = 4108
        private const val ACTION_HIDE = "com.assistant.gemini.overlay.ACTION_HIDE_CUTOUT_PILL"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun ensureShown(context: Context) {
            val intent = Intent(context, CutoutVoiceOverlayService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                // Fallback to regular service start if FGS from background is restricted
                runCatching { context.startService(intent) }
            }
        }

        fun hide(context: Context) {
            if (!_isRunning.value) return
            runCatching {
                context.stopService(Intent(context, CutoutVoiceOverlayService::class.java))
            }
        }
    }
}

/**
 * Lightweight 60fps-capable gentle vertical waveform view rendered directly onto Canvas inside
 * the camera-cutout oblong pill (zero Compose overhead in a WindowManager overlay).
 */
private class CutoutWaveformView(
    context: Context,
    private val phaseOffset: Float = 0f
) : View(context) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#22C55E")
    }
    private val barRect = RectF()
    private var phase = phaseOffset
    private var targetAmplitude = 0.35f
    private var smoothedAmplitude = 0.35f
    private var speedMultiplier = 1.0f
    private var animator: ValueAnimator? = null

    fun updateStyle(color: Int, amplitude: Float, speed: Float) {
        barPaint.color = color
        targetAmplitude = amplitude.coerceIn(0.12f, 1.0f)
        speedMultiplier = speed.coerceIn(0.4f, 2.0f)
    }

    fun startAnimation() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase += 0.14f * speedMultiplier
                smoothedAmplitude += (targetAmplitude - smoothedAmplitude) * 0.22f
                invalidate()
            }
            start()
        }
    }

    fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barCount = if (w > h * 2.2f) 7 else 5
        val spacing = w / (barCount * 2f)
        val barWidth = (spacing * 1.15f).coerceAtLeast(3f)
        val step = w / barCount
        val centerY = h / 2f
        val minH = h * 0.18f
        val maxH = h * 0.88f

        for (i in 0 until barCount) {
            val normPos = (i.toFloat() / (barCount - 1).coerceAtLeast(1)) * 2f - 1f // -1..1
            val envelope = (1f - normPos * normPos * 0.45f) // Tapered gentle edges
            val wave1 = (sin((phase + i * 0.85f).toDouble()).toFloat() + 1f) * 0.5f
            val wave2 = (sin((phase * 0.65f - i * 0.55f).toDouble()).toFloat() + 1f) * 0.5f
            val combined = (wave1 * 0.65f + wave2 * 0.35f) * envelope * smoothedAmplitude
            val barH = (minH + (maxH - minH) * combined).coerceIn(minH, maxH)
            val cx = step * (i + 0.5f)
            barRect.set(
                cx - barWidth / 2f,
                centerY - barH / 2f,
                cx + barWidth / 2f,
                centerY + barH / 2f
            )
            val radius = barWidth / 2f
            canvas.drawRoundRect(barRect, radius, radius, barPaint)
        }
    }
}

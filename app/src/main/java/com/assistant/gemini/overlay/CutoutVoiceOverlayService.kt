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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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
import kotlin.math.abs
import kotlin.math.sin

/**
 * Dynamic re-sizeable oblong overlay pill positioned cleanly around (or just beneath) the top
 * front-camera cutout!
 *
 * Visual & interactive features without ever stealing focus (`FLAG_NOT_FOCUSABLE`):
 * - **Live re-sizeable** Width, Height, Top Offset (Y), and Camera Center Gap via Settings sliders
 *   OR vertical drag right on the pill!
 * - **Green gentle waveform** when listening to your voice (driven by live mic RMS dB).
 * - **Blue / Red / Violet gentle waveform** when the assistant is speaking (TTS).
 * - **Generous, rock-solid "✕" stop button** on the right end that kills the active voice session
 *   and dismisses the pill immediately on tap.
 * - **Tap the waveform** to interrupt TTS & speak immediately; **long-press** to bring the app forward.
 */
class CutoutVoiceOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var pillContainer: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var leftWaveform: CutoutWaveformView? = null
    private var centerSpacer: FrameLayout? = null
    private var rightWaveform: CutoutWaveformView? = null
    private var closeButton: TextView? = null
    private var pillBackground: GradientDrawable? = null
    private var isCollecting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) {
            stopSelf()
            return START_NOT_STICKY
        }

        activeInstance = this
        val app = application as AssistantApp
        startMicrophoneForegroundIfPossible()

        if (Settings.canDrawOverlays(this)) {
            if (pillContainer == null) {
                attachCutoutPill(app)
            } else {
                applyLayoutFromPreferences(app)
            }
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

    internal fun detachViewNow() {
        leftWaveform?.stopAnimation()
        rightWaveform?.stopAnimation()
        pillContainer?.let { view ->
            view.visibility = View.GONE
            runCatching { windowManager.removeViewImmediate(view) }
                .onFailure { runCatching { windowManager.removeView(view) } }
        }
        pillContainer = null
        pillParams = null
        leftWaveform = null
        centerSpacer = null
        rightWaveform = null
        closeButton = null
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        detachViewNow()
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

        val widthPx = (app.preferences.cutoutPillWidthDp * dp).toInt()
        val heightPx = (app.preferences.cutoutPillHeightDp * dp).toInt()
        val topOffsetPx = (app.preferences.cutoutPillTopOffsetDp * dp).toInt()

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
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
        pillParams = params

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = heightPx / 2f
            setColor(Color.parseColor("#EC0B1120"))
            setStroke((1.8f * dp).toInt().coerceAtLeast(2), Color.parseColor("#22C55E"))
        }
        pillBackground = bg

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            elevation = 12 * dp
            setPadding((10 * dp).toInt(), (3 * dp).toInt(), (4 * dp).toInt(), (3 * dp).toInt())
        }

        // Left wing: gentle animated waveform
        val leftWave = CutoutWaveformView(this, phaseOffset = 0f).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
        }
        leftWaveform = leftWave

        // Center cutout clearance zone (also acts as vertical drag handle!)
        val spacer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                (app.preferences.cutoutPillCenterGapDp * dp).toInt(),
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
        centerSpacer = spacer

        // Right wing: mirror waveform
        val rightWave = CutoutWaveformView(this, phaseOffset = 1.8f).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f)
        }
        rightWaveform = rightWave

        // Generous, high-contrast "✕" stop button that is ALWAYS tappable
        val closePx = (heightPx - (6 * dp).toInt()).coerceIn((34 * dp).toInt(), (56 * dp).toInt())
        val closeBtnBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#CCDC2626"))
            setStroke((1.5f * dp).toInt().coerceAtLeast(2), Color.parseColor("#FCA5A5"))
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            background = closeBtnBg
            isClickable = true
            isFocusable = false
            contentDescription = "Stop voice assistant"
            layoutParams = LinearLayout.LayoutParams(closePx, closePx).apply {
                marginStart = (6 * dp).toInt()
            }
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        detachViewNow()
                        app.voiceController.killActiveSession()
                        true
                    }
                    else -> true
                }
            }
        }
        closeButton = closeBtn

        // Attach tap (interrupt/listen), long-press (open app), and vertical drag (reposition Y) to pill body
        attachInteractiveBodyTouch(app, leftWave, dp)
        attachInteractiveBodyTouch(app, spacer, dp)
        attachInteractiveBodyTouch(app, rightWave, dp)

        container.addView(leftWave)
        container.addView(spacer)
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

    private fun attachInteractiveBodyTouch(app: AssistantApp, view: View, dp: Float) {
        val touchSlop = 10 * dp
        val handler = Handler(Looper.getMainLooper())
        var startY = 0
        var touchStartY = 0f
        var touchStartX = 0f
        var dragged = false
        var longPressed = false

        val longPressRunnable = Runnable {
            longPressed = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            runCatching { startActivity(openIntent) }
        }

        view.setOnTouchListener { _, event ->
            val params = pillParams ?: return@setOnTouchListener false
            val container = pillContainer ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = params.y
                    touchStartY = event.rawY
                    touchStartX = event.rawX
                    dragged = false
                    longPressed = false
                    handler.postDelayed(longPressRunnable, 550L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - touchStartY
                    val dx = event.rawX - touchStartX
                    if (abs(dy) > touchSlop || abs(dx) > touchSlop) {
                        handler.removeCallbacks(longPressRunnable)
                        dragged = true
                    }
                    if (dragged) {
                        val maxYPx = (120 * dp).toInt()
                        params.y = (startY + dy).toInt().coerceIn(0, maxYPx)
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (dragged) {
                        val savedDp = (params.y / dp).toInt().coerceIn(0, 120)
                        app.preferences.cutoutPillTopOffsetDp = savedDp
                    } else if (!longPressed) {
                        app.voiceController.interruptAndListen()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    true
                }
                else -> false
            }
        }
    }

    internal fun applyLayoutFromPreferences(app: AssistantApp) {
        val container = pillContainer ?: return
        val params = pillParams ?: return
        val dp = resources.displayMetrics.density
        val widthPx = (app.preferences.cutoutPillWidthDp * dp).toInt()
        val heightPx = (app.preferences.cutoutPillHeightDp * dp).toInt()
        val topOffsetPx = (app.preferences.cutoutPillTopOffsetDp * dp).toInt()
        val gapPx = (app.preferences.cutoutPillCenterGapDp * dp).toInt()

        params.width = widthPx
        params.height = heightPx
        params.y = topOffsetPx
        pillBackground?.cornerRadius = heightPx / 2f

        centerSpacer?.layoutParams = LinearLayout.LayoutParams(
            gapPx,
            LinearLayout.LayoutParams.MATCH_PARENT
        )

        val closePx = (heightPx - (6 * dp).toInt()).coerceIn((34 * dp).toInt(), (56 * dp).toInt())
        closeButton?.layoutParams = LinearLayout.LayoutParams(closePx, closePx).apply {
            marginStart = (6 * dp).toInt()
        }
        closeButton?.setTextSize(TypedValue.COMPLEX_UNIT_SP, (app.preferences.cutoutPillHeightDp * 0.33f).coerceIn(13f, 20f))

        runCatching {
            windowManager.updateViewLayout(container, params)
            container.requestLayout()
        }
        updatePillVisuals(app, app.voiceController.overlayState.value)
    }

    private fun updatePillVisuals(app: AssistantApp, state: VoiceOverlayState) {
        val assistantColor = when (app.preferences.cutoutAssistantColor.uppercase()) {
            "RED" -> Color.parseColor("#F87171")
            "VIOLET", "PURPLE" -> Color.parseColor("#A78BFA")
            else -> Color.parseColor("#38BDF8")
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
        pillBackground?.setStroke((1.8f * dp).toInt().coerceAtLeast(2), activeColor)

        val targetAmplitude = when {
            state.isPreview -> 0.65f
            state.phase == VoiceSessionPhase.LISTENING || state.phase == VoiceSessionPhase.FOLLOW_UP -> {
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
            .setContentText("Tap ✕ on the top voice pill to stop listening")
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

        @Volatile
        private var activeInstance: CutoutVoiceOverlayService? = null
        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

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
                runCatching { context.startService(intent) }
            }
        }

        fun refreshLiveLayout(context: Context) {
            val app = context.applicationContext as? AssistantApp ?: return
            mainHandler.post {
                activeInstance?.applyLayoutFromPreferences(app)
            }
        }

        fun dismissImmediately(context: Context) {
            val doDetach = Runnable {
                activeInstance?.detachViewNow()
                activeInstance?.stopSelf()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                doDetach.run()
            } else {
                mainHandler.post(doDetach)
            }
            _isRunning.value = false
            runCatching {
                context.stopService(Intent(context, CutoutVoiceOverlayService::class.java))
            }
        }

        fun hide(context: Context) {
            if (!_isRunning.value && activeInstance == null) return
            dismissImmediately(context)
        }
    }
}

/**
 * Lightweight 60fps-capable gentle vertical waveform view rendered directly onto Canvas inside
 * the camera-cutout oblong pill.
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

        val barCount = if (w > h * 1.9f) 7 else 5
        val spacing = w / (barCount * 2f)
        val barWidth = (spacing * 1.15f).coerceAtLeast(3f)
        val step = w / barCount
        val centerY = h / 2f
        val minH = h * 0.16f
        val maxH = h * 0.72f

        for (i in 0 until barCount) {
            val normPos = (i.toFloat() / (barCount - 1).coerceAtLeast(1)) * 2f - 1f
            val envelope = (1f - normPos * normPos * 0.45f)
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

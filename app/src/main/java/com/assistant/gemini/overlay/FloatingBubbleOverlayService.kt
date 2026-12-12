package com.assistant.gemini.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.MainActivity
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.gesture.HandGestureCameraService
import com.assistant.gemini.trigger.TriggerCoordinator
import com.assistant.gemini.trigger.WakeWordForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class FloatingBubbleFeature(
    val id: String,
    val title: String,
    val shortLabel: String,
    val description: String
) {
    BRING_FORWARD(
        id = "BRING_FORWARD",
        title = "Bring App Forward",
        shortLabel = "App",
        description = "One-tap bubble to bring Assistant's Assistant straight to the foreground over any app."
    ),
    QUICK_MIC(
        id = "QUICK_MIC",
        title = "Quick Voice Mic",
        shortLabel = "Mic",
        description = "Starts voice command listening immediately from any screen."
    ),
    WAKE_TOGGLE(
        id = "WAKE_TOGGLE",
        title = "Wake Word On/Off",
        shortLabel = "Wake",
        description = "Live Wake On/Off status indicator; tap to toggle hands-free wake phrase listening."
    ),
    GESTURE_TOGGLE(
        id = "GESTURE_TOGGLE",
        title = "Hand Gestures On/Off",
        shortLabel = "Hand",
        description = "Live front-camera hand-motion status (fast charger only); tap to toggle on/off."
    ),
    FLASHLIGHT(
        id = "FLASHLIGHT",
        title = "Flashlight Toggle",
        shortLabel = "Torch",
        description = "Instant camera flashlight toggle from any screen."
    ),
    MUTE_TTS(
        id = "MUTE_TTS",
        title = "Mute / Stop Speech",
        shortLabel = "Mute",
        description = "Immediately stops assistant voice playback or active listening."
    )
}

/**
 * Displays individually movable floating control bubbles over other apps (`SYSTEM_ALERT_WINDOW`)
 * so Assistant's Assistant can run in the background while keeping quick controls (Bring App
 * Forward, Wake On/Off, Hand Gestures On/Off, Mic, Torch, Mute) accessible anywhere on screen.
 */
class FloatingBubbleOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private val bubbleViews = linkedMapOf<FloatingBubbleFeature, TextView>()
    private var torchEnabled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!canDrawOverlays(this)) {
            AppLogger.warn("Overlay", "Overlay permission not granted; stopping FloatingBubbleOverlayService.")
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as AssistantApp
        val enabledIds = app.preferences.enabledFloatingBubbles
        val desired = FloatingBubbleFeature.entries.filter { it.id in enabledIds }

        if (desired.isEmpty() || !app.preferences.floatingBubblesEnabled) {
            removeAllBubbles()
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        syncBubbles(app, desired)
        _isRunning.value = true

        // Keep Wake & Gesture bubbles visually synced with live service state
        scope.launch {
            WakeWordForegroundService.isRunning.collect { running ->
                bubbleViews[FloatingBubbleFeature.WAKE_TOGGLE]?.let { view ->
                    styleBubble(
                        view = view,
                        text = if (running) "Wake\nON" else "Wake\nOFF",
                        active = running,
                        accentHex = if (running) "#10B981" else "#475569"
                    )
                }
            }
        }
        scope.launch {
            HandGestureCameraService.state.collect { gs ->
                bubbleViews[FloatingBubbleFeature.GESTURE_TOGGLE]?.let { view ->
                    val label = when {
                        gs.isCameraActive -> "Hand\nON"
                        gs.isServiceEnabled -> "Hand\nWAIT"
                        else -> "Hand\nOFF"
                    }
                    val color = when {
                        gs.isCameraActive -> "#10B981"
                        gs.isServiceEnabled -> "#F59E0B"
                        else -> "#475569"
                    }
                    styleBubble(view = view, text = label, active = gs.isServiceEnabled, accentHex = color)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        removeAllBubbles()
        scope.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun syncBubbles(app: AssistantApp, desired: List<FloatingBubbleFeature>) {
        // Remove bubbles that were unchecked in Settings
        val toRemove = bubbleViews.keys.filter { it !in desired }
        toRemove.forEach { feat ->
            bubbleViews.remove(feat)?.let { view ->
                runCatching { windowManager.removeView(view) }
            }
        }

        val dp = resources.displayMetrics.density
        val bubblePx = (56 * dp).toInt()
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        desired.forEachIndexed { index, feature ->
            if (feature in bubbleViews) return@forEachIndexed

            val defaultX = (16 * dp).toInt()
            val defaultY = ((140 + index * 68) * dp).toInt()
            val (savedX, savedY) = app.preferences.getBubblePosition(feature.id, defaultX, defaultY)

            val params = WindowManager.LayoutParams(
                bubblePx,
                bubblePx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = savedX
                y = savedY
            }

            val bubble = TextView(this).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(Color.WHITE)
                elevation = 8 * dp
            }

            applyInitialBubbleStyle(bubble, feature)
            attachDragAndClickHandler(app, bubble, params, feature, dp)

            runCatching {
                windowManager.addView(bubble, params)
                bubbleViews[feature] = bubble
            }.onFailure { err ->
                AppLogger.error("Overlay", "Failed adding floating bubble ${feature.id}: ${err.message}", err)
            }
        }
    }

    private fun applyInitialBubbleStyle(view: TextView, feature: FloatingBubbleFeature) {
        when (feature) {
            FloatingBubbleFeature.BRING_FORWARD ->
                styleBubble(view, "Open\nApp", active = true, accentHex = "#0284C7")

            FloatingBubbleFeature.QUICK_MIC ->
                styleBubble(view, "Mic", active = true, accentHex = "#2563EB")

            FloatingBubbleFeature.WAKE_TOGGLE -> {
                val running = WakeWordForegroundService.isRunning.value
                styleBubble(
                    view,
                    if (running) "Wake\nON" else "Wake\nOFF",
                    active = running,
                    accentHex = if (running) "#10B981" else "#475569"
                )
            }

            FloatingBubbleFeature.GESTURE_TOGGLE -> {
                val gs = HandGestureCameraService.state.value
                styleBubble(
                    view,
                    when {
                        gs.isCameraActive -> "Hand\nON"
                        gs.isServiceEnabled -> "Hand\nWAIT"
                        else -> "Hand\nOFF"
                    },
                    active = gs.isServiceEnabled,
                    accentHex = when {
                        gs.isCameraActive -> "#10B981"
                        gs.isServiceEnabled -> "#F59E0B"
                        else -> "#475569"
                    }
                )
            }

            FloatingBubbleFeature.FLASHLIGHT ->
                styleBubble(view, if (torchEnabled) "Torch\nON" else "Torch", active = torchEnabled, accentHex = if (torchEnabled) "#F59E0B" else "#475569")

            FloatingBubbleFeature.MUTE_TTS ->
                styleBubble(view, "Mute", active = false, accentHex = "#DC2626")
        }
    }

    private fun styleBubble(view: TextView, text: String, active: Boolean, accentHex: String) {
        view.text = text
        val dp = resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(accentHex))
            alpha = if (active) 235 else 200
            setStroke((2 * dp).toInt(), Color.parseColor("#E2E8F0"))
        }
        view.background = bg
    }

    private fun attachDragAndClickHandler(
        app: AssistantApp,
        view: TextView,
        params: WindowManager.LayoutParams,
        feature: FloatingBubbleFeature,
        dp: Float
    ) {
        val touchSlop = (10 * dp)
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                    }
                    if (moved) {
                        params.x = (initialX + dx).toInt()
                        params.y = (initialY + dy).toInt()
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        app.preferences.saveBubblePosition(feature.id, params.x, params.y)
                    } else {
                        onBubbleTapped(app, feature, view)
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun onBubbleTapped(app: AssistantApp, feature: FloatingBubbleFeature, view: TextView) {
        when (feature) {
            FloatingBubbleFeature.BRING_FORWARD -> {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                runCatching { startActivity(intent) }
            }

            FloatingBubbleFeature.QUICK_MIC -> {
                app.ttsManager.stop()
                TriggerCoordinator.fireVoiceTrigger(
                    context = this,
                    preferences = app.preferences,
                    source = "floating_bubble:mic"
                )
            }

            FloatingBubbleFeature.WAKE_TOGGLE -> {
                val next = !WakeWordForegroundService.isRunning.value
                app.preferences.wakeWordEnabled = next
                app.syncWakeWordService()
            }

            FloatingBubbleFeature.GESTURE_TOGGLE -> {
                val next = !HandGestureCameraService.state.value.isServiceEnabled
                app.preferences.handGestureEnabled = next
                app.syncHandGestureService()
            }

            FloatingBubbleFeature.FLASHLIGHT -> {
                toggleFlashlight()
                styleBubble(
                    view,
                    if (torchEnabled) "Torch\nON" else "Torch",
                    active = torchEnabled,
                    accentHex = if (torchEnabled) "#F59E0B" else "#475569"
                )
            }

            FloatingBubbleFeature.MUTE_TTS -> {
                app.ttsManager.stop()
                app.speechManager.cancel()
            }
        }
    }

    private fun toggleFlashlight() {
        runCatching {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cid ->
                val chars = cm.getCameraCharacteristics(cid)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: return
            torchEnabled = !torchEnabled
            cm.setTorchMode(id, torchEnabled)
        }
    }

    private fun removeAllBubbles() {
        bubbleViews.values.forEach { view ->
            runCatching { windowManager.removeView(view) }
        }
        bubbleViews.clear()
    }

    companion object {
        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun openOverlayPermissionSettings(context: Context) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
            }
        }

        fun sync(context: Context, enabled: Boolean, selectedBubbles: Set<String>) {
            val intent = Intent(context, FloatingBubbleOverlayService::class.java)
            if (enabled && selectedBubbles.isNotEmpty() && canDrawOverlays(context)) {
                runCatching { context.startService(intent) }
            } else {
                _isRunning.value = false
                runCatching { context.stopService(intent) }
            }
        }
    }
}

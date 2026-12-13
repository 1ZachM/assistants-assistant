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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.MainActivity
import com.assistant.gemini.data.AppPreferences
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
        description = "Starts background voice command listening immediately from any screen."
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
        description = "Live front-camera gesture status; tap to toggle on/off."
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
 * Displays individually movable, re-sizeable, and individually color-customizable floating control
 * bubbles over other apps (`SYSTEM_ALERT_WINDOW`).
 *
 * - **Tap** a bubble to run its action.
 * - **Drag** a bubble to reposition it anywhere on screen.
 * - **Long-press** (~0.5s hold) ANY bubble to open a live floating Size & Color Slider customizer
 *   right on screen!
 */
class FloatingBubbleOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private val bubbleViews = linkedMapOf<FloatingBubbleFeature, TextView>()
    private val bubbleParams = linkedMapOf<FloatingBubbleFeature, WindowManager.LayoutParams>()
    private var customizerOverlayView: View? = null
    private var isCollecting = false
    private var torchEnabled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!canDrawOverlays(this)) {
            AppLogger.warn("Overlay", "Overlay permission not granted; stopping FloatingBubbleOverlayService.")
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        activeInstance = this
        val app = application as AssistantApp
        val enabledIds = app.preferences.enabledFloatingBubbles
        val desired = FloatingBubbleFeature.entries.filter { it.id in enabledIds }

        if (desired.isEmpty() || !app.preferences.floatingBubblesEnabled) {
            dismissCustomizerOverlay()
            removeAllBubbles()
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        syncBubbles(app, desired)
        _isRunning.value = true

        // Optional direct request from Settings to open the live customizer for a specific bubble
        val customizeFeatureId = intent?.getStringExtra(EXTRA_CUSTOMIZE_BUBBLE_ID)
        if (!customizeFeatureId.isNullOrBlank()) {
            FloatingBubbleFeature.entries.firstOrNull { it.id == customizeFeatureId }?.let { feat ->
                if (feat in bubbleViews) {
                    showBubbleCustomizerOverlay(app, feat)
                }
            }
        }

        if (!isCollecting) {
            isCollecting = true
            scope.launch {
                WakeWordForegroundService.isRunning.collect {
                    refreshBubbleVisual(app, FloatingBubbleFeature.WAKE_TOGGLE)
                }
            }
            scope.launch {
                HandGestureCameraService.state.collect {
                    refreshBubbleVisual(app, FloatingBubbleFeature.GESTURE_TOGGLE)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        dismissCustomizerOverlay()
        removeAllBubbles()
        scope.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun overlayWindowType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    private fun syncBubbles(app: AssistantApp, desired: List<FloatingBubbleFeature>) {
        // Remove bubbles that were unchecked in Settings
        val toRemove = bubbleViews.keys.filter { it !in desired }
        toRemove.forEach { feat ->
            bubbleViews.remove(feat)?.let { view ->
                runCatching { windowManager.removeView(view) }
            }
            bubbleParams.remove(feat)
        }

        val dp = resources.displayMetrics.density
        val overlayType = overlayWindowType()

        desired.forEachIndexed { index, feature ->
            if (feature in bubbleViews) {
                refreshBubbleVisual(app, feature)
                return@forEachIndexed
            }

            val sizeDp = app.preferences.getBubbleSizeDp(feature.id)
            val bubblePx = (sizeDp * dp).toInt()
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, computeTextSp(sizeDp))
                setTextColor(Color.WHITE)
                elevation = 8 * dp
            }

            bubbleViews[feature] = bubble
            bubbleParams[feature] = params
            refreshBubbleVisual(app, feature)
            attachDragAndClickHandler(app, bubble, params, feature, dp)

            runCatching {
                windowManager.addView(bubble, params)
            }.onFailure { err ->
                bubbleViews.remove(feature)
                bubbleParams.remove(feature)
                AppLogger.error("Overlay", "Failed adding floating bubble ${feature.id}: ${err.message}", err)
            }
        }
    }

    internal fun refreshBubbleVisual(app: AssistantApp, feature: FloatingBubbleFeature) {
        val view = bubbleViews[feature] ?: return
        val params = bubbleParams[feature]
        val dp = resources.displayMetrics.density
        val sizeDp = app.preferences.getBubbleSizeDp(feature.id)
        val sizePx = (sizeDp * dp).toInt()

        if (params != null && (params.width != sizePx || params.height != sizePx)) {
            params.width = sizePx
            params.height = sizePx
            runCatching { windowManager.updateViewLayout(view, params) }
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, computeTextSp(sizeDp))

        val (label, active, defaultHex) = resolveDefaultBubbleAppearance(feature)
        val customColor = app.preferences.getBubbleColorArgb(feature.id)
        val fillColor = customColor ?: Color.parseColor(defaultHex)
        val alphaPct = app.preferences.getBubbleAlphaPercent(feature.id)
        val effectiveAlpha = ((alphaPct / 100f) * (if (active || customColor != null) 255f else 220f))
            .toInt()
            .coerceIn(95, 255)

        view.text = label
        view.setTextColor(contrastTextColorFor(fillColor))
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            alpha = effectiveAlpha
            setStroke((2 * dp).toInt(), Color.parseColor("#E2E8F0"))
        }
        view.background = bg
    }

    private fun resolveDefaultBubbleAppearance(feature: FloatingBubbleFeature): Triple<String, Boolean, String> =
        when (feature) {
            FloatingBubbleFeature.BRING_FORWARD ->
                Triple("Open\nApp", true, "#0284C7")

            FloatingBubbleFeature.QUICK_MIC ->
                Triple("Mic", true, "#2563EB")

            FloatingBubbleFeature.WAKE_TOGGLE -> {
                val running = WakeWordForegroundService.isRunning.value
                Triple(
                    if (running) "Wake\nON" else "Wake\nOFF",
                    running,
                    if (running) "#10B981" else "#475569"
                )
            }

            FloatingBubbleFeature.GESTURE_TOGGLE -> {
                val gs = HandGestureCameraService.state.value
                Triple(
                    when {
                        gs.isCameraActive -> "Hand\nON"
                        gs.isServiceEnabled -> "Hand\nWAIT"
                        else -> "Hand\nOFF"
                    },
                    gs.isServiceEnabled,
                    when {
                        gs.isCameraActive -> "#10B981"
                        gs.isServiceEnabled -> "#F59E0B"
                        else -> "#475569"
                    }
                )
            }

            FloatingBubbleFeature.FLASHLIGHT ->
                Triple(
                    if (torchEnabled) "Torch\nON" else "Torch",
                    torchEnabled,
                    if (torchEnabled) "#F59E0B" else "#475569"
                )

            FloatingBubbleFeature.MUTE_TTS ->
                Triple("Mute", false, "#DC2626")
        }

    private fun attachDragAndClickHandler(
        app: AssistantApp,
        view: TextView,
        params: WindowManager.LayoutParams,
        feature: FloatingBubbleFeature,
        dp: Float
    ) {
        val touchSlop = (10 * dp)
        val handler = Handler(Looper.getMainLooper())
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false
        var longPressed = false

        val longPressRunnable = Runnable {
            longPressed = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showBubbleCustomizerOverlay(app, feature)
        }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    longPressed = false
                    handler.postDelayed(longPressRunnable, 500L)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        handler.removeCallbacks(longPressRunnable)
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
                    handler.removeCallbacks(longPressRunnable)
                    if (moved) {
                        app.preferences.saveBubblePosition(feature.id, params.x, params.y)
                    } else if (!longPressed) {
                        onBubbleTapped(app, feature)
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

    /**
     * Floating live Size & Color customizer shown directly over any screen when the user
     * long-presses a floating bubble (or taps Customize in Settings).
     */
    internal fun showBubbleCustomizerOverlay(app: AssistantApp, feature: FloatingBubbleFeature) {
        dismissCustomizerOverlay()
        val dp = resources.displayMetrics.density
        val defaultHex = resolveDefaultBubbleAppearance(feature).third
        val initialColor = app.preferences.getBubbleColorArgb(feature.id) ?: Color.parseColor(defaultHex)
        val hsv = FloatArray(3)
        Color.colorToHSV(initialColor, hsv)
        var currentHue = hsv[0]
        var currentSat = hsv[1]
        var currentVal = hsv[2].coerceAtLeast(0.2f)
        var currentSizeDp = app.preferences.getBubbleSizeDp(feature.id)
        var currentAlphaPct = app.preferences.getBubbleAlphaPercent(feature.id)

        val panelBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 18 * dp
            setColor(Color.parseColor("#F20F172A"))
            setStroke((1.5f * dp).toInt().coerceAtLeast(2), Color.parseColor("#475569"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            elevation = 16 * dp
            setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (14 * dp).toInt())
        }

        // Header row with title + live color swatch preview
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatchView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams((22 * dp).toInt(), (22 * dp).toInt()).apply {
                marginEnd = (10 * dp).toInt()
            }
        }
        val titleView = TextView(this).apply {
            text = "Customize: ${feature.title}"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(swatchView)
        headerRow.addView(titleView)
        root.addView(headerRow)

        fun updateSwatch(color: Int) {
            swatchView.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke((1.5f * dp).toInt().coerceAtLeast(2), Color.WHITE)
            }
        }
        updateSwatch(initialColor)

        fun applyLiveColorFromHsv() {
            val rgb = Color.HSVToColor(floatArrayOf(currentHue, currentSat, currentVal))
            app.preferences.saveBubbleColorArgb(feature.id, rgb)
            updateSwatch(rgb)
            refreshBubbleVisual(app, feature)
        }

        // Helper to build a clean labeled SeekBar row
        fun addSliderRow(
            labelPrefix: String,
            max: Int,
            initialProgress: Int,
            formatter: (Int) -> String,
            onChange: (Int) -> Unit
        ): Pair<TextView, SeekBar> {
            val label = TextView(this).apply {
                text = "$labelPrefix: ${formatter(initialProgress)}"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, (8 * dp).toInt(), 0, (2 * dp).toInt())
            }
            val bar = SeekBar(this).apply {
                this.max = max
                this.progress = initialProgress.coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        label.text = "$labelPrefix: ${formatter(progress)}"
                        if (fromUser) onChange(progress)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            root.addView(label)
            root.addView(bar)
            return label to bar
        }

        // 1. Size slider (40dp..96dp)
        val (sizeLabel, sizeBar) = addSliderRow(
            labelPrefix = "Bubble Size",
            max = AppPreferences.MAX_BUBBLE_SIZE_DP - AppPreferences.MIN_BUBBLE_SIZE_DP,
            initialProgress = currentSizeDp - AppPreferences.MIN_BUBBLE_SIZE_DP,
            formatter = { "${AppPreferences.MIN_BUBBLE_SIZE_DP + it} dp" }
        ) { p ->
            currentSizeDp = AppPreferences.MIN_BUBBLE_SIZE_DP + p
            app.preferences.saveBubbleSizeDp(feature.id, currentSizeDp)
            refreshBubbleVisual(app, feature)
        }

        // 2. Hue slider (0..360)
        val (hueLabel, hueBar) = addSliderRow(
            labelPrefix = "Color Hue",
            max = 360,
            initialProgress = currentHue.toInt(),
            formatter = { "${it}°" }
        ) { p ->
            currentHue = p.toFloat()
            applyLiveColorFromHsv()
        }

        // 3. Saturation slider (0..100%)
        val (satLabel, satBar) = addSliderRow(
            labelPrefix = "Color Saturation",
            max = 100,
            initialProgress = (currentSat * 100f).toInt(),
            formatter = { "$it%" }
        ) { p ->
            currentSat = p / 100f
            applyLiveColorFromHsv()
        }

        // 4. Brightness slider (20..100%)
        val (valLabel, valBar) = addSliderRow(
            labelPrefix = "Color Brightness",
            max = 80,
            initialProgress = ((currentVal * 100f).toInt() - 20).coerceIn(0, 80),
            formatter = { "${20 + it}%" }
        ) { p ->
            currentVal = (20 + p) / 100f
            applyLiveColorFromHsv()
        }

        // 5. Opacity slider (45..100%)
        val (alphaLabel, alphaBar) = addSliderRow(
            labelPrefix = "Opacity",
            max = 55,
            initialProgress = (currentAlphaPct - 45).coerceIn(0, 55),
            formatter = { "${45 + it}%" }
        ) { p ->
            currentAlphaPct = 45 + p
            app.preferences.saveBubbleAlphaPercent(feature.id, currentAlphaPct)
            refreshBubbleVisual(app, feature)
        }

        // Quick preset color dots
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
        }
        val presetColors = listOf(
            "#38BDF8", "#2563EB", "#10B981", "#F59E0B",
            "#EF4444", "#A855F7", "#F8FAFC", "#1E293B"
        )
        presetColors.forEach { hex ->
            val c = Color.parseColor(hex)
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke((1.5f * dp).toInt().coerceAtLeast(2), Color.parseColor("#CBD5E1"))
                }
                layoutParams = LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt()).apply {
                    marginEnd = (6 * dp).toInt()
                }
                setOnClickListener {
                    val pickedHsv = FloatArray(3)
                    Color.colorToHSV(c, pickedHsv)
                    currentHue = pickedHsv[0]
                    currentSat = pickedHsv[1]
                    currentVal = pickedHsv[2].coerceAtLeast(0.2f)
                    hueBar.progress = currentHue.toInt()
                    hueLabel.text = "Color Hue: ${currentHue.toInt()}°"
                    satBar.progress = (currentSat * 100f).toInt()
                    satLabel.text = "Color Saturation: ${(currentSat * 100f).toInt()}%"
                    valBar.progress = ((currentVal * 100f).toInt() - 20).coerceIn(0, 80)
                    valLabel.text = "Color Brightness: ${(currentVal * 100f).toInt()}%"
                    app.preferences.saveBubbleColorArgb(feature.id, c)
                    updateSwatch(c)
                    refreshBubbleVisual(app, feature)
                }
            }
            presetRow.addView(dot)
        }
        root.addView(presetRow)

        // Action buttons: Reset Default & Done
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val resetBtn = Button(this).apply {
            text = "Reset Default"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnClickListener {
                app.preferences.resetBubbleCustomization(feature.id)
                currentSizeDp = AppPreferences.DEFAULT_BUBBLE_SIZE_DP
                currentAlphaPct = AppPreferences.DEFAULT_BUBBLE_ALPHA_PCT
                sizeBar.progress = currentSizeDp - AppPreferences.MIN_BUBBLE_SIZE_DP
                sizeLabel.text = "Bubble Size: ${currentSizeDp} dp"
                alphaBar.progress = currentAlphaPct - 45
                alphaLabel.text = "Opacity: $currentAlphaPct%"
                val defC = Color.parseColor(resolveDefaultBubbleAppearance(feature).third)
                val defHsv = FloatArray(3)
                Color.colorToHSV(defC, defHsv)
                currentHue = defHsv[0]
                currentSat = defHsv[1]
                currentVal = defHsv[2].coerceAtLeast(0.2f)
                hueBar.progress = currentHue.toInt()
                satBar.progress = (currentSat * 100f).toInt()
                valBar.progress = ((currentVal * 100f).toInt() - 20).coerceIn(0, 80)
                updateSwatch(defC)
                refreshBubbleVisual(app, feature)
            }
        }
        val doneBtn = Button(this).apply {
            text = "Done"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnClickListener { dismissCustomizerOverlay() }
        }
        btnRow.addView(resetBtn)
        btnRow.addView(doneBtn)
        root.addView(btnRow)

        val panelWidthPx = (310 * dp).toInt()
        val panelParams = WindowManager.LayoutParams(
            panelWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        root.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                dismissCustomizerOverlay()
                true
            } else {
                false
            }
        }

        runCatching {
            windowManager.addView(root, panelParams)
            customizerOverlayView = root
        }.onFailure { err ->
            AppLogger.warn("Overlay", "Failed to open bubble customizer: ${err.message}")
        }
    }

    private fun dismissCustomizerOverlay() {
        customizerOverlayView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        customizerOverlayView = null
    }

    private fun onBubbleTapped(app: AssistantApp, feature: FloatingBubbleFeature) {
        when (feature) {
            FloatingBubbleFeature.BRING_FORWARD -> {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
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
                refreshBubbleVisual(app, FloatingBubbleFeature.FLASHLIGHT)
            }

            FloatingBubbleFeature.MUTE_TTS -> {
                app.voiceController.killActiveSession()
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
        bubbleParams.clear()
    }

    companion object {
        private const val EXTRA_CUSTOMIZE_BUBBLE_ID = "customize_bubble_id"

        @Volatile
        private var activeInstance: FloatingBubbleOverlayService? = null
        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun computeTextSp(sizeDp: Int): Float = (sizeDp * 0.20f).coerceIn(9f, 18f)

        fun contrastTextColorFor(argb: Int): Int {
            val r = Color.red(argb)
            val g = Color.green(argb)
            val b = Color.blue(argb)
            val luminance = 0.299 * r + 0.587 * g + 0.114 * b
            return if (luminance > 175.0) Color.parseColor("#0F172A") else Color.WHITE
        }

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

        fun openCustomizerFor(context: Context, feature: FloatingBubbleFeature) {
            val app = context.applicationContext as? AssistantApp ?: return
            val existing = activeInstance
            if (existing != null) {
                mainHandler.post { existing.showBubbleCustomizerOverlay(app, feature) }
            } else if (canDrawOverlays(context)) {
                val intent = Intent(context, FloatingBubbleOverlayService::class.java).apply {
                    putExtra(EXTRA_CUSTOMIZE_BUBBLE_ID, feature.id)
                }
                runCatching { context.startService(intent) }
            }
        }

        fun refreshAllBubbles(context: Context) {
            val app = context.applicationContext as? AssistantApp ?: return
            mainHandler.post {
                val inst = activeInstance ?: return@post
                FloatingBubbleFeature.entries.forEach { feat ->
                    inst.refreshBubbleVisual(app, feat)
                }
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

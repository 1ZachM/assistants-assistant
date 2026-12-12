package com.assistant.gemini.gesture

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.MainActivity
import com.assistant.gemini.R
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.trigger.TriggerCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HandGestureUiState(
    val isServiceEnabled: Boolean = false,
    val isCameraActive: Boolean = false,
    val fastChargerStatus: FastChargerStatus = FastChargerStatus(),
    val statusMessage: String = "Off",
    val lastGestureLabel: String = ""
)

/**
 * Front-facing Camera2 hand-motion control service.
 *
 * Strictly gated by [FastChargerMonitor]: the front camera ONLY opens while connected to a
 * fast charger, and shuts down immediately the instant the fast charger is unplugged.
 */
class HandGestureCameraService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var chargerMonitor: FastChargerMonitor
    private val classifier = HandMotionClassifier()

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var lastFrameAnalyzedMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        chargerMonitor = FastChargerMonitor(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as? AssistantApp)?.preferences?.handGestureEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            _state.value = HandGestureUiState(
                isServiceEnabled = false,
                isCameraActive = false,
                statusMessage = "Camera permission required"
            )
            AppLogger.warn("HandGesture", "Cannot start hand gesture service without CAMERA permission.")
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Monitoring fast charger...")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            AppLogger.warn("HandGesture", "Skipped camera FGS start (not foreground eligible): ${e.message}")
            _state.value = HandGestureUiState(
                isServiceEnabled = false,
                isCameraActive = false,
                statusMessage = "Open app to activate camera gestures"
            )
            stopSelf()
            return START_NOT_STICKY
        }

        startCameraThread()
        chargerMonitor.start()

        serviceScope.launch {
            chargerMonitor.status.collect { chg ->
                if (chg.isFastCharging) {
                    if (cameraDevice == null) {
                        openFrontCamera()
                    }
                    updateNotification("Camera gestures active (${chg.statusLabel})")
                    _state.value = _state.value.copy(
                        isServiceEnabled = true,
                        isCameraActive = true,
                        fastChargerStatus = chg,
                        statusMessage = "Active · ${chg.statusLabel}"
                    )
                } else {
                    if (cameraDevice != null) {
                        closeFrontCamera()
                    }
                    updateNotification("Paused — connect fast charger for camera gestures")
                    _state.value = _state.value.copy(
                        isServiceEnabled = true,
                        isCameraActive = false,
                        fastChargerStatus = chg,
                        statusMessage = "Waiting for fast charger (${chg.statusLabel})"
                    )
                }
            }
        }

        AppLogger.info("HandGesture", "HandGestureCameraService started (fast-charger gated).")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        closeFrontCamera()
        stopCameraThread()
        if (::chargerMonitor.isInitialized) {
            chargerMonitor.stop()
        }
        serviceScope.cancel()
        _state.value = HandGestureUiState(
            isServiceEnabled = false,
            isCameraActive = false,
            statusMessage = "Off"
        )
        AppLogger.info("HandGesture", "HandGestureCameraService stopped.")
        super.onDestroy()
    }

    private fun startCameraThread() {
        if (cameraThread != null) return
        cameraThread = HandlerThread("HandGestureCameraThread").also { it.start() }
        cameraHandler = Handler(cameraThread!!.looper)
    }

    private fun stopCameraThread() {
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
    }

    @SuppressLint("MissingPermission")
    private fun openFrontCamera() {
        val handler = cameraHandler ?: return
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val frontCameraId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            }
        }.getOrNull()

        if (frontCameraId == null) {
            AppLogger.warn("HandGesture", "No front-facing camera found on device.")
            _state.value = _state.value.copy(
                isCameraActive = false,
                statusMessage = "No front camera detected"
            )
            return
        }

        classifier.reset()
        val reader = ImageReader.newInstance(160, 120, ImageFormat.YUV_420_888, 2).apply {
            setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    if (now - lastFrameAnalyzedMs >= 110L) {
                        lastFrameAnalyzedMs = now
                        analyzeImage(image, now)
                    }
                } finally {
                    image.close()
                }
            }, handler)
        }
        imageReader = reader

        runCatching {
            cm.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createCaptureSession(camera, reader)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    closeFrontCamera()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    AppLogger.warn("HandGesture", "Front camera error code $error.")
                    closeFrontCamera()
                }
            }, handler)
        }.onFailure { err ->
            AppLogger.error("HandGesture", "Failed to open front camera: ${err.message}", err)
            closeFrontCamera()
        }
    }

    @Suppress("DEPRECATION")
    private fun createCaptureSession(camera: CameraDevice, reader: ImageReader) {
        val handler = cameraHandler ?: return
        runCatching {
            val requestBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(reader.surface)
            }
            camera.createCaptureSession(
                listOf(reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        runCatching {
                            session.setRepeatingRequest(requestBuilder.build(), null, handler)
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        AppLogger.warn("HandGesture", "Front camera capture session config failed.")
                        closeFrontCamera()
                    }
                },
                handler
            )
        }.onFailure { err ->
            AppLogger.error("HandGesture", "Capture session error: ${err.message}", err)
            closeFrontCamera()
        }
    }

    private fun closeFrontCamera() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        classifier.reset()
    }

    private fun analyzeImage(image: Image, timestampMs: Long) {
        val yPlane = image.planes.firstOrNull() ?: return
        val buffer = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val srcW = image.width
        val srcH = image.height
        val gridW = 40
        val gridH = 30
        val grid = ByteArray(gridW * gridH)

        for (gy in 0 until gridH) {
            val sy = (gy * srcH) / gridH
            val rowBase = sy * rowStride
            for (gx in 0 until gridW) {
                val sx = (gx * srcW) / gridW
                val idx = rowBase + sx * pixelStride
                if (idx in 0 until buffer.limit()) {
                    grid[gy * gridW + gx] = buffer.get(idx)
                }
            }
        }

        val gesture = classifier.processFrame(grid, gridW, gridH, timestampMs) ?: return
        onGestureDetected(gesture)
    }

    private fun onGestureDetected(gesture: HandGestureType) {
        val app = application as? AssistantApp ?: return
        AppLogger.info("HandGesture", "Detected front-camera gesture: ${gesture.label}")
        _state.value = _state.value.copy(lastGestureLabel = gesture.label)

        when (gesture) {
            HandGestureType.WAVE_TRIGGER -> {
                app.ttsManager.stop()
                TriggerCoordinator.fireVoiceTrigger(
                    context = this,
                    preferences = app.preferences,
                    source = "hand_gesture:wave"
                )
            }

            HandGestureType.SWIPE_UP -> {
                val openIntent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                runCatching { startActivity(openIntent) }
            }

            HandGestureType.SWIPE_DOWN,
            HandGestureType.SWIPE_LEFT,
            HandGestureType.SWIPE_RIGHT -> {
                app.ttsManager.stop()
                app.speechManager.cancel()
            }
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Hand Motion Camera Control",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Uses the front camera for hand motion control ONLY while connected to a fast charger."
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, HandGestureCameraService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Hand Motion Control (Fast Charge Only)")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(R.drawable.ic_stop, "Turn Off", stopPending)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    companion object {
        private const val CHANNEL_ID = "hand_gesture_channel"
        private const val NOTIFICATION_ID = 4103
        const val ACTION_STOP = "com.assistant.gemini.ACTION_STOP_HAND_GESTURES"

        private val _state = MutableStateFlow(HandGestureUiState())
        val state: StateFlow<HandGestureUiState> = _state.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, HandGestureCameraService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            _state.value = HandGestureUiState(
                isServiceEnabled = false,
                isCameraActive = false,
                statusMessage = "Off"
            )
            context.stopService(Intent(context, HandGestureCameraService::class.java))
        }
    }
}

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
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import com.assistant.gemini.assistant.ChatRole
import com.assistant.gemini.diagnostics.AppLogger
import com.assistant.gemini.trigger.TriggerCoordinator
import com.assistant.gemini.trigger.WakeWordForegroundService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class HandGestureUiState(
    val isServiceEnabled: Boolean = false,
    val isCameraActive: Boolean = false,
    val powerMode: GesturePowerMode = GesturePowerMode.FAST_CHARGING_ONLY,
    val fastChargerStatus: FastChargerStatus = FastChargerStatus(),
    val statusMessage: String = "Off",
    val lastGestureLabel: String = "",
    val handLandmarkerActive: Boolean = false,
    val isViolentMotionPaused: Boolean = false,
    val violentPauseReason: String = "",
    val violentResumeCountdownSec: Float = 0f,
    val liveGyroDegPerSec: Float = 0f,
    val liveShockG: Float = 0f,
    val detectedTerrain: TerrainState = TerrainState.STATIONARY,
    val assistantContext: RideAssistantContext = RideAssistantContext.STATIONARY,
    val effectiveDamping: Float = 0f,
    val telemetrySourceLabel: String = "Phone IMU",
    val liveSpeedKph: Float? = null,
    val gyroStatus: MeasurementStatus = MeasurementStatus.MISSING,
    val shockStatus: MeasurementStatus = MeasurementStatus.MISSING,
    val autoMatchedProfileName: String = "",
    val sosStatusText: String = ""
)

/**
 * Front-facing Camera2 Vision Gesture Service supporting:
 * - **Head Nod Up/Down** → Answer AI "Yes" (ML Kit Face Detection + Helmet Optical-Flow Fallback)
 * - **Head Shake Side-to-Side** → Answer AI "No" (ML Kit Face Detection + Helmet Optical-Flow Fallback)
 * - **1-Finger Nose Touch ("Boop")** → Configurable action (default: Shhh! Privacy Mute / Stop AI)
 * - **1–5 Fingers Held Up** → Configurable commands or numbered answers (MediaPipe Hand Landmarker)
 * - **Wave & Directional Swipes** → Optical-flow hand motion control
 * - **Separated Vibration Damping & Terrain-Aware Adaptive Damping** → Filters ordinary road/trail
 *   chatter while gesture recognition stays active (honoring Manual Profile Override).
 * - **Separated Violent-Motion Protection (Phone IMU or Vehicle Computer)** → Instantly cancels &
 *   pauses gestures during violent jolts and auto-resumes after the configured calm interval.
 * - **Motorcycle Crash / Violent-Shock SOS Adaptation** → Detects severe impact(s) followed by
 *   complete stillness and launches [com.assistant.gemini.sos.SosAlertActivity].
 *
 * Respects user-selected [GesturePowerMode]: Fast Charging Only, Slow + Fast Charging, or No Charging Needed.
 */
class HandGestureCameraService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var chargerMonitor: FastChargerMonitor

    private val motionClassifier = HandMotionClassifier()
    private val headClassifier = FaceHeadGestureClassifier()
    private val fingerClassifier = FingerCountAndNoseClassifier()
    private val customGestureMatcher = CustomGestureMatcher()
    private val rideMotionGuard = RideMotionGuard()
    private val terrainClassifier = TerrainClassifier()

    private var sensorManager: SensorManager? = null
    private var imuRegistered = false
    @Volatile private var hasGyroHardware = false
    @Volatile private var hasShockHardware = false
    @Volatile private var lastGyroEventMs = 0L
    @Volatile private var lastShockEventMs = 0L
    @Volatile private var latestGyroDegS: Float? = null
    @Volatile private var latestShockG: Float? = null
    @Volatile private var latestTerrainSnapshot: TerrainClassificationSnapshot = TerrainClassificationSnapshot()
    @Volatile private var lastAutoMatchedProfileId: String = ""
    @Volatile private var lastImuUiUpdateMs: Long = 0L

    private fun currentPhoneGyroStatus(now: Long): MeasurementStatus = when {
        !hasGyroHardware -> MeasurementStatus.MISSING
        lastGyroEventMs == 0L -> MeasurementStatus.MISSING
        now - lastGyroEventMs > 2_500L -> MeasurementStatus.STALE
        latestGyroDegS == null || !latestGyroDegS!!.isFinite() || latestGyroDegS!! < 0f -> MeasurementStatus.INVALID
        else -> MeasurementStatus.VALID
    }

    private fun currentPhoneShockStatus(now: Long): MeasurementStatus = when {
        !hasShockHardware -> MeasurementStatus.MISSING
        lastShockEventMs == 0L -> MeasurementStatus.MISSING
        now - lastShockEventMs > 2_500L -> MeasurementStatus.STALE
        latestShockG == null || !latestShockG!!.isFinite() || latestShockG!! < 0f -> MeasurementStatus.INVALID
        else -> MeasurementStatus.VALID
    }

    private val imuListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = System.currentTimeMillis()
            when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> {
                    val v = rideMotionGuard.gyroRadPerSecToDegPerSec(
                        event.values[0], event.values[1], event.values[2]
                    )
                    latestGyroDegS = v
                    if (v.isFinite() && v >= 0f) lastGyroEventMs = now
                }

                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    val v = rideMotionGuard.linearAccelMps2ToG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    latestShockG = v
                    if (v.isFinite() && v >= 0f) lastShockEventMs = now
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    val v = rideMotionGuard.rawAccelMps2ToLinearG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    latestShockG = v
                    if (v.isFinite() && v >= 0f) lastShockEventMs = now
                }
            }

            val app = application as? AssistantApp
            val gStatus = currentPhoneGyroStatus(now)
            val sStatus = currentPhoneShockStatus(now)
            VehicleTelemetryBridge.updatePhoneSensorHealth(
                gyroStatus = gStatus,
                gyroLastValidMs = lastGyroEventMs,
                shockStatus = sStatus,
                shockLastValidMs = lastShockEventMs,
                nowMs = now
            )

            val profile = _ridingProfile.value
            val resolved = VehicleTelemetryBridge.resolveEffectiveMotion(
                phoneGyroDegS = latestGyroDegS,
                phoneGyroStatus = gStatus,
                phoneShockG = latestShockG,
                phoneShockStatus = sStatus,
                source = profile.telemetrySource,
                nowMs = now
            )

            // 1. Bounded-window terrain classification (with hysteresis) & adaptive vibration damping
            val terrainSnap = terrainClassifier.recordAndClassify(
                gyroDegPerSec = resolved.gyroValue,
                shockG = resolved.shockValue,
                timestampMs = now,
                speedKph = resolved.speedKph,
                gyroStatus = resolved.gyroStatus,
                shockStatus = resolved.shockStatus
            )
            latestTerrainSnapshot = terrainSnap

            // Optional condition-based Vehicle Profile auto-matching (strictly skipped on Manual Override)
            var activeProfile = profile
            var matchedName = ""
            if (app != null && profile.autoMatchProfileEnabled && !profile.manualProfileOverride) {
                val saved = app.preferences.getVehicleProfiles()
                val matched = TerrainClassifier.matchBestVehicleProfile(
                    terrain = terrainSnap.terrain,
                    mountLocation = profile.mountLocation,
                    profiles = saved
                )
                if (matched != null) {
                    matchedName = matched.name
                    activeProfile = matched.toRidingGestureProfile(
                        manualProfileOverride = false,
                        autoMatchProfileEnabled = true
                    )
                    if (matched.id != lastAutoMatchedProfileId) {
                        lastAutoMatchedProfileId = matched.id
                        _ridingProfile.value = activeProfile
                        AppLogger.info("HandGesture", "Auto-matched Vehicle Profile '${matched.name}' for ${terrainSnap.terrain.label}.")
                    }
                }
            }

            val effectiveDamping = TerrainClassifier.computeEffectiveDamping(
                dampingConfig = activeProfile.damping,
                terrain = terrainSnap.terrain,
                manualProfileOverride = activeProfile.manualProfileOverride
            )

            // 2. Separated Violent-Motion Protection (temporary auto-stop & auto-resume)
            val guardStatus = rideMotionGuard.evaluateSample(
                gyroDegPerSec = resolved.gyroDegPerSec,
                shockG = resolved.shockG,
                timestampMs = now,
                protection = activeProfile.violentProtection
            )
            if (guardStatus.justEnteredPause) {
                motionClassifier.reset()
                headClassifier.reset()
                fingerClassifier.reset()
                customGestureMatcher.reset()
                AppLogger.info(
                    "HandGesture",
                    "Violent-motion protection paused gestures (${guardStatus.pauseReason}; source=${resolved.sourceLabel}; resume in ${guardStatus.remainingResumeSec}s)."
                )
            }

            // 3. Motorcycle Crash / Violent-Shock + Stillness SOS Adaptation
            val sosConfig = app?.preferences?.currentCrashSosConfig()
            val sosEval = if (sosConfig != null && sosConfig.enabled) {
                crashSosDetector.evaluateSample(
                    gyroDegPerSec = resolved.gyroValue,
                    gyroStatus = resolved.gyroStatus,
                    shockG = resolved.shockValue,
                    shockStatus = resolved.shockStatus,
                    timestampMs = now,
                    config = sosConfig,
                    sourceLabel = resolved.sourceLabel
                )
            } else {
                null
            }
            if (sosEval != null && sosEval.justTriggeredSos && sosEval.triggerEvent != null) {
                AppLogger.warn(
                    "CrashSOS",
                    "Crash + stillness detected (${sosEval.triggerEvent.peakShockG}G / ${sosEval.triggerEvent.peakGyroDegS}°/s). Launching SosAlertActivity!"
                )
                runCatching {
                    com.assistant.gemini.sos.SosAlertActivity.launch(applicationContext, sosEval.triggerEvent)
                }
            }

            if (guardStatus.justEnteredPause || guardStatus.justResumed || sosEval?.justTriggeredSos == true || now - lastImuUiUpdateMs >= 250L) {
                lastImuUiUpdateMs = now
                VehicleTelemetryBridge.updateRideContext(
                    RideContextSnapshot(
                        terrain = terrainSnap.terrain,
                        assistantContext = terrainSnap.assistantContext,
                        effectiveDamping = effectiveDamping,
                        speedKph = resolved.speedKph,
                        leanAngleDeg = resolved.leanAngleDeg,
                        telemetrySourceLabel = resolved.sourceLabel,
                        updatedAtMs = now
                    )
                )
                _state.value = _state.value.copy(
                    isViolentMotionPaused = guardStatus.isPaused,
                    violentPauseReason = guardStatus.pauseReason,
                    violentResumeCountdownSec = guardStatus.remainingResumeSec,
                    liveGyroDegPerSec = guardStatus.liveGyroDegPerSec,
                    liveShockG = guardStatus.liveShockG,
                    detectedTerrain = terrainSnap.terrain,
                    assistantContext = terrainSnap.assistantContext,
                    effectiveDamping = effectiveDamping,
                    telemetrySourceLabel = resolved.sourceLabel,
                    liveSpeedKph = resolved.speedKph,
                    gyroStatus = resolved.gyroStatus,
                    shockStatus = resolved.shockStatus,
                    autoMatchedProfileName = matchedName,
                    sosStatusText = sosEval?.statusDetail.orEmpty()
                )
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private var faceDetector: FaceDetector? = null
    private var handLandmarker: HandLandmarker? = null
    private var activeHelmetDetectorMode: Boolean? = null
    private var activeGlovesLandmarkerMode: Boolean? = null
    private var sensorOrientationDeg: Int = 270
    @Volatile private var latestNoseAnchor: NoseFaceAnchor? = null
    @Volatile private var latestNoseTimestampMs: Long = 0L
    @Volatile private var lastFaceDetectedMs: Long = 0L
    private val faceInferenceBusy = AtomicBoolean(false)

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var lastFrameAnalyzedMs = 0L
    private var torchToggleState = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        chargerMonitor = FastChargerMonitor(applicationContext)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val initialProfile = (application as? AssistantApp)?.preferences?.currentRidingGestureProfile()
            ?: RidingGestureProfile()
        _ridingProfile.value = initialProfile
        initFaceDetector(helmetMode = initialProfile.helmetMode)
        initHandLandmarkerIfInstalled(glovesMode = initialProfile.glovesMode)
    }

    private fun initFaceDetector(helmetMode: Boolean = _ridingProfile.value.helmetMode) {
        if (faceDetector != null && activeHelmetDetectorMode == helmetMode) return
        runCatching { faceDetector?.close() }
        faceDetector = null
        runCatching {
            val opts = FaceDetectorOptions.Builder()
                .setPerformanceMode(
                    if (helmetMode) FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE
                    else FaceDetectorOptions.PERFORMANCE_MODE_FAST
                )
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .setMinFaceSize(if (helmetMode) 0.12f else 0.18f)
                .build()
            faceDetector = FaceDetection.getClient(opts)
            activeHelmetDetectorMode = helmetMode
        }.onFailure { err ->
            AppLogger.warn("HandGesture", "ML Kit FaceDetector init failed: ${err.message}")
        }
    }

    private fun initHandLandmarkerIfInstalled(glovesMode: Boolean = _ridingProfile.value.glovesMode) {
        if (handLandmarker != null && activeGlovesLandmarkerMode == glovesMode) return
        val app = application as? AssistantApp ?: return
        val modelFile: File = app.handLandmarkerModelManager.modelFile()
        if (!app.handLandmarkerModelManager.isInstalled()) return
        runCatching { handLandmarker?.close() }
        handLandmarker = null
        runCatching {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(modelFile.absolutePath)
                .build()
            val conf = if (glovesMode) 0.35f else 0.55f
            val trackConf = if (glovesMode) 0.35f else 0.50f
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(1)
                .setMinHandDetectionConfidence(conf)
                .setMinHandPresenceConfidence(conf)
                .setMinTrackingConfidence(trackConf)
                .build()
            handLandmarker = HandLandmarker.createFromOptions(applicationContext, options)
            activeGlovesLandmarkerMode = glovesMode
            _state.value = _state.value.copy(handLandmarkerActive = true)
            AppLogger.info(
                "HandGesture",
                "MediaPipe HandLandmarker ready (glovesMode=$glovesMode, conf=$conf)."
            )
        }.onFailure { err ->
            AppLogger.warn("HandGesture", "MediaPipe HandLandmarker init skipped: ${err.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as? AssistantApp)?.preferences?.handGestureEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as? AssistantApp
        val initialMode = app?.preferences?.gesturePowerMode ?: GesturePowerMode.FAST_CHARGING_ONLY
        _powerMode.value = initialMode
        if (app != null) {
            _headSensitivity.value = app.preferences.headGestureSensitivity
            _handSensitivity.value = app.preferences.handGestureSensitivity
            _ridingProfile.value = app.preferences.currentRidingGestureProfile()
            applySensitivityAndRidingValues(
                headSens = app.preferences.headGestureSensitivity,
                handSens = app.preferences.handGestureSensitivity,
                profile = _ridingProfile.value
            )
        }

        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            _state.value = HandGestureUiState(
                isServiceEnabled = false,
                isCameraActive = false,
                powerMode = initialMode,
                statusMessage = "Camera permission required"
            )
            AppLogger.warn("HandGesture", "Cannot start camera gesture service without CAMERA permission.")
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Starting camera gestures (${initialMode.shortLabel})...")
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
                powerMode = initialMode,
                statusMessage = "Open app to activate camera gestures"
            )
            stopSelf()
            return START_NOT_STICKY
        }

        startCameraThread()
        chargerMonitor.start()

        // Silently download the lightweight 7.8 MB hand landmark model once if not yet installed
        if (app != null && !app.handLandmarkerModelManager.isInstalled()) {
            serviceScope.launch(Dispatchers.IO) {
                val res = app.handLandmarkerModelManager.ensureDownloaded()
                if (res.isSuccess) {
                    initHandLandmarkerIfInstalled()
                }
            }
        } else {
            initHandLandmarkerIfInstalled()
        }

        serviceScope.launch {
            combine(chargerMonitor.status, _powerMode, _pausedForRecorder) { chg, mode, paused ->
                Triple(chg, mode, paused)
            }
                .collect { (chg, mode, paused) ->
                    val allowed = !paused && FastChargerMonitor.shouldAllowCamera(chg, mode)
                    if (allowed) {
                        if (cameraDevice == null) {
                            openFrontCamera()
                        }
                        val note = "Camera gestures active (${mode.shortLabel} · ${chg.statusLabel})"
                        updateNotification(note)
                        _state.value = _state.value.copy(
                            isServiceEnabled = true,
                            isCameraActive = true,
                            powerMode = mode,
                            fastChargerStatus = chg,
                            handLandmarkerActive = handLandmarker != null,
                            statusMessage = "Active · ${mode.shortLabel}"
                        )
                    } else {
                        if (cameraDevice != null) {
                            closeFrontCamera()
                        }
                        val waitText = when {
                            paused -> "Paused for gesture recorder"
                            mode == GesturePowerMode.FAST_CHARGING_ONLY -> "Waiting for fast charger"
                            mode == GesturePowerMode.SLOW_OR_FAST_CHARGING -> "Waiting for charger"
                            else -> "Starting"
                        }
                        updateNotification("Paused — $waitText")
                        _state.value = _state.value.copy(
                            isServiceEnabled = true,
                            isCameraActive = false,
                            powerMode = mode,
                            fastChargerStatus = chg,
                            handLandmarkerActive = handLandmarker != null,
                            statusMessage = "$waitText (${chg.statusLabel})"
                        )
                    }
                }
        }

        AppLogger.info("HandGesture", "HandGestureCameraService started (mode=${initialMode.name}).")
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopImuGuard()
        closeFrontCamera()
        stopCameraThread()
        runCatching { faceDetector?.close() }
        faceDetector = null
        runCatching { handLandmarker?.close() }
        handLandmarker = null
        if (::chargerMonitor.isInitialized) {
            chargerMonitor.stop()
        }
        serviceScope.cancel()
        _state.value = HandGestureUiState(
            isServiceEnabled = false,
            isCameraActive = false,
            powerMode = _powerMode.value,
            statusMessage = "Off"
        )
        AppLogger.info("HandGesture", "HandGestureCameraService stopped.")
        super.onDestroy()
    }

    private fun startImuGuard() {
        if (imuRegistered) return
        val sm = sensorManager ?: return
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val linAccel = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        hasGyroHardware = gyro != null
        hasShockHardware = linAccel != null
        if (gyro == null && linAccel == null) return
        rideMotionGuard.reset()
        terrainClassifier.reset()
        latestTerrainSnapshot = TerrainClassificationSnapshot()
        lastGyroEventMs = 0L
        lastShockEventMs = 0L
        latestGyroDegS = null
        latestShockG = null
        lastAutoMatchedProfileId = ""
        gyro?.let { sm.registerListener(imuListener, it, SensorManager.SENSOR_DELAY_GAME) }
        linAccel?.let { sm.registerListener(imuListener, it, SensorManager.SENSOR_DELAY_GAME) }
        imuRegistered = true
    }

    private fun stopImuGuard() {
        if (!imuRegistered) return
        runCatching { sensorManager?.unregisterListener(imuListener) }
        imuRegistered = false
        rideMotionGuard.reset()
        terrainClassifier.reset()
        latestTerrainSnapshot = TerrainClassificationSnapshot()
        lastGyroEventMs = 0L
        lastShockEventMs = 0L
        latestGyroDegS = null
        latestShockG = null
        _state.value = _state.value.copy(
            isViolentMotionPaused = false,
            violentPauseReason = "",
            violentResumeCountdownSec = 0f
        )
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

        sensorOrientationDeg = runCatching {
            cm.getCameraCharacteristics(frontCameraId)
                .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        }.getOrDefault(270)

        motionClassifier.reset()
        headClassifier.reset()
        fingerClassifier.reset()
        startImuGuard()

        val reader = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 2).apply {
            setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    if (now - lastFrameAnalyzedMs >= 135L) {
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
        stopImuGuard()
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        motionClassifier.reset()
        headClassifier.reset()
        fingerClassifier.reset()
    }

    private fun applySensitivityAndRidingValues(
        headSens: Float,
        handSens: Float,
        profile: RidingGestureProfile
    ) {
        headClassifier.sensitivity = headSens
        headClassifier.ridingProfile = profile
        motionClassifier.sensitivity = handSens
        motionClassifier.ridingProfile = profile
        fingerClassifier.sensitivity = handSens
        fingerClassifier.ridingProfile = profile
        if (activeHelmetDetectorMode != profile.helmetMode) {
            initFaceDetector(helmetMode = profile.helmetMode)
        }
        if (activeGlovesLandmarkerMode != profile.glovesMode && handLandmarker != null) {
            initHandLandmarkerIfInstalled(glovesMode = profile.glovesMode)
        }
    }

    private fun analyzeImage(image: Image, timestampMs: Long) {
        val app = application as? AssistantApp
        val baseProfile = _ridingProfile.value
        val resolved = VehicleTelemetryBridge.resolveEffectiveMotion(
            phoneGyroDegS = latestGyroDegS,
            phoneGyroStatus = currentPhoneGyroStatus(timestampMs),
            phoneShockG = latestShockG,
            phoneShockStatus = currentPhoneShockStatus(timestampMs),
            source = baseProfile.telemetrySource,
            nowMs = timestampMs
        )
        val effectiveDamping = TerrainClassifier.computeEffectiveDamping(
            dampingConfig = baseProfile.damping,
            terrain = latestTerrainSnapshot.terrain,
            manualProfileOverride = baseProfile.manualProfileOverride
        )
        val profile = baseProfile.withEffectiveDamping(effectiveDamping)
        applySensitivityAndRidingValues(_headSensitivity.value, _handSensitivity.value, profile)

        // Separated Violent-Motion Protection: stop gesture inference completely while violent
        // gyro/shock events are active and auto-resume smoothly once calm riding persists.
        val guardStatus = rideMotionGuard.evaluateSample(
            gyroDegPerSec = resolved.gyroDegPerSec,
            shockG = resolved.shockG,
            timestampMs = timestampMs,
            protection = baseProfile.violentProtection
        )
        if (guardStatus.isPaused) {
            motionClassifier.reset()
            headClassifier.reset()
            fingerClassifier.reset()
            customGestureMatcher.reset()
            return
        }

        val customDefs = app?.preferences?.getCustomGestures().orEmpty()

        // 1. Lightweight optical-flow downsampled grid for Wave, Swipes, Custom Motion & Helmet Fallback
        val gridW = 40
        val gridH = 30
        val grid = downsampleLuma(image, gridW, gridH)
        if (grid != null) {
            val motionGesture = motionClassifier.processFrame(grid, gridW, gridH, timestampMs)
            if (motionGesture != null) {
                val dir = when (motionGesture) {
                    HandGestureType.SWIPE_UP -> MotionDirection.UP
                    HandGestureType.SWIPE_DOWN -> MotionDirection.DOWN
                    HandGestureType.SWIPE_LEFT -> MotionDirection.LEFT
                    HandGestureType.SWIPE_RIGHT -> MotionDirection.RIGHT
                    HandGestureType.WAVE_TRIGGER -> MotionDirection.WAVE
                    else -> null
                }
                val matchedMotion = if (dir != null) {
                    customGestureMatcher.recordMotionDirection(dir, customDefs, timestampMs)
                } else {
                    null
                }
                if (matchedMotion != null) {
                    onCustomGestureDetected(matchedMotion)
                } else {
                    onGestureDetected(motionGesture)
                }
            }

            // Full-Face Helmet Mode optical-flow fallback when tinted visor / chin bar hides ML Kit face
            if (profile.helmetMode && timestampMs - lastFaceDetectedMs > 900L) {
                val helmetGesture = headClassifier.processHelmetRegionMotion(grid, gridW, gridH, timestampMs)
                if (helmetGesture != null) {
                    onGestureDetected(helmetGesture)
                }
            }
        }

        // 2. Build upright RGB Bitmap for ML Kit Face Detection & MediaPipe Hand Landmarker
        val bitmap = yuvToUprightBitmap(image, sensorOrientationDeg) ?: return
        try {
            // 2a. ML Kit Face Detection (Head Nod = Yes, Head Shake = No, Nose Landmark)
            val detector = faceDetector
            if (detector != null && faceInferenceBusy.compareAndSet(false, true)) {
                val bmpCopy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val inputImg = InputImage.fromBitmap(bmpCopy, 0)
                val bw = bmpCopy.width.toFloat().coerceAtLeast(1f)
                val bh = bmpCopy.height.toFloat().coerceAtLeast(1f)
                detector.process(inputImg)
                    .addOnSuccessListener { faces ->
                        val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                        if (face != null) {
                            lastFaceDetectedMs = timestampMs
                            val nosePt = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
                            if (nosePt != null) {
                                latestNoseAnchor = NoseFaceAnchor(
                                    nose = NormalizedPoint(nosePt.x / bw, nosePt.y / bh),
                                    faceWidthNorm = face.boundingBox.width().toFloat() / bw
                                )
                                latestNoseTimestampMs = timestampMs
                            }
                            val headGesture = headClassifier.processPose(
                                yawDeg = face.headEulerAngleY,
                                pitchDeg = face.headEulerAngleX,
                                timestampMs = timestampMs
                            )
                            if (headGesture != null) {
                                onGestureDetected(headGesture)
                            }
                        }
                    }
                    .addOnCompleteListener {
                        bmpCopy.recycle()
                        faceInferenceBusy.set(false)
                    }
            }

            // 2b. MediaPipe Hand Landmarker (Custom Hand Symbols FIRST, then 1–5 fingers & nose touch!)
            val hl = handLandmarker
            if (hl != null) {
                runCatching {
                    val mpImage = BitmapImageBuilder(bitmap).build()
                    val result = hl.detect(mpImage)
                    val firstHand = result.landmarks().firstOrNull()
                    if (firstHand != null && firstHand.size >= 21) {
                        val points = firstHand.map { lm -> NormalizedPoint(lm.x(), lm.y()) }
                        val freshNose = if (timestampMs - latestNoseTimestampMs <= 1200L) {
                            latestNoseAnchor
                        } else {
                            null
                        }
                        val customSymbol = customGestureMatcher.matchHandSymbol(
                            landmarks = points,
                            noseAnchor = freshNose,
                            definitions = customDefs,
                            timestampMs = timestampMs,
                            sensitivity = _handSensitivity.value,
                            ridingProfile = profile
                        )
                        if (customSymbol != null) {
                            fingerClassifier.reset()
                            onCustomGestureDetected(customSymbol)
                        } else {
                            val handGesture = fingerClassifier.processLandmarks(points, freshNose, timestampMs)
                            if (handGesture != null) {
                                onGestureDetected(handGesture)
                            }
                        }
                    } else {
                        fingerClassifier.reset()
                    }
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun onCustomGestureDetected(def: CustomGestureDefinition) {
        val app = application as? AssistantApp ?: return
        AppLogger.info("HandGesture", "Triggered custom gesture '${def.name}' (${def.actionSummary()}).")
        _state.value = _state.value.copy(lastGestureLabel = "Custom: ${def.name}")

        serviceScope.launch {
            when (def.triggerType) {
                CustomGestureTriggerType.BUILTIN_ACTION -> {
                    val action = runCatching { CameraGestureAction.valueOf(def.builtinActionName) }
                        .getOrDefault(CameraGestureAction.START_VOICE_MIC)
                    executeCameraAction(app, action, fingerCount = null)
                }

                CustomGestureTriggerType.AI_COMMAND -> {
                    val cmd = def.commandText.trim()
                    if (cmd.isNotEmpty()) {
                        app.ttsManager.stop()
                        app.orchestrator.handleUserInput(cmd)
                    }
                }

                CustomGestureTriggerType.TASKER_TASK -> {
                    val taskName = def.commandText.trim()
                    if (taskName.isNotEmpty()) {
                        val res = app.taskerController.runTask(taskName)
                        AppLogger.info("HandGesture", "Custom gesture Tasker result: ${res.message}")
                    }
                }

                CustomGestureTriggerType.LAUNCH_APP -> {
                    val query = def.commandText.trim()
                    val resolved = app.installedAppsRepository.resolvePackageForQuery(query)
                    if (resolved != null) {
                        val launch = packageManager.getLaunchIntentForPackage(resolved.first)?.apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (launch != null) {
                            runCatching { startActivity(launch) }
                        }
                    }
                }
            }
        }
    }

    private fun downsampleLuma(image: Image, targetW: Int, targetH: Int): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val srcW = image.width
        val srcH = image.height
        if (srcW <= 0 || srcH <= 0) return null

        val grid = ByteArray(targetW * targetH)
        for (gy in 0 until targetH) {
            val sy = (gy * srcH) / targetH
            val rowBase = sy * rowStride
            for (gx in 0 until targetW) {
                val sx = (gx * srcW) / targetW
                val idx = rowBase + sx * pixelStride
                if (idx in 0 until buffer.limit()) {
                    grid[gy * targetW + gx] = buffer.get(idx)
                }
            }
        }
        return grid
    }

    /**
     * Converts a `YUV_420_888` frame into a lightweight upright RGB [Bitmap] (downsampled 2x to
     * ~160x120 for super-fast ~8ms inference on ML Kit & MediaPipe!).
     */
    private fun yuvToUprightBitmap(image: Image, sensorOrientation: Int): Bitmap? {
        if (image.planes.size < 3) return null
        val srcW = image.width
        val srcH = image.height
        val step = 2
        val outW = srcW / step
        val outH = srcH / step
        if (outW <= 0 || outH <= 0) return null

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixStride = uPlane.pixelStride

        val pixels = IntArray(outW * outH)
        for (oy in 0 until outH) {
            val sy = oy * step
            val yRow = sy * yRowStride
            val uvRow = (sy / 2) * uvRowStride
            for (ox in 0 until outW) {
                val sx = ox * step
                val yIdx = yRow + sx * yPixStride
                val uvIdx = uvRow + (sx / 2) * uvPixStride
                val y = (if (yIdx < yBuf.limit()) yBuf.get(yIdx).toInt() and 0xFF else 0)
                val u = (if (uvIdx < uBuf.limit()) (uBuf.get(uvIdx).toInt() and 0xFF) - 128 else 0)
                val v = (if (uvIdx < vBuf.limit()) (vBuf.get(uvIdx).toInt() and 0xFF) - 128 else 0)

                val r = (y + 1.370705f * v).toInt().coerceIn(0, 255)
                val g = (y - 0.337633f * u - 0.698001f * v).toInt().coerceIn(0, 255)
                val b = (y + 1.732446f * u).toInt().coerceIn(0, 255)
                pixels[oy * outW + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val rawBmp = Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
        if (sensorOrientation == 0) return rawBmp

        val matrix = Matrix().apply {
            postRotate(sensorOrientation.toFloat())
            // Mirror horizontally to match front-facing selfie view
            postScale(-1f, 1f)
        }
        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, false)
        rawBmp.recycle()
        return rotated
    }

    private fun onGestureDetected(gesture: HandGestureType) {
        val app = application as? AssistantApp ?: return
        AppLogger.info("HandGesture", "Detected camera gesture: ${gesture.label}")
        _state.value = _state.value.copy(lastGestureLabel = gesture.label)

        serviceScope.launch {
            when (gesture) {
                HandGestureType.HEAD_NOD_YES -> executeCameraAction(app, CameraGestureAction.ANSWER_YES, fingerCount = null)
                HandGestureType.HEAD_SHAKE_NO -> executeCameraAction(app, CameraGestureAction.ANSWER_NO, fingerCount = null)
                HandGestureType.NOSE_TOUCH_BOOP -> executeCameraAction(app, app.preferences.noseTouchAction, fingerCount = null)

                HandGestureType.FINGERS_1,
                HandGestureType.FINGERS_2,
                HandGestureType.FINGERS_3,
                HandGestureType.FINGERS_4,
                HandGestureType.FINGERS_5 -> {
                    val count = when (gesture) {
                        HandGestureType.FINGERS_1 -> 1
                        HandGestureType.FINGERS_2 -> 2
                        HandGestureType.FINGERS_3 -> 3
                        HandGestureType.FINGERS_4 -> 4
                        else -> 5
                    }
                    // Context-smart priority:
                    // 1) If Yes/No confirmation is pending: 1 finger = Yes, 2 fingers = No!
                    if (app.orchestrator.pendingAction.value != null && (count == 1 || count == 2)) {
                        val confirmAction = if (count == 1) CameraGestureAction.ANSWER_YES else CameraGestureAction.ANSWER_NO
                        executeCameraAction(app, confirmAction, fingerCount = count)
                        return@launch
                    }
                    // 2) If AI just asked a numbered multiple-choice question & option enabled -> reply with the number!
                    if (app.preferences.fingersAnswerMultipleChoice && looksLikeNumberedPrompt(app)) {
                        executeCameraAction(app, CameraGestureAction.SEND_NUMBER_CHOICE, fingerCount = count)
                        return@launch
                    }
                    // 3) Otherwise execute the user's configured action for this finger count!
                    val configured = app.preferences.getFingerGestureAction(count)
                    executeCameraAction(app, configured, fingerCount = count)
                }

                HandGestureType.WAVE_TRIGGER -> executeCameraAction(app, CameraGestureAction.START_VOICE_MIC, fingerCount = null)
                HandGestureType.SWIPE_UP -> executeCameraAction(app, CameraGestureAction.BRING_APP_FORWARD, fingerCount = null)
                HandGestureType.SWIPE_DOWN,
                HandGestureType.SWIPE_LEFT,
                HandGestureType.SWIPE_RIGHT -> executeCameraAction(app, CameraGestureAction.MUTE_STOP_SPEECH, fingerCount = null)
            }
        }
    }

    private fun looksLikeNumberedPrompt(app: AssistantApp): Boolean {
        val lastAssistant = app.orchestrator.entries.value
            .lastOrNull { it.role == ChatRole.ASSISTANT }
            ?.text
            .orEmpty()
        return lastAssistant.contains("1.") && lastAssistant.contains("2.") ||
            lastAssistant.contains("1)") && lastAssistant.contains("2)") ||
            lastAssistant.contains("option 1", ignoreCase = true)
    }

    private suspend fun executeCameraAction(
        app: AssistantApp,
        action: CameraGestureAction,
        fingerCount: Int?
    ) {
        when (action) {
            CameraGestureAction.NONE -> Unit

            CameraGestureAction.ANSWER_YES -> {
                app.ttsManager.stop()
                if (app.orchestrator.pendingAction.value != null) {
                    app.orchestrator.confirmPendingAction()
                } else {
                    app.orchestrator.handleUserInput("yes")
                }
            }

            CameraGestureAction.ANSWER_NO -> {
                app.ttsManager.stop()
                if (app.orchestrator.pendingAction.value != null) {
                    app.orchestrator.cancelPendingAction()
                } else {
                    app.speechManager.cancel()
                    app.orchestrator.handleUserInput("no")
                }
            }

            CameraGestureAction.START_VOICE_MIC -> {
                TriggerCoordinator.fireVoiceTrigger(
                    context = applicationContext,
                    preferences = app.preferences,
                    source = "camera_gesture"
                )
            }

            CameraGestureAction.PRIVACY_SHHH_MUTE -> {
                // "Shhh!" 1-Finger Nose Touch: instantly silence AI + toggle Wake Word privacy mute!
                app.ttsManager.stop()
                app.speechManager.cancel()
                val newWake = !app.preferences.wakeWordEnabled
                app.preferences.wakeWordEnabled = newWake
                app.syncWakeWordService()
                val label = if (newWake) "Shhh off — Wake listening resumed" else "Shhh — Privacy Mute ON (Wake paused)"
                _state.value = _state.value.copy(lastGestureLabel = label)
                AppLogger.info("HandGesture", label)
            }

            CameraGestureAction.BOOKMARK_TO_MEMORY -> {
                app.orchestrator.bookmarkLatestExchangeToMemory()
            }

            CameraGestureAction.TOGGLE_FLASHLIGHT -> {
                toggleFlashlight()
            }

            CameraGestureAction.BRING_APP_FORWARD -> {
                val launch = Intent(applicationContext, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                }
                runCatching { startActivity(launch) }
            }

            CameraGestureAction.MUTE_STOP_SPEECH -> {
                app.ttsManager.stop()
                app.speechManager.cancel()
                WakeWordForegroundService.resumeAfterActiveSession()
            }

            CameraGestureAction.SEND_NUMBER_CHOICE -> {
                val num = fingerCount ?: 1
                app.ttsManager.stop()
                app.orchestrator.handleUserInput(num.toString())
            }
        }
    }

    private fun toggleFlashlight() {
        runCatching {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val backFlashId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                    chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            torchToggleState = !torchToggleState
            cm.setTorchMode(backFlashId, torchToggleState)
        }.onFailure { err ->
            AppLogger.warn("HandGesture", "Flashlight gesture toggle failed: ${err.message}")
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Front-Camera Gesture Control",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Runs head nod/shake, nose touch, and 1–5 finger gestures based on your power mode."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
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
            Intent(this, HandGestureCameraService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_vector)
            .setContentTitle("Assistant's Assistant — Camera Gestures")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Turn Off", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    companion object {
        private const val CHANNEL_ID = "hand_gesture_camera_channel"
        private const val NOTIFICATION_ID = 4208
        private const val ACTION_STOP = "com.assistant.gemini.action.STOP_HAND_GESTURES"

        private val _powerMode = MutableStateFlow(GesturePowerMode.FAST_CHARGING_ONLY)
        private val _headSensitivity = MutableStateFlow(1.0f)
        private val _handSensitivity = MutableStateFlow(1.0f)
        private val _ridingProfile = MutableStateFlow(RidingGestureProfile())
        private val _pausedForRecorder = MutableStateFlow(false)
        private val crashSosDetector = com.assistant.gemini.sos.CrashSosDetector()

        private val _state = MutableStateFlow(HandGestureUiState())
        val state: StateFlow<HandGestureUiState> = _state.asStateFlow()

        fun acknowledgeSosReset(nowMs: Long = System.currentTimeMillis()) {
            crashSosDetector.acknowledgeAndCooldown(nowMs)
            _state.value = _state.value.copy(sosStatusText = "Armed (Cooldown)")
        }

        fun updatePowerMode(mode: GesturePowerMode) {
            _powerMode.value = mode
            _state.value = _state.value.copy(powerMode = mode)
        }

        fun updateSensitivity(headSensitivity: Float, handSensitivity: Float) {
            _headSensitivity.value = headSensitivity.coerceIn(0.25f, 2.0f)
            _handSensitivity.value = handSensitivity.coerceIn(0.25f, 2.0f)
        }

        fun updateRidingProfile(profile: RidingGestureProfile) {
            _ridingProfile.value = profile
        }

        fun setPausedForRecorder(paused: Boolean) {
            _pausedForRecorder.value = paused
        }

        fun start(context: Context) {
            val intent = Intent(context, HandGestureCameraService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            _state.value = _state.value.copy(
                isServiceEnabled = false,
                isCameraActive = false,
                statusMessage = "Off"
            )
            runCatching { context.stopService(Intent(context, HandGestureCameraService::class.java)) }
        }
    }
}

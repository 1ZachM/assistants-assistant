package com.assistant.gemini.gesture

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.diagnostics.AppLogger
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class CameraRecorderUiState(
    val isRecording: Boolean = false,
    val progress: Float = 0f,
    val liveHint: String = "",
    val previewBitmap: Bitmap? = null,
    val result: ObservedGestureRecording? = null,
    val error: String? = null
)

/**
 * Short-lived (~2.8s) front-camera gesture capture helper used inside the Custom Gesture Builder.
 *
 * Cleanly pauses [HandGestureCameraService] while recording, runs live MediaPipe HandLandmarker +
 * ML Kit FaceDetector + [HandMotionClassifier] on incoming frames, streams a live mirrored preview
 * thumbnail + feature readout, and returns an [ObservedGestureRecording] that auto-names the new
 * gesture from the exact hand/finger shape and movement observed.
 */
class CameraGestureRecorder(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(CameraRecorderUiState())
    val state: StateFlow<CameraRecorderUiState> = _state.asStateFlow()

    private val analyzer = GestureCaptureAnalyzer()
    private val motionClassifier = HandMotionClassifier(cooldownMs = 450L)

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var handLandmarker: HandLandmarker? = null
    private var faceDetector: FaceDetector? = null
    private var timerJob: Job? = null

    private var sensorOrientationDeg: Int = 270
    private var lastFrameMs: Long = 0L
    private val faceBusy = AtomicBoolean(false)
    @Volatile private var latestNose: NoseFaceAnchor? = null
    @Volatile private var activeRecording = false

    fun startRecording(durationMs: Long = 2800L) {
        val hasCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            _state.value = CameraRecorderUiState(
                error = "Camera permission is required to record a gesture. Enable Camera permission in Settings first."
            )
            return
        }

        stopInternal(keepResult = false)

        val app = context.applicationContext as? AssistantApp
        val profile = app?.preferences?.currentRidingGestureProfile() ?: RidingGestureProfile()
        val handSens = app?.preferences?.handGestureSensitivity ?: 1.0f
        motionClassifier.reset()
        motionClassifier.sensitivity = handSens
        motionClassifier.ridingProfile = profile
        analyzer.reset()
        latestNose = null
        activeRecording = true

        _state.value = CameraRecorderUiState(
            isRecording = true,
            progress = 0f,
            liveHint = "Opening front camera... perform your hand sign or motion now!"
        )

        // Pause background gesture service cleanly so Camera2 doesn't conflict
        HandGestureCameraService.setPausedForRecorder(true)

        timerJob = scope.launch {
            // Brief yield so background service closes Camera2 cleanly if it was open
            delay(220L)
            initDetectors(app, profile)
            openCamera(profile, handSens)

            val startMs = System.currentTimeMillis()
            while (activeRecording) {
                val elapsed = System.currentTimeMillis() - startMs
                val prog = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                _state.value = _state.value.copy(
                    isRecording = true,
                    progress = prog,
                    liveHint = analyzer.liveHintText()
                )
                if (elapsed >= durationMs) break
                delay(90L)
            }

            val finalRecording = analyzer.finalizeRecording(glovesMode = profile.glovesMode)
            stopInternal(keepResult = true)
            _state.value = _state.value.copy(
                isRecording = false,
                progress = 1f,
                liveHint = finalRecording.observedFeaturesSummary,
                result = finalRecording
            )
        }
    }

    fun cancelRecording() {
        stopInternal(keepResult = false)
        _state.value = CameraRecorderUiState()
    }

    private fun initDetectors(app: AssistantApp?, profile: RidingGestureProfile) {
        runCatching {
            val faceOpts = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setMinFaceSize(0.14f)
                .build()
            faceDetector = FaceDetection.getClient(faceOpts)
        }

        val modelFile = app?.handLandmarkerModelManager?.modelFile()
        if (modelFile != null && app.handLandmarkerModelManager.isInstalled()) {
            runCatching {
                val conf = if (profile.glovesMode) 0.35f else 0.50f
                val opts = HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath(modelFile.absolutePath).build())
                    .setRunningMode(RunningMode.IMAGE)
                    .setNumHands(1)
                    .setMinHandDetectionConfidence(conf)
                    .setMinHandPresenceConfidence(conf)
                    .setMinTrackingConfidence(conf)
                    .build()
                handLandmarker = HandLandmarker.createFromOptions(context.applicationContext, opts)
            }.onFailure { err ->
                AppLogger.warn("GestureRecorder", "HandLandmarker unavailable during recording: ${err.message}")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(profile: RidingGestureProfile, handSens: Float) {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val frontId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            }
        }.getOrNull()

        if (frontId == null) {
            stopInternal(keepResult = false)
            _state.value = CameraRecorderUiState(error = "No front-facing camera found.")
            return
        }

        sensorOrientationDeg = runCatching {
            cm.getCameraCharacteristics(frontId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        }.getOrDefault(270)

        cameraThread = HandlerThread("GestureRecorderCameraThread").also { it.start() }
        cameraHandler = Handler(cameraThread!!.looper)
        val handler = cameraHandler ?: return

        val reader = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 2).apply {
            setOnImageAvailableListener({ r ->
                val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    if (activeRecording && now - lastFrameMs >= 115L) {
                        lastFrameMs = now
                        processRecordingFrame(img, now, profile, handSens)
                    }
                } finally {
                    img.close()
                }
            }, handler)
        }
        imageReader = reader

        runCatching {
            cm.openCamera(frontId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!activeRecording) {
                        runCatching { camera.close() }
                        return
                    }
                    cameraDevice = camera
                    startCapture(camera, reader, handler)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    AppLogger.warn("GestureRecorder", "Camera2 error $error during gesture recording.")
                    runCatching { camera.close() }
                }
            }, handler)
        }.onFailure { err ->
            stopInternal(keepResult = false)
            _state.value = CameraRecorderUiState(error = "Could not open front camera: ${err.message}")
        }
    }

    @Suppress("DEPRECATION")
    private fun startCapture(camera: CameraDevice, reader: ImageReader, handler: Handler) {
        runCatching {
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(reader.surface)
            }
            camera.createCaptureSession(
                listOf(reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!activeRecording) {
                            runCatching { session.close() }
                            return
                        }
                        captureSession = session
                        runCatching { session.setRepeatingRequest(req.build(), null, handler) }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        AppLogger.warn("GestureRecorder", "Capture session configuration failed.")
                    }
                },
                handler
            )
        }
    }

    private fun processRecordingFrame(
        image: Image,
        timestampMs: Long,
        profile: RidingGestureProfile,
        handSens: Float
    ) {
        analyzer.recordFrameAnalyzed()

        // 1. Optical-flow motion direction capture
        val grid = downsampleLuma(image, 40, 30)
        if (grid != null) {
            val motion = motionClassifier.processFrame(grid, 40, 30, timestampMs)
            val dir = when (motion) {
                HandGestureType.SWIPE_UP -> MotionDirection.UP
                HandGestureType.SWIPE_DOWN -> MotionDirection.DOWN
                HandGestureType.SWIPE_LEFT -> MotionDirection.LEFT
                HandGestureType.SWIPE_RIGHT -> MotionDirection.RIGHT
                HandGestureType.WAVE_TRIGGER -> MotionDirection.WAVE
                else -> null
            }
            if (dir != null) {
                analyzer.recordOpticalDirection(dir)
            }
        }

        // 2. Upright mirrored RGB bitmap for live preview + MediaPipe + ML Kit
        val bitmap = yuvToUprightBitmap(image, sensorOrientationDeg) ?: return
        val previewCopy = runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        if (previewCopy != null) {
            _state.value = _state.value.copy(previewBitmap = previewCopy)
        }

        try {
            // Optional nose anchor for near-nose custom gestures
            val fd = faceDetector
            if (fd != null && faceBusy.compareAndSet(false, true)) {
                val faceBmp = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val bw = faceBmp.width.toFloat().coerceAtLeast(1f)
                val bh = faceBmp.height.toFloat().coerceAtLeast(1f)
                fd.process(InputImage.fromBitmap(faceBmp, 0))
                    .addOnSuccessListener { faces ->
                        val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                        val nosePt = face?.getLandmark(FaceLandmark.NOSE_BASE)?.position
                        if (face != null && nosePt != null) {
                            latestNose = NoseFaceAnchor(
                                nose = NormalizedPoint(nosePt.x / bw, nosePt.y / bh),
                                faceWidthNorm = face.boundingBox.width().toFloat() / bw
                            )
                        }
                    }
                    .addOnCompleteListener {
                        faceBmp.recycle()
                        faceBusy.set(false)
                    }
            }

            // MediaPipe 21-landmark hand pose + palm centroid tracking
            val hl = handLandmarker
            if (hl != null) {
                runCatching {
                    val res = hl.detect(BitmapImageBuilder(bitmap).build())
                    val firstHand = res.landmarks().firstOrNull()
                    if (firstHand != null && firstHand.size >= 21) {
                        val points = firstHand.map { lm -> NormalizedPoint(lm.x(), lm.y()) }
                        val pose = FingerCountAndNoseClassifier.extractFingerPoseMask(
                            landmarks = points,
                            noseAnchor = latestNose,
                            sensitivity = handSens,
                            glovesMode = profile.glovesMode,
                            helmetMode = profile.helmetMode
                        )
                        // Average wrist (0) + middle MCP (9) for stable palm center
                        val palmX = (points[0].x + points[9].x) * 0.5f
                        val palmY = (points[0].y + points[9].y) * 0.5f
                        analyzer.recordHandObservation(pose, palmX, palmY, timestampMs)
                    }
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun stopInternal(keepResult: Boolean) {
        activeRecording = false
        timerJob?.cancel()
        timerJob = null
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        runCatching { handLandmarker?.close() }
        handLandmarker = null
        runCatching { faceDetector?.close() }
        faceDetector = null
        HandGestureCameraService.setPausedForRecorder(false)
        if (!keepResult) {
            _state.value = _state.value.copy(isRecording = false, previewBitmap = null)
        } else {
            _state.value = _state.value.copy(isRecording = false)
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
            postScale(-1f, 1f)
        }
        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, false)
        rawBmp.recycle()
        return rotated
    }
}

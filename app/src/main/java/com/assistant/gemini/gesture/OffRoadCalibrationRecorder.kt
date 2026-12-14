package com.assistant.gemini.gesture

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class OffRoadCalibrationUiState(
    val isLearning: Boolean = false,
    val elapsedSec: Float = 0f,
    val targetDurationSec: Int = 30,
    val liveGyroDegS: Float = 0f,
    val liveShockG: Float = 0f,
    val peakGyroDegS: Float = 0f,
    val peakShockG: Float = 0f,
    val sampleCount: Int = 0,
    val liveTerrain: TerrainState = TerrainState.STATIONARY,
    val activeSourceLabel: String = "Phone IMU",
    val recommendation: OffRoadCalibrationRecommendation? = null,
    val error: String? = null
)

/**
 * Hardware IMU & Vehicle-Computer telemetry recorder for Motorcycle Off-Road Learning Mode.
 * Uses [OffRoadRideCalibrator] (O(1) constant-memory streaming statistics) and [TerrainClassifier]
 * so extended Free-Ride sessions run safely without unbounded memory growth.
 */
class OffRoadCalibrationRecorder(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val guardMath = RideMotionGuard()
    private val calibrator = OffRoadRideCalibrator()
    private val terrainClassifier = TerrainClassifier()

    private val _state = MutableStateFlow(OffRoadCalibrationUiState())
    val state: StateFlow<OffRoadCalibrationUiState> = _state.asStateFlow()

    @Volatile private var activeSource: MotionTelemetrySource = MotionTelemetrySource.PHONE_IMU
    @Volatile private var phoneGyroDegS = 0f
    @Volatile private var phoneShockG = 0f
    @Volatile private var latestGyroDegS = 0f
    @Volatile private var latestShockG = 0f
    @Volatile private var peakGyro = 0f
    @Volatile private var peakShock = 0f
    @Volatile private var latestSourceLabel = "Phone IMU"
    @Volatile private var latestTerrain = TerrainState.STATIONARY
    @Volatile private var running = false
    private var timerJob: Job? = null

    private fun recordEffectiveSample(now: Long) {
        val resolved = VehicleTelemetryBridge.resolveEffectiveMotion(
            phoneGyroDegS = phoneGyroDegS,
            phoneShockG = phoneShockG,
            source = activeSource,
            nowMs = now
        )
        latestGyroDegS = resolved.gyroDegPerSec
        latestShockG = resolved.shockG
        latestSourceLabel = resolved.sourceLabel
        if (latestGyroDegS > peakGyro) peakGyro = latestGyroDegS
        if (latestShockG > peakShock) peakShock = latestShockG
        calibrator.recordSample(latestGyroDegS, latestShockG, now)
        latestTerrain = terrainClassifier.recordAndClassify(
            gyroDegPerSec = latestGyroDegS,
            shockG = latestShockG,
            timestampMs = now,
            speedKph = resolved.speedKph
        ).terrain
    }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!running) return
            val now = System.currentTimeMillis()
            when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> {
                    phoneGyroDegS = guardMath.gyroRadPerSecToDegPerSec(
                        event.values[0], event.values[1], event.values[2]
                    )
                    recordEffectiveSample(now)
                }

                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    phoneShockG = guardMath.linearAccelMps2ToG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    recordEffectiveSample(now)
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    phoneShockG = guardMath.rawAccelMps2ToLinearG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    recordEffectiveSample(now)
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /**
     * Starts sampling motion telemetry. Pass `durationSec = 0` for unlimited O(1)-memory Free-Ride mode
     * (runs until [finishAndCalculate]).
     */
    fun startLearning(
        durationSec: Int = 30,
        telemetrySource: MotionTelemetrySource = MotionTelemetrySource.PHONE_IMU
    ) {
        stopSensors()
        activeSource = telemetrySource
        val sm = sensorManager
        val gyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val linAccel = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (telemetrySource == MotionTelemetrySource.PHONE_IMU && gyro == null && linAccel == null) {
            _state.value = OffRoadCalibrationUiState(error = "No gyroscope or accelerometer sensor found.")
            return
        }

        guardMath.reset()
        calibrator.reset()
        terrainClassifier.reset()
        phoneGyroDegS = 0f
        phoneShockG = 0f
        latestGyroDegS = 0f
        latestShockG = 0f
        peakGyro = 0f
        peakShock = 0f
        latestSourceLabel = telemetrySource.shortLabel
        latestTerrain = TerrainState.STATIONARY
        running = true

        if (telemetrySource != MotionTelemetrySource.VEHICLE_COMPUTER_ONLY) {
            gyro?.let { sm?.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
            linAccel?.let { sm?.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        }

        val startMs = System.currentTimeMillis()
        _state.value = OffRoadCalibrationUiState(
            isLearning = true,
            elapsedSec = 0f,
            targetDurationSec = durationSec,
            activeSourceLabel = telemetrySource.shortLabel
        )

        timerJob = scope.launch {
            while (running) {
                val now = System.currentTimeMillis()
                if (activeSource == MotionTelemetrySource.VEHICLE_COMPUTER_ONLY && VehicleTelemetryBridge.isFresh(now)) {
                    recordEffectiveSample(now)
                }
                val elapsedSec = (now - startMs) / 1000f
                _state.value = _state.value.copy(
                    isLearning = true,
                    elapsedSec = elapsedSec,
                    liveGyroDegS = latestGyroDegS,
                    liveShockG = latestShockG,
                    peakGyroDegS = peakGyro,
                    peakShockG = peakShock,
                    sampleCount = calibrator.sampleCount(),
                    liveTerrain = latestTerrain,
                    activeSourceLabel = latestSourceLabel
                )
                if (durationSec > 0 && elapsedSec >= durationSec) {
                    finishAndCalculate()
                    break
                }
                delay(150L)
            }
        }
    }

    fun finishAndCalculate(): OffRoadCalibrationRecommendation {
        stopSensors()
        val rec = calibrator.calculateRecommendation()
        _state.value = _state.value.copy(
            isLearning = false,
            peakGyroDegS = peakGyro,
            peakShockG = peakShock,
            sampleCount = rec.sampleCount,
            liveTerrain = rec.detectedTerrain,
            activeSourceLabel = latestSourceLabel,
            recommendation = rec
        )
        return rec
    }

    fun cancel() {
        stopSensors()
        _state.value = OffRoadCalibrationUiState()
    }

    private fun stopSensors() {
        running = false
        timerJob?.cancel()
        timerJob = null
        runCatching { sensorManager?.unregisterListener(listener) }
    }
}


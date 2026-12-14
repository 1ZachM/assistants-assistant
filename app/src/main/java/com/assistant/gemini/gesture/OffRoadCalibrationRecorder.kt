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
    val validGyroSamples: Int = 0,
    val validShockSamples: Int = 0,
    val gyroStatus: MeasurementStatus = MeasurementStatus.MISSING,
    val shockStatus: MeasurementStatus = MeasurementStatus.MISSING,
    val liveTerrain: TerrainState = TerrainState.STATIONARY,
    val activeSourceLabel: String = "Phone IMU",
    val mountLocation: PhoneMountLocation = PhoneMountLocation.HANDLEBAR,
    val recommendation: OffRoadCalibrationRecommendation? = null,
    val error: String? = null
)

/**
 * Hardware IMU & Vehicle-Computer telemetry recorder for Motorcycle Off-Road Learning Mode.
 * Uses [OffRoadRideCalibrator] (O(1) constant-memory streaming statistics), mount-specific
 * harmonic scaling, and explicit 4-state measurement validity (`VALID`, `MISSING`, `STALE`,
 * `INVALID`) per axis so a missing sensor never masquerades as smooth riding.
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
    @Volatile private var activeMount: PhoneMountLocation = PhoneMountLocation.HANDLEBAR
    @Volatile private var hasGyroHardware = false
    @Volatile private var hasShockHardware = false
    @Volatile private var lastGyroEventMs = 0L
    @Volatile private var lastShockEventMs = 0L
    @Volatile private var phoneGyroDegS: Float? = null
    @Volatile private var phoneShockG: Float? = null

    @Volatile private var latestGyroDegS = 0f
    @Volatile private var latestShockG = 0f
    @Volatile private var latestGyroStatus = MeasurementStatus.MISSING
    @Volatile private var latestShockStatus = MeasurementStatus.MISSING
    @Volatile private var peakGyro = 0f
    @Volatile private var peakShock = 0f
    @Volatile private var latestSourceLabel = "Phone IMU"
    @Volatile private var latestTerrain = TerrainState.STATIONARY
    @Volatile private var running = false
    private var timerJob: Job? = null

    private fun currentPhoneGyroStatus(now: Long): MeasurementStatus = when {
        !hasGyroHardware -> MeasurementStatus.MISSING
        lastGyroEventMs == 0L -> MeasurementStatus.MISSING
        now - lastGyroEventMs > PHONE_SENSOR_STALE_MS -> MeasurementStatus.STALE
        phoneGyroDegS == null || !phoneGyroDegS!!.isFinite() || phoneGyroDegS!! < 0f -> MeasurementStatus.INVALID
        else -> MeasurementStatus.VALID
    }

    private fun currentPhoneShockStatus(now: Long): MeasurementStatus = when {
        !hasShockHardware -> MeasurementStatus.MISSING
        lastShockEventMs == 0L -> MeasurementStatus.MISSING
        now - lastShockEventMs > PHONE_SENSOR_STALE_MS -> MeasurementStatus.STALE
        phoneShockG == null || !phoneShockG!!.isFinite() || phoneShockG!! < 0f -> MeasurementStatus.INVALID
        else -> MeasurementStatus.VALID
    }

    private fun recordEffectiveSample(now: Long) {
        val gStatus = currentPhoneGyroStatus(now)
        val sStatus = currentPhoneShockStatus(now)
        VehicleTelemetryBridge.updatePhoneSensorHealth(
            gyroStatus = gStatus,
            gyroLastValidMs = lastGyroEventMs,
            shockStatus = sStatus,
            shockLastValidMs = lastShockEventMs,
            nowMs = now
        )
        val resolved = VehicleTelemetryBridge.resolveEffectiveMotion(
            phoneGyroDegS = phoneGyroDegS,
            phoneGyroStatus = gStatus,
            phoneShockG = phoneShockG,
            phoneShockStatus = sStatus,
            source = activeSource,
            nowMs = now
        )
        latestGyroStatus = resolved.gyroStatus
        latestShockStatus = resolved.shockStatus
        latestSourceLabel = resolved.sourceLabel
        if (resolved.hasValidGyro) {
            latestGyroDegS = resolved.gyroDegPerSec
            if (latestGyroDegS > peakGyro) peakGyro = latestGyroDegS
        }
        if (resolved.hasValidShock) {
            latestShockG = resolved.shockG
            if (latestShockG > peakShock) peakShock = latestShockG
        }

        calibrator.recordSample(
            gyroDegPerSec = resolved.gyroValue,
            shockG = resolved.shockValue,
            timestampMs = now,
            gyroStatus = resolved.gyroStatus,
            shockStatus = resolved.shockStatus
        )
        latestTerrain = terrainClassifier.recordAndClassify(
            gyroDegPerSec = resolved.gyroValue,
            shockG = resolved.shockValue,
            timestampMs = now,
            speedKph = resolved.speedKph,
            gyroStatus = resolved.gyroStatus,
            shockStatus = resolved.shockStatus
        ).terrain
    }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!running) return
            val now = System.currentTimeMillis()
            when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> {
                    val v = guardMath.gyroRadPerSecToDegPerSec(
                        event.values[0], event.values[1], event.values[2]
                    )
                    phoneGyroDegS = v
                    if (v.isFinite() && v >= 0f) lastGyroEventMs = now
                    recordEffectiveSample(now)
                }

                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    val v = guardMath.linearAccelMps2ToG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    phoneShockG = v
                    if (v.isFinite() && v >= 0f) lastShockEventMs = now
                    recordEffectiveSample(now)
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    val v = guardMath.rawAccelMps2ToLinearG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    phoneShockG = v
                    if (v.isFinite() && v >= 0f) lastShockEventMs = now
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
        telemetrySource: MotionTelemetrySource = MotionTelemetrySource.PHONE_IMU,
        mountLocation: PhoneMountLocation = PhoneMountLocation.HANDLEBAR
    ) {
        stopSensors()
        activeSource = telemetrySource
        activeMount = mountLocation
        val sm = sensorManager
        val gyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val linAccel = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        hasGyroHardware = gyro != null
        hasShockHardware = linAccel != null

        if (telemetrySource == MotionTelemetrySource.PHONE_IMU && gyro == null && linAccel == null) {
            _state.value = OffRoadCalibrationUiState(
                mountLocation = mountLocation,
                error = "No gyroscope or accelerometer sensor found."
            )
            return
        }

        guardMath.reset()
        calibrator.reset()
        terrainClassifier.reset()
        lastGyroEventMs = 0L
        lastShockEventMs = 0L
        phoneGyroDegS = null
        phoneShockG = null
        latestGyroDegS = 0f
        latestShockG = 0f
        latestGyroStatus = if (hasGyroHardware) MeasurementStatus.STALE else MeasurementStatus.MISSING
        latestShockStatus = if (hasShockHardware) MeasurementStatus.STALE else MeasurementStatus.MISSING
        peakGyro = 0f
        peakShock = 0f
        latestSourceLabel = telemetrySource.shortLabel
        latestTerrain = TerrainState.STATIONARY
        running = true

        if (telemetrySource != MotionTelemetrySource.VEHICLE_COMPUTER_ONLY && sm != null) {
            gyro?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
            linAccel?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        }

        val startMs = System.currentTimeMillis()
        _state.value = OffRoadCalibrationUiState(
            isLearning = true,
            elapsedSec = 0f,
            targetDurationSec = durationSec,
            gyroStatus = latestGyroStatus,
            shockStatus = latestShockStatus,
            activeSourceLabel = telemetrySource.shortLabel,
            mountLocation = mountLocation
        )

        timerJob = scope.launch {
            while (running) {
                val now = System.currentTimeMillis()
                if (activeSource == MotionTelemetrySource.VEHICLE_COMPUTER_ONLY) {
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
                    validGyroSamples = calibrator.validGyroCount(),
                    validShockSamples = calibrator.validShockCount(),
                    gyroStatus = latestGyroStatus,
                    shockStatus = latestShockStatus,
                    liveTerrain = latestTerrain,
                    activeSourceLabel = latestSourceLabel,
                    mountLocation = activeMount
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
        val rec = calibrator.calculateRecommendation(mountLocation = activeMount)
        _state.value = _state.value.copy(
            isLearning = false,
            peakGyroDegS = peakGyro,
            peakShockG = peakShock,
            sampleCount = rec.sampleCount,
            validGyroSamples = rec.validGyroSamples,
            validShockSamples = rec.validShockSamples,
            gyroStatus = latestGyroStatus,
            shockStatus = latestShockStatus,
            liveTerrain = rec.detectedTerrain,
            activeSourceLabel = latestSourceLabel,
            mountLocation = activeMount,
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

    companion object {
        private const val PHONE_SENSOR_STALE_MS = 2_500L
    }
}

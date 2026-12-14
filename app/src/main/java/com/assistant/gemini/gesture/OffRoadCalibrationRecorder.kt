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
    val recommendation: OffRoadCalibrationRecommendation? = null,
    val error: String? = null
)

/**
 * Hardware IMU sensor recorder for Motorcycle Off-Road Learning Mode.
 * Samples Gyroscope + Linear Accelerometer (with gravity-filtered Accelerometer fallback)
 * during a timed or free-form test ride and computes tailored off-road damping & auto-pause thresholds.
 */
class OffRoadCalibrationRecorder(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val guardMath = RideMotionGuard()
    private val calibrator = OffRoadRideCalibrator()

    private val _state = MutableStateFlow(OffRoadCalibrationUiState())
    val state: StateFlow<OffRoadCalibrationUiState> = _state.asStateFlow()

    @Volatile private var latestGyroDegS = 0f
    @Volatile private var latestShockG = 0f
    @Volatile private var peakGyro = 0f
    @Volatile private var peakShock = 0f
    @Volatile private var running = false
    private var timerJob: Job? = null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!running) return
            val now = System.currentTimeMillis()
            when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> {
                    latestGyroDegS = guardMath.gyroRadPerSecToDegPerSec(
                        event.values[0], event.values[1], event.values[2]
                    )
                    if (latestGyroDegS > peakGyro) peakGyro = latestGyroDegS
                    calibrator.recordSample(latestGyroDegS, latestShockG, now)
                }

                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    latestShockG = guardMath.linearAccelMps2ToG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    if (latestShockG > peakShock) peakShock = latestShockG
                    calibrator.recordSample(latestGyroDegS, latestShockG, now)
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    latestShockG = guardMath.rawAccelMps2ToLinearG(
                        event.values[0], event.values[1], event.values[2]
                    )
                    if (latestShockG > peakShock) peakShock = latestShockG
                    calibrator.recordSample(latestGyroDegS, latestShockG, now)
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /**
     * Starts sampling IMU motion. Pass `durationSec = 0` for Free-Ride mode (runs until [finishAndCalculate]).
     */
    fun startLearning(durationSec: Int = 30) {
        stopSensors()
        val sm = sensorManager
        if (sm == null) {
            _state.value = OffRoadCalibrationUiState(error = "Motion sensors unavailable on this device.")
            return
        }

        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val linAccel = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (gyro == null && linAccel == null) {
            _state.value = OffRoadCalibrationUiState(error = "No gyroscope or accelerometer sensor found.")
            return
        }

        guardMath.reset()
        calibrator.reset()
        latestGyroDegS = 0f
        latestShockG = 0f
        peakGyro = 0f
        peakShock = 0f
        running = true

        gyro?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        linAccel?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }

        val startMs = System.currentTimeMillis()
        _state.value = OffRoadCalibrationUiState(
            isLearning = true,
            elapsedSec = 0f,
            targetDurationSec = durationSec
        )

        timerJob = scope.launch {
            while (running) {
                val elapsedSec = (System.currentTimeMillis() - startMs) / 1000f
                _state.value = _state.value.copy(
                    isLearning = true,
                    elapsedSec = elapsedSec,
                    liveGyroDegS = latestGyroDegS,
                    liveShockG = latestShockG,
                    peakGyroDegS = peakGyro,
                    peakShockG = peakShock,
                    sampleCount = calibrator.sampleCount()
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

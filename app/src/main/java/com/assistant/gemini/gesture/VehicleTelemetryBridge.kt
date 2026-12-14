package com.assistant.gemini.gesture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs

/**
 * Motion & vehicle telemetry packet supplied by a motorcycle's onboard computer, CAN-bus / OBD-II
 * adapter, Rally/DMD2/Carpe Iter bridge, or Tasker integration via
 * [VehicleTelemetryBridge.ACTION_VEHICLE_TELEMETRY].
 */
data class VehicleTelemetryPacket(
    val speedKph: Float? = null,
    val leanAngleDeg: Float? = null,
    val gyroDegPerSec: Float? = null,
    val shockG: Float? = null,
    val rpm: Int? = null,
    val gear: Int? = null,
    val sourceName: String = "Bike Computer",
    val timestampMs: Long = System.currentTimeMillis(),
    val authToken: String = ""
)

/**
 * Optional integrity & sender authentication policy for [VehicleTelemetryReceiver] broadcasts.
 * Leaving both fields empty keeps open interoperability while still enforcing numeric finiteness,
 * physical range validation, freshness, and future-timestamp rejection.
 */
data class TelemetrySecurityPolicy(
    val requiredAuthToken: String = "",
    val allowedSourceNames: Set<String> = emptySet()
)

data class TelemetryValidationResult(
    val accepted: Boolean,
    val status: MeasurementStatus,
    val rejectionReason: String = ""
)

/**
 * Resolved motion sample explicitly separating **Valid** (including valid `0.0`), **Missing**,
 * **Stale**, and **Invalid** readings per sensor channel so incomplete telemetry never masquerades
 * as smooth riding.
 */
data class ResolvedMotionSample(
    val gyroValue: Float?,
    val shockValue: Float?,
    val gyroStatus: MeasurementStatus,
    val shockStatus: MeasurementStatus,
    val speedKph: Float?,
    val leanAngleDeg: Float?,
    val usingVehicleComputer: Boolean,
    val sourceLabel: String
) {
    val hasValidGyro: Boolean get() = gyroStatus == MeasurementStatus.VALID && gyroValue != null
    val hasValidShock: Boolean get() = shockStatus == MeasurementStatus.VALID && shockValue != null
    val gyroDegPerSec: Float get() = if (hasValidGyro) gyroValue!! else 0f
    val shockG: Float get() = if (hasValidShock) shockValue!! else 0f
}

/**
 * Live riding context published by either [HandGestureCameraService] (Phone IMU + Bike Telemetry)
 * or direct vehicle-computer packets, consumed by [com.assistant.gemini.assistant.AssistantOrchestrator]
 * for context-sensitive voice behavior and shown live in Settings.
 */
data class RideContextSnapshot(
    val terrain: TerrainState = TerrainState.STATIONARY,
    val assistantContext: RideAssistantContext = RideAssistantContext.STATIONARY,
    val effectiveDamping: Float = 0f,
    val speedKph: Float? = null,
    val leanAngleDeg: Float? = null,
    val telemetrySourceLabel: String = "Phone IMU",
    val updatedAtMs: Long = 0L
) {
    fun isFresh(nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = 15_000L): Boolean =
        updatedAtMs > 0L && (nowMs - updatedAtMs) in 0L..maxAgeMs

    fun formatForSystemPrompt(nowMs: Long = System.currentTimeMillis()): String {
        if (!isFresh(nowMs)) return ""
        val speedPart = speedKph?.let { String.format(Locale.US, " | Speed: %.0f km/h (%.0f mph)", it, it * 0.621371f) }.orEmpty()
        val leanPart = leanAngleDeg?.let { String.format(Locale.US, " | Lean: %.0f°", abs(it)) }.orEmpty()
        return buildString {
            appendLine("\n[LIVE MOTORCYCLE RIDING CONTEXT]")
            appendLine("Riding State: ${assistantContext.label} | Detected Terrain: ${terrain.label}$speedPart$leanPart | Source: $telemetrySourceLabel")
            appendLine("Behavior Rule: ${assistantContext.promptGuidance}")
        }
    }
}

/**
 * Process-wide singleton bridge for **Vehicle Computer Integration**, **Telemetry Integrity
 * Validation**, **Sensor Freshness Health**, and **Context-Sensitive Assistant**.
 */
object VehicleTelemetryBridge {

    const val ACTION_VEHICLE_TELEMETRY = "com.assistant.gemini.ACTION_VEHICLE_TELEMETRY"
    const val DEFAULT_FRESHNESS_MS = 3_000L
    const val MAX_INGEST_AGE_MS = 5_000L
    const val MAX_FUTURE_SKEW_MS = 2_000L

    const val MAX_SPEED_KPH = 400f
    const val MAX_LEAN_DEG = 85f
    const val MAX_GYRO_DEG_S = 2_000f
    const val MAX_SHOCK_G = 30f
    const val MAX_RPM = 25_000
    const val MIN_GEAR = -1
    const val MAX_GEAR = 8

    private val standaloneTerrainClassifier = TerrainClassifier()

    @Volatile
    private var securityPolicy: TelemetrySecurityPolicy = TelemetrySecurityPolicy()

    private val _latestPacket = MutableStateFlow<VehicleTelemetryPacket?>(null)
    val latestPacket: StateFlow<VehicleTelemetryPacket?> = _latestPacket.asStateFlow()

    private val _rideContext = MutableStateFlow(RideContextSnapshot())
    val rideContext: StateFlow<RideContextSnapshot> = _rideContext.asStateFlow()

    private val _sensorHealth = MutableStateFlow(SensorHealthSummary())
    val sensorHealth: StateFlow<SensorHealthSummary> = _sensorHealth.asStateFlow()

    @Synchronized
    fun reset() {
        standaloneTerrainClassifier.reset()
        securityPolicy = TelemetrySecurityPolicy()
        _latestPacket.value = null
        _rideContext.value = RideContextSnapshot()
        _sensorHealth.value = SensorHealthSummary()
    }

    fun setSecurityPolicy(policy: TelemetrySecurityPolicy) {
        securityPolicy = policy
    }

    fun getSecurityPolicy(): TelemetrySecurityPolicy = securityPolicy

    /**
     * Validates numeric finiteness, physical ranges, timestamp freshness, future clock skew, and
     * optional source identity / auth token before accepting any external telemetry packet.
     */
    fun validatePacket(
        packet: VehicleTelemetryPacket,
        policy: TelemetrySecurityPolicy = securityPolicy,
        nowMs: Long = System.currentTimeMillis()
    ): TelemetryValidationResult {
        // 1. Optional auth token & allowed source name check
        val requiredToken = policy.requiredAuthToken.trim()
        if (requiredToken.isNotEmpty() && packet.authToken.trim() != requiredToken) {
            return TelemetryValidationResult(false, MeasurementStatus.INVALID, "Invalid or missing telemetry auth_token")
        }
        val cleanSource = packet.sourceName.trim()
        if (policy.allowedSourceNames.isNotEmpty()) {
            val allowed = policy.allowedSourceNames.any { it.equals(cleanSource, ignoreCase = true) }
            if (!allowed) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "Unauthorized telemetry source '$cleanSource'")
            }
        }

        // 2. Timestamp sanity: reject unexpected future timestamps & already-stale packets
        if (packet.timestampMs <= 0L) {
            return TelemetryValidationResult(false, MeasurementStatus.INVALID, "Non-positive timestamp")
        }
        if (packet.timestampMs > nowMs + MAX_FUTURE_SKEW_MS) {
            val skewMs = packet.timestampMs - nowMs
            return TelemetryValidationResult(false, MeasurementStatus.INVALID, "Unexpected future timestamp (+${skewMs}ms)")
        }
        if (nowMs - packet.timestampMs > MAX_INGEST_AGE_MS) {
            val ageMs = nowMs - packet.timestampMs
            return TelemetryValidationResult(false, MeasurementStatus.STALE, "Stale telemetry packet (${ageMs}ms old)")
        }

        // 3. Ensure at least one telemetry field is present
        if (packet.speedKph == null &&
            packet.leanAngleDeg == null &&
            packet.gyroDegPerSec == null &&
            packet.shockG == null &&
            packet.rpm == null &&
            packet.gear == null
        ) {
            return TelemetryValidationResult(false, MeasurementStatus.MISSING, "Empty telemetry packet")
        }

        // 4. Numeric finiteness + reasonable physical bounds
        packet.speedKph?.let { v ->
            if (!v.isFinite() || v < 0f || v > MAX_SPEED_KPH) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "speed_kph out of range ($v)")
            }
        }
        packet.leanAngleDeg?.let { v ->
            if (!v.isFinite() || v < -MAX_LEAN_DEG || v > MAX_LEAN_DEG) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "lean_angle_deg out of range ($v)")
            }
        }
        packet.gyroDegPerSec?.let { v ->
            if (!v.isFinite() || v < 0f || v > MAX_GYRO_DEG_S) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "gyro_deg_s out of range ($v)")
            }
        }
        packet.shockG?.let { v ->
            if (!v.isFinite() || v < 0f || v > MAX_SHOCK_G) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "shock_g out of range ($v)")
            }
        }
        packet.rpm?.let { v ->
            if (v < 0 || v > MAX_RPM) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "rpm out of range ($v)")
            }
        }
        packet.gear?.let { v ->
            if (v < MIN_GEAR || v > MAX_GEAR) {
                return TelemetryValidationResult(false, MeasurementStatus.INVALID, "gear out of range ($v)")
            }
        }

        return TelemetryValidationResult(true, MeasurementStatus.VALID)
    }

    @Synchronized
    fun ingest(
        packet: VehicleTelemetryPacket,
        nowMs: Long = packet.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        policy: TelemetrySecurityPolicy = securityPolicy
    ): TelemetryValidationResult {
        val validation = validatePacket(packet, policy = policy, nowMs = nowMs)
        if (!validation.accepted) {
            val cur = _sensorHealth.value
            _sensorHealth.value = cur.copy(
                vehicleComputer = SensorChannelHealth(
                    status = validation.status,
                    label = packet.sourceName.ifBlank { "Vehicle Computer" },
                    lastValidMs = cur.vehicleComputer.lastValidMs,
                    detail = validation.rejectionReason
                ),
                rejectedPacketCount = cur.rejectedPacketCount + 1,
                lastRejectionReason = validation.rejectionReason
            )
            return validation
        }

        _latestPacket.value = packet
        val cur = _sensorHealth.value
        _sensorHealth.value = cur.copy(
            vehicleComputer = SensorChannelHealth(
                status = MeasurementStatus.VALID,
                label = packet.sourceName.ifBlank { "Bike Computer" },
                lastValidMs = packet.timestampMs,
                detail = "Fresh"
            )
        )

        // Update standalone RideContextSnapshot only using genuinely valid sensor axes!
        if (packet.gyroDegPerSec != null || packet.shockG != null || packet.speedKph != null) {
            val snapshot = standaloneTerrainClassifier.recordAndClassify(
                gyroDegPerSec = packet.gyroDegPerSec,
                shockG = packet.shockG,
                timestampMs = packet.timestampMs,
                speedKph = packet.speedKph,
                gyroStatus = if (packet.gyroDegPerSec != null) MeasurementStatus.VALID else MeasurementStatus.MISSING,
                shockStatus = if (packet.shockG != null) MeasurementStatus.VALID else MeasurementStatus.MISSING
            )
            _rideContext.value = _rideContext.value.copy(
                terrain = snapshot.terrain,
                assistantContext = snapshot.assistantContext,
                speedKph = packet.speedKph,
                leanAngleDeg = packet.leanAngleDeg,
                telemetrySourceLabel = packet.sourceName.ifBlank { "Bike Computer" },
                updatedAtMs = packet.timestampMs
            )
        }
        return validation
    }

    fun isFresh(
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_FRESHNESS_MS
    ): Boolean {
        val pkt = _latestPacket.value ?: return false
        val age = nowMs - pkt.timestampMs
        return age in 0L..maxAgeMs
    }

    fun updatePhoneSensorHealth(
        gyroStatus: MeasurementStatus,
        gyroLastValidMs: Long,
        shockStatus: MeasurementStatus,
        shockLastValidMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_FRESHNESS_MS
    ) {
        val cur = _sensorHealth.value
        val bikePkt = _latestPacket.value
        val bikeHealth = when {
            bikePkt == null && cur.rejectedPacketCount > 0 -> cur.vehicleComputer
            bikePkt == null -> SensorChannelHealth(MeasurementStatus.MISSING, "Vehicle Computer", 0L, "No packets")
            (nowMs - bikePkt.timestampMs) in 0L..maxAgeMs -> SensorChannelHealth(
                MeasurementStatus.VALID,
                bikePkt.sourceName.ifBlank { "Bike Computer" },
                bikePkt.timestampMs,
                "Fresh"
            )
            else -> SensorChannelHealth(
                MeasurementStatus.STALE,
                bikePkt.sourceName.ifBlank { "Bike Computer" },
                bikePkt.timestampMs,
                "Stale (${((nowMs - bikePkt.timestampMs) / 1000L).coerceAtLeast(1L)}s ago)"
            )
        }
        _sensorHealth.value = cur.copy(
            phoneGyro = SensorChannelHealth(gyroStatus, "Phone Gyro", gyroLastValidMs, gyroStatus.label),
            phoneShock = SensorChannelHealth(shockStatus, "Phone Shock", shockLastValidMs, shockStatus.label),
            vehicleComputer = bikeHealth
        )
    }

    /**
     * Compatibility overload assuming both phone IMU axes are present and fresh.
     */
    fun resolveEffectiveMotion(
        phoneGyroDegS: Float,
        phoneShockG: Float,
        source: MotionTelemetrySource,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_FRESHNESS_MS
    ): ResolvedMotionSample = resolveEffectiveMotion(
        phoneGyroDegS = phoneGyroDegS,
        phoneGyroStatus = if (phoneGyroDegS.isFinite() && phoneGyroDegS >= 0f) MeasurementStatus.VALID else MeasurementStatus.INVALID,
        phoneShockG = phoneShockG,
        phoneShockStatus = if (phoneShockG.isFinite() && phoneShockG >= 0f) MeasurementStatus.VALID else MeasurementStatus.INVALID,
        source = source,
        nowMs = nowMs,
        maxAgeMs = maxAgeMs
    )

    /**
     * Resolves effective gyro and shock readings while preserving exact per-channel
     * [MeasurementStatus] (`VALID`, `MISSING`, `STALE`, `INVALID`) so missing or stale axes are
     * never silently cast to `0.0`.
     */
    fun resolveEffectiveMotion(
        phoneGyroDegS: Float?,
        phoneGyroStatus: MeasurementStatus,
        phoneShockG: Float?,
        phoneShockStatus: MeasurementStatus,
        source: MotionTelemetrySource,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_FRESHNESS_MS
    ): ResolvedMotionSample {
        val pkt = _latestPacket.value
        val freshBike = pkt != null && (nowMs - pkt.timestampMs) in 0L..maxAgeMs
        val staleBike = pkt != null && !freshBike

        val cleanPhoneGyro = if (phoneGyroStatus == MeasurementStatus.VALID && phoneGyroDegS != null && phoneGyroDegS.isFinite() && phoneGyroDegS >= 0f) {
            phoneGyroDegS
        } else {
            null
        }
        val cleanPhoneShock = if (phoneShockStatus == MeasurementStatus.VALID && phoneShockG != null && phoneShockG.isFinite() && phoneShockG >= 0f) {
            phoneShockG
        } else {
            null
        }
        val effPhoneGyroStatus = if (cleanPhoneGyro != null) MeasurementStatus.VALID else phoneGyroStatus
        val effPhoneShockStatus = if (cleanPhoneShock != null) MeasurementStatus.VALID else phoneShockStatus

        return when (source) {
            MotionTelemetrySource.PHONE_IMU -> ResolvedMotionSample(
                gyroValue = cleanPhoneGyro,
                shockValue = cleanPhoneShock,
                gyroStatus = effPhoneGyroStatus,
                shockStatus = effPhoneShockStatus,
                speedKph = if (freshBike) pkt.speedKph else null,
                leanAngleDeg = if (freshBike) pkt.leanAngleDeg else null,
                usingVehicleComputer = false,
                sourceLabel = "Phone IMU"
            )

            MotionTelemetrySource.VEHICLE_COMPUTER_WITH_FALLBACK -> {
                if (freshBike && (pkt.gyroDegPerSec != null || pkt.shockG != null)) {
                    val gyroVal = pkt.gyroDegPerSec ?: cleanPhoneGyro
                    val gyroSt = if (pkt.gyroDegPerSec != null) MeasurementStatus.VALID else effPhoneGyroStatus
                    val shockVal = pkt.shockG ?: cleanPhoneShock
                    val shockSt = if (pkt.shockG != null) MeasurementStatus.VALID else effPhoneShockStatus
                    ResolvedMotionSample(
                        gyroValue = gyroVal,
                        shockValue = shockVal,
                        gyroStatus = gyroSt,
                        shockStatus = shockSt,
                        speedKph = pkt.speedKph,
                        leanAngleDeg = pkt.leanAngleDeg,
                        usingVehicleComputer = true,
                        sourceLabel = pkt.sourceName.ifBlank { "Bike Computer" }
                    )
                } else {
                    ResolvedMotionSample(
                        gyroValue = cleanPhoneGyro,
                        shockValue = cleanPhoneShock,
                        gyroStatus = effPhoneGyroStatus,
                        shockStatus = effPhoneShockStatus,
                        speedKph = if (freshBike) pkt.speedKph else null,
                        leanAngleDeg = if (freshBike) pkt.leanAngleDeg else null,
                        usingVehicleComputer = false,
                        sourceLabel = if (staleBike) "Phone IMU (Bike Stale Fallback)" else "Phone IMU (Fallback)"
                    )
                }
            }

            MotionTelemetrySource.VEHICLE_COMPUTER_ONLY -> {
                if (freshBike) {
                    ResolvedMotionSample(
                        gyroValue = pkt.gyroDegPerSec,
                        shockValue = pkt.shockG,
                        gyroStatus = if (pkt.gyroDegPerSec != null) MeasurementStatus.VALID else MeasurementStatus.MISSING,
                        shockStatus = if (pkt.shockG != null) MeasurementStatus.VALID else MeasurementStatus.MISSING,
                        speedKph = pkt.speedKph,
                        leanAngleDeg = pkt.leanAngleDeg,
                        usingVehicleComputer = true,
                        sourceLabel = pkt.sourceName.ifBlank { "Bike Computer" }
                    )
                } else {
                    val absentStatus = if (staleBike) MeasurementStatus.STALE else MeasurementStatus.MISSING
                    ResolvedMotionSample(
                        gyroValue = null,
                        shockValue = null,
                        gyroStatus = absentStatus,
                        shockStatus = absentStatus,
                        speedKph = null,
                        leanAngleDeg = null,
                        usingVehicleComputer = false,
                        sourceLabel = if (staleBike) "Bike Computer (Stale)" else "Bike Computer (Waiting)"
                    )
                }
            }
        }
    }

    fun updateRideContext(snapshot: RideContextSnapshot) {
        _rideContext.value = snapshot
    }
}

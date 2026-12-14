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
    val timestampMs: Long = System.currentTimeMillis()
)

data class ResolvedMotionSample(
    val gyroDegPerSec: Float,
    val shockG: Float,
    val speedKph: Float?,
    val leanAngleDeg: Float?,
    val usingVehicleComputer: Boolean,
    val sourceLabel: String
)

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
 * Process-wide singleton bridge for **Vehicle Computer Integration** & **Context-Sensitive Assistant**.
 *
 * Accepts real-time motorcycle telemetry over broadcast intents (`ACTION_VEHICLE_TELEMETRY`) from
 * CAN-bus/OBD-II adapters, Rally controllers, or Tasker, enforces freshness timeouts with seamless
 * Phone IMU fallback, and publishes the live [RideContextSnapshot] to the gesture engine,
 * off-road calibrator, and AI assistant prompt builder.
 */
object VehicleTelemetryBridge {

    const val ACTION_VEHICLE_TELEMETRY = "com.assistant.gemini.ACTION_VEHICLE_TELEMETRY"
    const val DEFAULT_FRESHNESS_MS = 3_000L

    private val standaloneTerrainClassifier = TerrainClassifier()

    private val _latestPacket = MutableStateFlow<VehicleTelemetryPacket?>(null)
    val latestPacket: StateFlow<VehicleTelemetryPacket?> = _latestPacket.asStateFlow()

    private val _rideContext = MutableStateFlow(RideContextSnapshot())
    val rideContext: StateFlow<RideContextSnapshot> = _rideContext.asStateFlow()

    @Synchronized
    fun reset() {
        standaloneTerrainClassifier.reset()
        _latestPacket.value = null
        _rideContext.value = RideContextSnapshot()
    }

    @Synchronized
    fun ingest(packet: VehicleTelemetryPacket) {
        _latestPacket.value = packet

        // Also keep live RideContextSnapshot updated even when the front-camera gesture service is off,
        // so Context-Sensitive Assistant automatically reacts to bike computer telemetry!
        val gyro = packet.gyroDegPerSec ?: 0f
        val shock = packet.shockG ?: 0f
        val snapshot = standaloneTerrainClassifier.recordAndClassify(
            gyroDegPerSec = gyro,
            shockG = shock,
            timestampMs = packet.timestampMs,
            speedKph = packet.speedKph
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

    fun isFresh(
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_FRESHNESS_MS
    ): Boolean {
        val pkt = _latestPacket.value ?: return false
        val age = nowMs - pkt.timestampMs
        return age in 0L..maxAgeMs
    }

    /**
     * Resolves the effective gyro (`deg/s`), shock (`G`), and optional speed/lean values according
     * to the configured [MotionTelemetrySource]:
     * - [MotionTelemetrySource.PHONE_IMU]: always uses phone sensors (still attaches fresh bike speed/lean metadata if present).
     * - [MotionTelemetrySource.VEHICLE_COMPUTER_WITH_FALLBACK]: uses vehicle computer motion when fresh (`<= 3s`), falling back to phone IMU seamlessly if telemetry goes stale or omits an axis.
     * - [MotionTelemetrySource.VEHICLE_COMPUTER_ONLY]: uses vehicle computer motion exclusively (reports `0f` when stale/absent).
     */
    fun resolveEffectiveMotion(
        phoneGyroDegS: Float,
        phoneShockG: Float,
        source: MotionTelemetrySource,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_FRESHNESS_MS
    ): ResolvedMotionSample {
        val pkt = _latestPacket.value
        val fresh = pkt != null && (nowMs - pkt.timestampMs) in 0L..maxAgeMs

        return when (source) {
            MotionTelemetrySource.PHONE_IMU -> ResolvedMotionSample(
                gyroDegPerSec = phoneGyroDegS.coerceAtLeast(0f),
                shockG = phoneShockG.coerceAtLeast(0f),
                speedKph = if (fresh) pkt?.speedKph else null,
                leanAngleDeg = if (fresh) pkt?.leanAngleDeg else null,
                usingVehicleComputer = false,
                sourceLabel = "Phone IMU"
            )

            MotionTelemetrySource.VEHICLE_COMPUTER_WITH_FALLBACK -> {
                if (fresh && pkt != null && (pkt.gyroDegPerSec != null || pkt.shockG != null)) {
                    val bikeGyro = pkt.gyroDegPerSec?.coerceAtLeast(0f) ?: phoneGyroDegS.coerceAtLeast(0f)
                    val bikeShock = pkt.shockG?.coerceAtLeast(0f) ?: phoneShockG.coerceAtLeast(0f)
                    ResolvedMotionSample(
                        gyroDegPerSec = bikeGyro,
                        shockG = bikeShock,
                        speedKph = pkt.speedKph,
                        leanAngleDeg = pkt.leanAngleDeg,
                        usingVehicleComputer = true,
                        sourceLabel = pkt.sourceName.ifBlank { "Bike Computer" }
                    )
                } else {
                    ResolvedMotionSample(
                        gyroDegPerSec = phoneGyroDegS.coerceAtLeast(0f),
                        shockG = phoneShockG.coerceAtLeast(0f),
                        speedKph = if (fresh) pkt?.speedKph else null,
                        leanAngleDeg = if (fresh) pkt?.leanAngleDeg else null,
                        usingVehicleComputer = false,
                        sourceLabel = "Phone IMU (Fallback)"
                    )
                }
            }

            MotionTelemetrySource.VEHICLE_COMPUTER_ONLY -> {
                if (fresh && pkt != null) {
                    ResolvedMotionSample(
                        gyroDegPerSec = (pkt.gyroDegPerSec ?: 0f).coerceAtLeast(0f),
                        shockG = (pkt.shockG ?: 0f).coerceAtLeast(0f),
                        speedKph = pkt.speedKph,
                        leanAngleDeg = pkt.leanAngleDeg,
                        usingVehicleComputer = true,
                        sourceLabel = pkt.sourceName.ifBlank { "Bike Computer" }
                    )
                } else {
                    ResolvedMotionSample(
                        gyroDegPerSec = 0f,
                        shockG = 0f,
                        speedKph = null,
                        leanAngleDeg = null,
                        usingVehicleComputer = false,
                        sourceLabel = "Bike Computer (Waiting)"
                    )
                }
            }
        }
    }

    fun updateRideContext(snapshot: RideContextSnapshot) {
        _rideContext.value = snapshot
    }
}

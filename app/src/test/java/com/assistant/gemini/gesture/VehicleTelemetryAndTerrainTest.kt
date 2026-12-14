package com.assistant.gemini.gesture

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

class VehicleTelemetryAndTerrainTest {

    @Before
    fun setUp() {
        VehicleTelemetryBridge.reset()
    }

    @Test
    fun streamingQuantileStatsCalculatesAccuratePercentilesAcrossTenThousandSamplesInConstantMemory() {
        val stats = StreamingQuantileStats(maxTrackedValue = 400f, bucketCount = 160)
        // Feed 10,000 samples linearly distributed across 0..200 deg/s + 100 extreme outliers at 350 deg/s
        for (i in 0 until 10_000) {
            stats.add((i % 200).toFloat())
        }
        repeat(100) { stats.add(350f) }

        assertEquals(10_100L, stats.count)
        assertEquals(0f, stats.min, 0.01f)
        assertEquals(350f, stats.max, 0.01f)

        val p50 = stats.percentile(0.50f)
        val p90 = stats.percentile(0.90f)
        val p98 = stats.percentile(0.98f)
        assertTrue("Expected p50 near 100, got $p50", abs(p50 - 101f) <= 5f)
        assertTrue("Expected p90 near 181, got $p90", abs(p90 - 181f) <= 6f)
        assertTrue("Expected p98 near 197..205, got $p98", p98 in 192f..210f)
        assertTrue("Expected RMS > 100, got ${stats.rms}", stats.rms > 100f)
    }

    @Test
    fun offRoadCalibratorStreamsExtendedFreeRideAndOutputsSeparatedDampingAndProtectionConfigs() {
        val calibrator = OffRoadRideCalibrator()
        var ts = 1_000L
        // Simulate 12,000 samples (~20 minutes at 10 Hz) of rough trail riding
        for (i in 0 until 12_000) {
            val violent = i % 25 == 0
            val gyro = if (violent) 215f else 95f + (i % 7) * 5f
            val shock = if (violent) 2.4f else 0.95f + (i % 5) * 0.08f
            calibrator.recordSample(gyro, shock, ts)
            ts += 100L
        }

        assertEquals(12_000L, calibrator.totalSamplesProcessed())
        val rec = calibrator.calculateRecommendation()
        assertEquals(12_000, rec.sampleCount)
        assertTrue(rec.recommendedDampingConfig.clampedDamping >= 1.20f)
        assertTrue(rec.recommendedProtectionConfig.enabled)
        assertTrue(rec.recommendedProtectionConfig.clampedGyroThresholdDegS >= 100f)
        assertTrue(rec.recommendedProtectionConfig.clampedShockThresholdG >= 1.1f)
        assertTrue(rec.rmsGyroDegS > 80f)
        assertTrue(rec.rmsShockG > 0.8f)
    }

    @Test
    fun vibrationDampingAndViolentMotionProtectionOperateIndependently() {
        val guard = RideMotionGuard()
        val dampingOnlyProfile = RidingGestureProfile(
            damping = VibrationDampingConfig(
                dampingLevel = 1.85f,
                helmetMode = true,
                glovesMode = true,
                adaptiveTerrainEnabled = true
            ),
            violentProtection = ViolentMotionProtectionConfig(
                enabled = false, // Protection OFF even while damping is maxed at 185%!
                gyroCutoffDegPerSec = 90f,
                shockCutoffG = 0.9f,
                resumeDelaySec = 2.0f
            )
        )

        // Violent hit must NOT pause when ViolentMotionProtectionConfig.enabled is false
        val statusOff = guard.evaluateSample(250f, 3.0f, 1000L, dampingOnlyProfile)
        assertFalse(statusOff.isPaused)

        // Conversely, low damping (0%) with ViolentMotionProtectionConfig.enabled = true MUST pause!
        val protectionOnly = ViolentMotionProtectionConfig(
            enabled = true,
            gyroCutoffDegPerSec = 110f,
            shockCutoffG = 1.2f,
            resumeDelaySec = 1.0f
        )
        val statusOn = guard.evaluateSample(140f, 0.3f, 2000L, protectionOnly)
        assertTrue(statusOn.isPaused)
        assertTrue(statusOn.justEnteredPause)
    }

    @Test
    fun terrainClassifierDistinguishesStationaryHighwayGravelWashboardRoughTrailAndSingleTrack() {
        // 1. Stationary
        val stationary = TerrainClassifier()
        var t = 1_000L
        var snap = TerrainClassificationSnapshot()
        repeat(24) {
            snap = stationary.recordAndClassify(gyroDegPerSec = 2f, shockG = 0.03f, timestampMs = t, speedKph = 0f)
            t += 100L
        }
        assertEquals(TerrainState.STATIONARY, snap.terrain)
        assertEquals(RideAssistantContext.STATIONARY, snap.assistantContext)

        // 2. Highway Cruise
        val highway = TerrainClassifier()
        t = 10_000L
        repeat(24) { idx ->
            snap = highway.recordAndClassify(
                gyroDegPerSec = 14f + (idx % 4) * 2f,
                shockG = 0.16f + (idx % 3) * 0.04f,
                timestampMs = t,
                speedKph = 95f
            )
            t += 100L
        }
        assertEquals(TerrainState.HIGHWAY_CRUISE, snap.terrain)
        assertEquals(RideAssistantContext.CRUISING, snap.assistantContext)

        // 3. Gravel Road
        val gravel = TerrainClassifier()
        t = 20_000L
        repeat(24) { idx ->
            snap = gravel.recordAndClassify(
                gyroDegPerSec = 40f + (idx % 5) * 4f,
                shockG = 0.45f + (idx % 4) * 0.04f,
                timestampMs = t,
                speedKph = 50f
            )
            t += 100L
        }
        assertEquals(TerrainState.GRAVEL_ROAD, snap.terrain)
        assertEquals(RideAssistantContext.CRUISING, snap.assistantContext)

        // 4. Washboard (rapid rhythmic oscillations crossing 0.55G every ~200ms)
        val washboard = TerrainClassifier()
        t = 30_000L
        repeat(30) { idx ->
            val shock = if (idx % 2 == 0) 0.80f else 0.30f
            snap = washboard.recordAndClassify(
                gyroDegPerSec = 52f + (idx % 3) * 6f,
                shockG = shock,
                timestampMs = t,
                speedKph = 38f
            )
            t += 100L
        }
        assertEquals(TerrainState.WASHBOARD, snap.terrain)
        assertEquals(RideAssistantContext.ROUGH_TERRAIN, snap.assistantContext)

        // 5. Rough Trail
        val roughTrail = TerrainClassifier()
        t = 40_000L
        repeat(24) { idx ->
            snap = roughTrail.recordAndClassify(
                gyroDegPerSec = 92f + (idx % 4) * 5f,
                shockG = 1.05f + (idx % 3) * 0.06f,
                timestampMs = t,
                speedKph = 24f
            )
            t += 100L
        }
        assertEquals(TerrainState.ROUGH_TRAIL, snap.terrain)
        assertEquals(RideAssistantContext.ROUGH_TERRAIN, snap.assistantContext)

        // 6. Aggressive Single-Track
        val singleTrack = TerrainClassifier()
        t = 50_000L
        repeat(24) { idx ->
            val hit = idx % 4 == 0
            snap = singleTrack.recordAndClassify(
                gyroDegPerSec = if (hit) 210f else 125f,
                shockG = if (hit) 2.3f else 1.35f,
                timestampMs = t,
                speedKph = 22f
            )
            t += 100L
        }
        assertEquals(TerrainState.AGGRESSIVE_SINGLE_TRACK, snap.terrain)
        assertEquals(RideAssistantContext.ROUGH_TERRAIN, snap.assistantContext)

        // Adaptive damping lifts effective damping on rough terrain without mutating baseline config
        val baseDamping = VibrationDampingConfig(dampingLevel = 0.65f, adaptiveTerrainEnabled = true)
        val effSingleTrack = TerrainClassifier.computeEffectiveDamping(baseDamping, TerrainState.AGGRESSIVE_SINGLE_TRACK)
        val effStationary = TerrainClassifier.computeEffectiveDamping(baseDamping, TerrainState.STATIONARY)
        assertTrue("Expected boosted damping >= 1.80 on single-track, got $effSingleTrack", effSingleTrack >= 1.80f)
        assertTrue("Expected relaxed damping <= 0.45 when stationary, got $effStationary", effStationary <= 0.45f)
    }

    @Test
    fun vehicleTelemetryBridgeUsesFreshBikeDataAndFallsBackCleanlyToPhoneImuWhenStale() {
        val now = 100_000L
        VehicleTelemetryBridge.ingest(
            VehicleTelemetryPacket(
                speedKph = 72f,
                leanAngleDeg = 18f,
                gyroDegPerSec = 148f,
                shockG = 1.75f,
                rpm = 5400,
                gear = 3,
                sourceName = "KTM CAN-Bus",
                timestampMs = now
            )
        )

        // Fresh (1s later) -> uses Bike Computer data
        val fresh = VehicleTelemetryBridge.resolveEffectiveMotion(
            phoneGyroDegS = 20f,
            phoneShockG = 0.2f,
            source = MotionTelemetrySource.VEHICLE_COMPUTER_WITH_FALLBACK,
            nowMs = now + 1_000L
        )
        assertTrue(fresh.usingVehicleComputer)
        assertEquals(148f, fresh.gyroDegPerSec, 0.01f)
        assertEquals(1.75f, fresh.shockG, 0.01f)
        assertEquals(72f, fresh.speedKph!!, 0.01f)
        assertEquals("KTM CAN-Bus", fresh.sourceLabel)

        // Stale (5s later > 3s timeout) -> automatically falls back to Phone IMU!
        val stale = VehicleTelemetryBridge.resolveEffectiveMotion(
            phoneGyroDegS = 35f,
            phoneShockG = 0.45f,
            source = MotionTelemetrySource.VEHICLE_COMPUTER_WITH_FALLBACK,
            nowMs = now + 5_000L
        )
        assertFalse(stale.usingVehicleComputer)
        assertEquals(35f, stale.gyroDegPerSec, 0.01f)
        assertEquals(0.45f, stale.shockG, 0.01f)
        assertTrue(stale.sourceLabel.contains("Fallback"))

        // Context-Sensitive Assistant prompt guidance includes terrain & speed when fresh
        val ctxPrompt = VehicleTelemetryBridge.rideContext.value.formatForSystemPrompt(nowMs = now + 1_000L)
        assertTrue(ctxPrompt.contains("LIVE MOTORCYCLE RIDING CONTEXT"))
        assertTrue(ctxPrompt.contains("72 km/h"))
        assertTrue(ctxPrompt.contains("KTM CAN-Bus"))
    }

    @Test
    fun vehicleRidingProfileSerializesCleanlyWithSeparatedConfigs() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val profile = VehicleRidingProfile(
            id = "bike-ktm-890",
            name = "KTM 890 Adv R",
            mountLocation = PhoneMountLocation.FAIRING_TOWER,
            damping = VibrationDampingConfig(
                dampingLevel = 1.55f,
                helmetMode = true,
                glovesMode = true,
                adaptiveTerrainEnabled = true
            ),
            violentProtection = ViolentMotionProtectionConfig(
                enabled = true,
                gyroCutoffDegPerSec = 120f,
                shockCutoffG = 1.3f,
                resumeDelaySec = 2.0f
            ),
            telemetrySource = MotionTelemetrySource.VEHICLE_COMPUTER_WITH_FALLBACK,
            contextSensitiveAssistantEnabled = true,
            lastCalibratedSummary = "Motorcycle Off-Road / Rough Trail",
            updatedAtMs = 1_700_000_000_000L
        )

        val encoded = json.encodeToString(profile)
        val decoded = json.decodeFromString<VehicleRidingProfile>(encoded)
        assertEquals(profile, decoded)
        assertEquals(PhoneMountLocation.FAIRING_TOWER, decoded.mountLocation)
        assertEquals(1.55f, decoded.toRidingGestureProfile().clampedDamping, 0.001f)
        assertEquals(120f, decoded.toRidingGestureProfile().clampedGyroThresholdDegS, 0.001f)
    }
}

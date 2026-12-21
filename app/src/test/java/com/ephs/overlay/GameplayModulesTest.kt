package com.ephs.overlay

import com.ephs.overlay.bridge.BridgeEventLog
import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.BridgeStatus
import com.ephs.overlay.bridge.EventSeverity
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import com.ephs.overlay.menu.FeatureAvailability
import com.ephs.overlay.menu.ModMenuRegistry
import com.ephs.overlay.modules.DamageMode
import com.ephs.overlay.modules.FeatureConfirmationState
import com.ephs.overlay.modules.ModuleActionResult
import com.ephs.overlay.modules.OneHitDamageConfig
import com.ephs.overlay.modules.SpeedPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameplayModulesTest {

    private class FakeTargetBridge(
        var supportsOneHit: Boolean = false,
        var supportsSpeed: Boolean = false,
        var verifiedMaxSpeed: Float? = null,
        var clampSpeedCap: Float? = null,
        var omitConfirmation: Boolean = false
    ) : TargetBridge {
        var oneHitCalls = mutableListOf<Pair<Boolean, OneHitDamageConfig>>()
        var selfTestCalls = mutableListOf<OneHitDamageConfig>()
        var speedCalls = mutableListOf<Float>()
        var resetSpeedCount = 0
        var queryLiveCount = 0
        var connectCount = 0
        var disconnectCount = 0
        var currentOneHit = false
        var currentSpeed = 1.0f

        private val _compatibilityState = MutableStateFlow(buildReport())
        override val compatibilityState: StateFlow<TargetCompatibilityReport> =
            _compatibilityState.asStateFlow()

        override fun connect() {
            connectCount++
            _compatibilityState.value = buildReport()
        }

        override fun disconnect() {
            disconnectCount++
            supportsOneHit = false
            supportsSpeed = false
            verifiedMaxSpeed = null
            _compatibilityState.value = buildReport()
        }

        override fun inspectCompatibility(): TargetCompatibilityReport {
            val report = buildReport()
            _compatibilityState.value = report
            return report
        }

        override fun queryLiveState(): TargetCompatibilityReport {
            queryLiveCount++
            val report = buildReport()
            _compatibilityState.value = report
            return report
        }

        override fun setOneHitDamage(
            enabled: Boolean,
            config: OneHitDamageConfig
        ): BridgeOperationResult {
            if (!supportsOneHit) return BridgeOperationResult.Unavailable("No authorized bridge")
            oneHitCalls.add(enabled to config)
            if (omitConfirmation) {
                return BridgeOperationResult.Success(
                    detail = "unconfirmed",
                    actualOneHitEnabled = null
                )
            }
            currentOneHit = enabled
            _compatibilityState.value = buildReport()
            return BridgeOperationResult.Success(
                detail = if (enabled) "enabled (${config.mode.label})" else "disabled",
                actualOneHitEnabled = currentOneHit
            )
        }

        override fun testOneHitDamage(config: OneHitDamageConfig): BridgeOperationResult {
            if (!supportsOneHit) return BridgeOperationResult.Unavailable("No authorized bridge")
            selfTestCalls.add(config)
            return BridgeOperationResult.Success(
                detail = "damage hook reachable (${config.mode.wireName})",
                actualOneHitEnabled = currentOneHit
            )
        }

        override fun setGameSpeed(multiplier: Float): BridgeOperationResult {
            if (!supportsSpeed) return BridgeOperationResult.Unavailable("No authorized bridge")
            val applied = clampSpeedCap?.let { multiplier.coerceAtMost(it) } ?: multiplier
            speedCalls.add(applied)
            if (omitConfirmation) {
                return BridgeOperationResult.Success(
                    detail = "unconfirmed",
                    actualSpeedMultiplier = null
                )
            }
            currentSpeed = applied
            _compatibilityState.value = buildReport()
            return BridgeOperationResult.Success(
                detail = "${applied}x",
                actualSpeedMultiplier = applied,
                verifiedMaxSpeedMultiplier = verifiedMaxSpeed
            )
        }

        override fun resetGameSpeed(): BridgeOperationResult {
            if (!supportsSpeed) return BridgeOperationResult.Unavailable("No authorized bridge")
            resetSpeedCount++
            currentSpeed = 1.0f
            _compatibilityState.value = buildReport()
            return BridgeOperationResult.Success(
                detail = "1x",
                actualSpeedMultiplier = 1.0f,
                verifiedMaxSpeedMultiplier = verifiedMaxSpeed
            )
        }

        override fun getMaxStableSpeedMultiplier(): Float? = verifiedMaxSpeed

        private fun buildReport(): TargetCompatibilityReport {
            val connected = supportsOneHit || supportsSpeed
            return TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = true,
                targetVersionName = "1.0.0-test",
                targetVersionCode = 1L,
                bridgeStatus = if (connected) {
                    BridgeStatus.CONNECTED
                } else {
                    BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE
                },
                supportsOneHitDamage = supportsOneHit,
                supportsGameSpeed = supportsSpeed,
                supportedMaxSpeedMultiplier = verifiedMaxSpeed,
                currentOneHitEnabled = currentOneHit,
                currentSpeedMultiplier = if (supportsSpeed) currentSpeed else null,
                connectedBuildTag = if (connected) "offline-test-1" else null,
                statusDetail = if (connected) "Authorized test harness connected" else "No authorized bridge",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        }
    }

    @Test
    fun unavailableBridge_neverFakesEnabledState() {
        val bridge = FakeTargetBridge(supportsOneHit = false, supportsSpeed = false)
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        val oneHitResult = registry.setOneHitDamage(true)
        assertTrue(oneHitResult is ModuleActionResult.Unavailable)
        assertFalse(registry.oneHitState.value.enabled)
        assertFalse(registry.oneHitState.value.isConfirmedActive)
        assertEquals(FeatureConfirmationState.UNAVAILABLE, registry.oneHitState.value.confirmationState)

        val selfTestResult = registry.runOneHitSelfTest()
        assertTrue(selfTestResult is ModuleActionResult.Unavailable)

        val speedResult = registry.selectSpeedPreset(SpeedPreset.DOUBLE_2X)
        assertTrue(speedResult is ModuleActionResult.Unavailable)
        assertNull(registry.gameSpeedState.value.activePreset)
        assertNull(registry.gameSpeedState.value.activeMultiplier)
        assertEquals(FeatureConfirmationState.UNAVAILABLE, registry.gameSpeedState.value.confirmationState)

        val resetResult = registry.resetGameSpeed()
        assertTrue(resetResult is ModuleActionResult.Unavailable)

        val items = registry.menuItems()
        assertTrue(items.all { it.availability == FeatureAvailability.UNAVAILABLE })
        registry.shutdown()
    }

    @Test
    fun unconfirmedBridgeResponses_neverMarkFeaturesActive() {
        val bridge = FakeTargetBridge(
            supportsOneHit = true,
            supportsSpeed = true,
            verifiedMaxSpeed = 4.0f,
            omitConfirmation = true
        )
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        val ohdRes = registry.setOneHitDamage(true)
        assertTrue(ohdRes is ModuleActionResult.Failed)
        assertFalse(registry.oneHitState.value.isConfirmedActive)
        assertEquals(FeatureConfirmationState.ERROR, registry.oneHitState.value.confirmationState)

        val spdRes = registry.selectSpeedPreset(SpeedPreset.DOUBLE_2X)
        assertTrue(spdRes is ModuleActionResult.Failed)
        assertFalse(registry.gameSpeedState.value.isConfirmedActive)
        assertEquals(FeatureConfirmationState.ERROR, registry.gameSpeedState.value.confirmationState)
        registry.shutdown()
    }

    @Test
    fun authorizedBridge_supportsConfigurableOneHitAndSelfTest() {
        val bridge = FakeTargetBridge(supportsOneHit = true, supportsSpeed = false)
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        val cfg = OneHitDamageConfig(mode = DamageMode.MULTIPLIER_100X, customValue = 100)
        assertTrue(registry.updateOneHitConfig(cfg) is ModuleActionResult.Applied)
        assertEquals(DamageMode.MULTIPLIER_100X, registry.oneHitState.value.config.mode)

        val selfTest = registry.runOneHitSelfTest()
        assertTrue(selfTest is ModuleActionResult.Applied)
        assertEquals(1, bridge.selfTestCalls.size)

        val enableResult = registry.setOneHitDamage(true)
        assertTrue(enableResult is ModuleActionResult.Applied)
        assertTrue(registry.oneHitState.value.isConfirmedActive)
        assertEquals(FeatureConfirmationState.CONFIRMED_ACTIVE, registry.oneHitState.value.confirmationState)
        assertEquals(1, bridge.oneHitCalls.size)
        assertEquals(true, bridge.oneHitCalls[0].first)
        assertEquals(DamageMode.MULTIPLIER_100X, bridge.oneHitCalls[0].second.mode)

        registry.shutdown()
        assertEquals(2, bridge.oneHitCalls.size)
        assertEquals(false, bridge.oneHitCalls[1].first)
        assertEquals(1, bridge.disconnectCount)
        assertFalse(registry.oneHitState.value.isConfirmedActive)
    }

    @Test
    fun authorizedBridge_supportsSpeedPresetsResetAndLiveSync() {
        val bridge = FakeTargetBridge(
            supportsOneHit = false,
            supportsSpeed = true,
            verifiedMaxSpeed = 6.0f
        )
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        assertEquals(SpeedPreset.NORMAL_1X, registry.gameSpeedState.value.activePreset)
        assertEquals(1.0f, registry.gameSpeedState.value.activeMultiplier)
        assertFalse(registry.gameSpeedState.value.isConfirmedActive)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.DOUBLE_2X) is ModuleActionResult.Applied)
        assertTrue(registry.gameSpeedState.value.isConfirmedActive)
        assertEquals(SpeedPreset.DOUBLE_2X, registry.gameSpeedState.value.activePreset)
        assertEquals(2.0f, registry.gameSpeedState.value.activeMultiplier)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.QUADRUPLE_4X) is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.QUADRUPLE_4X, registry.gameSpeedState.value.activePreset)
        assertEquals(4.0f, registry.gameSpeedState.value.activeMultiplier)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.MAXIMUM) is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.MAXIMUM, registry.gameSpeedState.value.activePreset)
        assertEquals(6.0f, registry.gameSpeedState.value.activeMultiplier)

        // Dedicated reset button restores 1x normal speed
        assertTrue(registry.resetGameSpeed() is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.NORMAL_1X, registry.gameSpeedState.value.activePreset)
        assertEquals(1.0f, registry.gameSpeedState.value.activeMultiplier)
        assertFalse(registry.gameSpeedState.value.isConfirmedActive)
        assertEquals(1, bridge.resetSpeedCount)

        // Simulate external drift in game and verify syncLiveState reconciles
        bridge.currentSpeed = 2.0f
        registry.syncLiveState()
        assertEquals(2.0f, registry.gameSpeedState.value.activeMultiplier)
        assertEquals(SpeedPreset.DOUBLE_2X, registry.gameSpeedState.value.activePreset)
        assertEquals(1, bridge.queryLiveCount)

        // Verify shutdown restores 1x before disconnecting
        registry.shutdown()
        assertEquals(2, bridge.resetSpeedCount)
        assertEquals(1, bridge.disconnectCount)
    }

    @Test
    fun authorizedBridge_displaysActualConfirmedSpeedWhenTargetClamps() {
        val bridge = FakeTargetBridge(
            supportsOneHit = false,
            supportsSpeed = true,
            verifiedMaxSpeed = 3.0f,
            clampSpeedCap = 3.0f
        )
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        val result = registry.selectSpeedPreset(SpeedPreset.QUADRUPLE_4X)
        assertTrue(result is ModuleActionResult.Applied)
        assertEquals(3.0f, registry.gameSpeedState.value.activeMultiplier)
        assertEquals(SpeedPreset.MAXIMUM, registry.gameSpeedState.value.activePreset)
        registry.shutdown()
    }

    @Test
    fun maximumPreset_refusesWhenBridgeDoesNotReportVerifiedMax() {
        val bridge = FakeTargetBridge(
            supportsOneHit = false,
            supportsSpeed = true,
            verifiedMaxSpeed = null
        )
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        val result = registry.selectSpeedPreset(SpeedPreset.MAXIMUM)
        assertTrue(result is ModuleActionResult.Unavailable)
        assertEquals(SpeedPreset.NORMAL_1X, registry.gameSpeedState.value.activePreset)
        registry.shutdown()
    }

    @Test
    fun bridgeEventLog_capsEntriesToBoundedRingBuffer() {
        BridgeEventLog.clear()
        repeat(40) { i ->
            BridgeEventLog.record(EventSeverity.INFO, "Test", "event-$i", timestampMs = 1_000L + i)
        }
        val entries = BridgeEventLog.snapshot()
        assertEquals(25, entries.size)
        assertEquals("event-15", entries.first().message)
        assertEquals("event-39", entries.last().message)
        BridgeEventLog.clear()
    }
}

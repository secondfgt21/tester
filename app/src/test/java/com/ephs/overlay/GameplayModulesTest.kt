package com.ephs.overlay

import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.BridgeStatus
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import com.ephs.overlay.menu.FeatureAvailability
import com.ephs.overlay.menu.ModMenuRegistry
import com.ephs.overlay.modules.ModuleActionResult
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
        var clampSpeedCap: Float? = null
    ) : TargetBridge {
        var oneHitCalls = mutableListOf<Boolean>()
        var speedCalls = mutableListOf<Float>()
        var resetSpeedCount = 0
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

        override fun setOneHitDamage(enabled: Boolean): BridgeOperationResult {
            if (!supportsOneHit) return BridgeOperationResult.Unavailable("No authorized bridge")
            oneHitCalls.add(enabled)
            currentOneHit = enabled
            _compatibilityState.value = buildReport()
            return BridgeOperationResult.Success(
                detail = if (enabled) "enabled" else "disabled",
                actualOneHitEnabled = currentOneHit
            )
        }

        override fun setGameSpeed(multiplier: Float): BridgeOperationResult {
            if (!supportsSpeed) return BridgeOperationResult.Unavailable("No authorized bridge")
            val applied = clampSpeedCap?.let { multiplier.coerceAtMost(it) } ?: multiplier
            speedCalls.add(applied)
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
        assertFalse(registry.oneHitState.value.available)

        val speedResult = registry.selectSpeedPreset(SpeedPreset.DOUBLE_2X)
        assertTrue(speedResult is ModuleActionResult.Unavailable)
        assertNull(registry.gameSpeedState.value.activePreset)
        assertNull(registry.gameSpeedState.value.activeMultiplier)

        val items = registry.menuItems()
        assertTrue(items.all { it.availability == FeatureAvailability.UNAVAILABLE })
        registry.shutdown()
    }

    @Test
    fun authorizedBridge_supportsOneHitLifecycleAndShutdownCleanup() {
        val bridge = FakeTargetBridge(supportsOneHit = true, supportsSpeed = false)
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        val enableResult = registry.setOneHitDamage(true)
        assertTrue(enableResult is ModuleActionResult.Applied)
        assertTrue(registry.oneHitState.value.enabled)
        assertEquals(listOf(true), bridge.oneHitCalls)

        registry.shutdown()
        assertEquals(listOf(true, false), bridge.oneHitCalls)
        assertEquals(1, bridge.disconnectCount)
        assertFalse(registry.oneHitState.value.enabled)
    }

    @Test
    fun authorizedBridge_supportsSpeedPresetsAndRestores1xOnShutdown() {
        val bridge = FakeTargetBridge(
            supportsOneHit = false,
            supportsSpeed = true,
            verifiedMaxSpeed = 6.0f
        )
        val registry = ModMenuRegistry(bridge)
        registry.initialize()

        assertEquals(SpeedPreset.NORMAL_1X, registry.gameSpeedState.value.activePreset)
        assertEquals(1.0f, registry.gameSpeedState.value.activeMultiplier)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.DOUBLE_2X) is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.DOUBLE_2X, registry.gameSpeedState.value.activePreset)
        assertEquals(2.0f, registry.gameSpeedState.value.activeMultiplier)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.QUADRUPLE_4X) is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.QUADRUPLE_4X, registry.gameSpeedState.value.activePreset)
        assertEquals(4.0f, registry.gameSpeedState.value.activeMultiplier)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.MAXIMUM) is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.MAXIMUM, registry.gameSpeedState.value.activePreset)
        assertEquals(6.0f, registry.gameSpeedState.value.activeMultiplier)

        assertTrue(registry.selectSpeedPreset(SpeedPreset.NORMAL_1X) is ModuleActionResult.Applied)
        assertEquals(SpeedPreset.NORMAL_1X, registry.gameSpeedState.value.activePreset)
        assertEquals(1, bridge.resetSpeedCount)

        // Activate 4x and verify shutdown restores 1x before disconnecting
        registry.selectSpeedPreset(SpeedPreset.QUADRUPLE_4X)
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
}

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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameplayModulesTest {

    private class FakeTargetBridge(
        var supportsOneHit: Boolean = false,
        var supportsSpeed: Boolean = false,
        var verifiedMaxSpeed: Float? = null
    ) : TargetBridge {
        var oneHitCalls = mutableListOf<Boolean>()
        var speedCalls = mutableListOf<Float>()
        var resetSpeedCount = 0

        override fun inspectCompatibility(): TargetCompatibilityReport {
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
                statusDetail = if (connected) "Authorized test harness connected" else "No authorized bridge",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        }

        override fun setOneHitDamage(enabled: Boolean): BridgeOperationResult {
            if (!supportsOneHit) return BridgeOperationResult.Unavailable("No authorized bridge")
            oneHitCalls.add(enabled)
            return BridgeOperationResult.Success(if (enabled) "enabled" else "disabled")
        }

        override fun setGameSpeed(multiplier: Float): BridgeOperationResult {
            if (!supportsSpeed) return BridgeOperationResult.Unavailable("No authorized bridge")
            speedCalls.add(multiplier)
            return BridgeOperationResult.Success("${multiplier}x")
        }

        override fun resetGameSpeed(): BridgeOperationResult {
            if (!supportsSpeed) return BridgeOperationResult.Unavailable("No authorized bridge")
            resetSpeedCount++
            return BridgeOperationResult.Success("1x")
        }

        override fun getMaxStableSpeedMultiplier(): Float? = verifiedMaxSpeed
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

        // Activate 4x and verify shutdown restores 1x
        registry.selectSpeedPreset(SpeedPreset.QUADRUPLE_4X)
        registry.shutdown()
        assertEquals(2, bridge.resetSpeedCount)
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
    }
}

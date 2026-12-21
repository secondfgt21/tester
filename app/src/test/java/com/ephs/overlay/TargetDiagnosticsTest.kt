package com.ephs.overlay

import com.ephs.overlay.bridge.BridgeStatus
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.bridge.TargetDiagnostics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetDiagnosticsTest {

    @Test
    fun retailApkWithoutBridge_explainsExactUnavailabilityReasons() {
        val snapshot = TargetDiagnostics.buildSnapshot(
            targetInstalled = true,
            versionName = "1.2.3",
            versionCode = 123L,
            targetSdkVersion = 34,
            minSdkVersion = 24,
            isDebuggable = false,
            hasAuthorizedBridgeService = false,
            exportedServices = emptyList(),
            bridgeStatus = BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE
        )

        assertTrue(snapshot.targetInstalled)
        assertFalse(snapshot.hasAuthorizedBridgeService)
        assertTrue(snapshot.oneHitUnavailableReason.contains("UNAVAILABLE"))
        assertTrue(snapshot.oneHitUnavailableReason.contains(GameCompatibility.AUTHORIZED_BRIDGE_ACTION))
        assertTrue(snapshot.gameSpeedUnavailableReason.contains("UNAVAILABLE"))
        assertTrue(snapshot.whatCanWork.isNotEmpty())
        assertTrue(snapshot.whatCannotWork.isNotEmpty())
    }

    @Test
    fun missingTargetApk_reportsNotInstalled() {
        val snapshot = TargetDiagnostics.buildSnapshot(
            targetInstalled = false,
            versionName = null,
            versionCode = null,
            targetSdkVersion = null,
            minSdkVersion = null,
            isDebuggable = false,
            hasAuthorizedBridgeService = false,
            exportedServices = emptyList(),
            bridgeStatus = BridgeStatus.TARGET_NOT_INSTALLED
        )

        assertFalse(snapshot.targetInstalled)
        assertTrue(snapshot.oneHitUnavailableReason.contains("not installed"))
        assertTrue(snapshot.gameSpeedUnavailableReason.contains("not installed"))
    }
}

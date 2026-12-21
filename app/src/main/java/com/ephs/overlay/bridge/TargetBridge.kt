package com.ephs.overlay.bridge

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.ephs.overlay.utils.DeviceCompatibility

sealed class BridgeOperationResult {
    data class Success(val detail: String) : BridgeOperationResult()
    data class Unavailable(val reason: String) : BridgeOperationResult()
    data class Error(val reason: String) : BridgeOperationResult()
}

/**
 * Authorized integration contract between EPHS Mod Menu and a supported offline/test
 * game build. Implementations must never fake success when no authorized interface exists.
 */
interface TargetBridge {
    fun inspectCompatibility(): TargetCompatibilityReport
    fun setOneHitDamage(enabled: Boolean): BridgeOperationResult
    fun setGameSpeed(multiplier: Float): BridgeOperationResult
    fun resetGameSpeed(): BridgeOperationResult
    fun getMaxStableSpeedMultiplier(): Float?
}

class DefaultTargetBridge(private val context: Context) : TargetBridge {

    override fun inspectCompatibility(): TargetCompatibilityReport {
        val pkg = DeviceCompatibility.inspectPackage(context, GameCompatibility.TARGET_PACKAGE)
        if (!pkg.installed) {
            return TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = false,
                targetVersionName = null,
                targetVersionCode = null,
                bridgeStatus = BridgeStatus.TARGET_NOT_INSTALLED,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "${GameCompatibility.TARGET_GAME_NAME} is not installed on this device.",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        }

        val hasAuthorizedService = hasExportedAuthorizedBridgeService()
        if (!hasAuthorizedService) {
            return TargetCompatibilityReport(
                targetGameName = GameCompatibility.TARGET_GAME_NAME,
                targetPackage = GameCompatibility.TARGET_PACKAGE,
                targetInstalled = true,
                targetVersionName = pkg.versionName,
                targetVersionCode = pkg.versionCode,
                bridgeStatus = BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE,
                supportsOneHitDamage = false,
                supportsGameSpeed = false,
                supportedMaxSpeedMultiplier = null,
                statusDetail = "Installed build does not expose an authorized test bridge " +
                    "(${GameCompatibility.AUTHORIZED_BRIDGE_ACTION}). Gameplay modifiers are locked.",
                requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
            )
        }

        // Even if a matching service action were discovered, no verified protocol handshake
        // is bound yet until an authorized test build specification is supplied.
        return TargetCompatibilityReport(
            targetGameName = GameCompatibility.TARGET_GAME_NAME,
            targetPackage = GameCompatibility.TARGET_PACKAGE,
            targetInstalled = true,
            targetVersionName = pkg.versionName,
            targetVersionCode = pkg.versionCode,
            bridgeStatus = BridgeStatus.AUTHORIZED_INTERFACE_UNAVAILABLE,
            supportsOneHitDamage = false,
            supportsGameSpeed = false,
            supportedMaxSpeedMultiplier = null,
            statusDetail = "Bridge service detected, but no verified protocol binding is configured.",
            requiredTestInterface = GameCompatibility.REQUIRED_INTERFACE_SPEC
        )
    }

    override fun setOneHitDamage(enabled: Boolean): BridgeOperationResult {
        val report = inspectCompatibility()
        return BridgeOperationResult.Unavailable(report.statusDetail)
    }

    override fun setGameSpeed(multiplier: Float): BridgeOperationResult {
        val report = inspectCompatibility()
        return BridgeOperationResult.Unavailable(report.statusDetail)
    }

    override fun resetGameSpeed(): BridgeOperationResult {
        val report = inspectCompatibility()
        return BridgeOperationResult.Unavailable(report.statusDetail)
    }

    override fun getMaxStableSpeedMultiplier(): Float? = null

    private fun hasExportedAuthorizedBridgeService(): Boolean {
        val intent = Intent(GameCompatibility.AUTHORIZED_BRIDGE_ACTION)
            .setPackage(GameCompatibility.TARGET_PACKAGE)
        val services = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentServices(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentServices(intent, 0)
            }
        }.getOrDefault(emptyList())
        return services.any { it.serviceInfo?.exported == true }
    }
}

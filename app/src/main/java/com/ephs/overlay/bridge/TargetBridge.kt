package com.ephs.overlay.bridge

import com.ephs.overlay.modules.OneHitDamageConfig
import kotlinx.coroutines.flow.StateFlow

sealed class BridgeOperationResult {
    data class Success(
        val detail: String,
        val actualOneHitEnabled: Boolean? = null,
        val actualSpeedMultiplier: Float? = null,
        val verifiedMaxSpeedMultiplier: Float? = null
    ) : BridgeOperationResult()

    data class Unavailable(val reason: String) : BridgeOperationResult()
    data class Error(val reason: String) : BridgeOperationResult()
}

/**
 * Authorized integration contract between EPHS Mod Menu and a supported offline/test
 * game build. Implementations must never fake success when no authorized interface exists.
 */
interface TargetBridge {
    val compatibilityState: StateFlow<TargetCompatibilityReport>

    fun connect()
    fun disconnect()
    fun inspectCompatibility(): TargetCompatibilityReport
    fun queryLiveState(): TargetCompatibilityReport
    fun setOneHitDamage(
        enabled: Boolean,
        config: OneHitDamageConfig = OneHitDamageConfig()
    ): BridgeOperationResult
    fun testOneHitDamage(config: OneHitDamageConfig): BridgeOperationResult
    fun setGameSpeed(multiplier: Float): BridgeOperationResult
    fun resetGameSpeed(): BridgeOperationResult
    fun getMaxStableSpeedMultiplier(): Float?
}

package com.ephs.overlay.modules

import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs

enum class SpeedPreset(
    val label: String,
    val fixedMultiplier: Float?
) {
    NORMAL_1X("1x", 1.0f),
    DOUBLE_2X("2x", 2.0f),
    QUADRUPLE_4X("4x", 4.0f),
    MAXIMUM("Max", null)
}

data class GameSpeedState(
    val initialized: Boolean = false,
    val available: Boolean = false,
    val activePreset: SpeedPreset? = null,
    val activeMultiplier: Float? = null,
    val supportedMaxMultiplier: Float? = null,
    val statusMessage: String = "Not initialized"
) {
    val activeMultiplierDisplay: String
        get() = when {
            !available -> "Unavailable"
            activeMultiplier == null -> "Not set"
            abs(activeMultiplier - 1.0f) < 0.01f -> "1x (Normal)"
            else -> String.format(Locale.US, "%.2gx", activeMultiplier)
        }
}

class GameSpeedModule(
    private val targetBridge: TargetBridge
) {
    private val lock = Any()
    private val _state = MutableStateFlow(GameSpeedState())
    val state: StateFlow<GameSpeedState> = _state.asStateFlow()

    fun initialize() {
        synchronized(lock) {
            applyCompatibilityReport(targetBridge.inspectCompatibility())
        }
    }

    fun refreshCompatibility() {
        synchronized(lock) {
            applyCompatibilityReport(targetBridge.inspectCompatibility())
        }
    }

    fun applyCompatibilityReport(report: TargetCompatibilityReport) {
        synchronized(lock) {
            val available = report.supportsGameSpeed
            if (!available) {
                _state.value = GameSpeedState(
                    initialized = true,
                    available = false,
                    activePreset = null,
                    activeMultiplier = null,
                    supportedMaxMultiplier = null,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
                return
            }

            val maxMult = (report.supportedMaxSpeedMultiplier ?: targetBridge.getMaxStableSpeedMultiplier())
                ?.takeIf { it.isFinite() && it >= 1.0f }
            val currentMult = report.currentSpeedMultiplier
                ?.takeIf { it.isFinite() && it >= 1.0f }
                ?: _state.value.activeMultiplier
                ?: 1.0f
            val matchedPreset = matchPresetForMultiplier(currentMult, maxMult)

            _state.value = GameSpeedState(
                initialized = true,
                available = true,
                activePreset = matchedPreset,
                activeMultiplier = currentMult,
                supportedMaxMultiplier = maxMult,
                statusMessage = if (abs(currentMult - 1.0f) < 0.01f) {
                    "Ready (1x Normal)"
                } else {
                    "Active: ${String.format(Locale.US, "%.2gx", currentMult)}"
                }
            )
        }
    }

    fun selectPreset(preset: SpeedPreset): ModuleActionResult {
        synchronized(lock) {
            if (!_state.value.initialized) {
                initialize()
            }
            val report = targetBridge.inspectCompatibility()
            if (!report.supportsGameSpeed) {
                applyCompatibilityReport(report)
                return ModuleActionResult.Unavailable(report.statusDetail)
            }

            if (_state.value.activePreset == preset && _state.value.activeMultiplier != null) {
                return ModuleActionResult.Applied("Already at ${preset.label}")
            }

            val resolvedMultiplier: Float = if (preset == SpeedPreset.MAXIMUM) {
                val maxStable = targetBridge.getMaxStableSpeedMultiplier()
                    ?: report.supportedMaxSpeedMultiplier
                if (maxStable == null || !maxStable.isFinite() || maxStable < 1.0f) {
                    val reason = "Authorized test environment did not report a verified maximum stable speed."
                    _state.value = _state.value.copy(
                        supportedMaxMultiplier = null,
                        statusMessage = reason
                    )
                    return ModuleActionResult.Unavailable(reason)
                }
                maxStable
            } else {
                preset.fixedMultiplier ?: 1.0f
            }

            val result = if (preset == SpeedPreset.NORMAL_1X) {
                targetBridge.resetGameSpeed()
            } else {
                targetBridge.setGameSpeed(resolvedMultiplier)
            }

            return when (result) {
                is BridgeOperationResult.Success -> {
                    val confirmedMult = result.actualSpeedMultiplier
                        ?.takeIf { it.isFinite() && it >= 1.0f }
                        ?: resolvedMultiplier
                    val maxMult = (result.verifiedMaxSpeedMultiplier ?: targetBridge.getMaxStableSpeedMultiplier())
                        ?.takeIf { it.isFinite() && it >= 1.0f }
                    val confirmedPreset = matchPresetForMultiplier(confirmedMult, maxMult) ?: preset
                    _state.value = _state.value.copy(
                        available = true,
                        activePreset = confirmedPreset,
                        activeMultiplier = confirmedMult,
                        supportedMaxMultiplier = maxMult,
                        statusMessage = if (abs(confirmedMult - 1.0f) < 0.01f) {
                            "Normal speed restored (1x)"
                        } else {
                            "Active: ${confirmedPreset.label} (${String.format(Locale.US, "%.2gx", confirmedMult)})"
                        }
                    )
                    ModuleActionResult.Applied(result.detail)
                }
                is BridgeOperationResult.Unavailable -> {
                    _state.value = _state.value.copy(
                        available = false,
                        activePreset = null,
                        activeMultiplier = null,
                        statusMessage = "Unavailable: ${result.reason}"
                    )
                    ModuleActionResult.Unavailable(result.reason)
                }
                is BridgeOperationResult.Error -> {
                    _state.value = _state.value.copy(
                        statusMessage = "Error: ${result.reason}"
                    )
                    ModuleActionResult.Failed(result.reason)
                }
            }
        }
    }

    fun shutdown() {
        synchronized(lock) {
            val current = _state.value
            if (current.available && current.activePreset != null && current.activePreset != SpeedPreset.NORMAL_1X) {
                runCatching { targetBridge.resetGameSpeed() }
            }
            _state.value = GameSpeedState(
                initialized = false,
                available = false,
                activePreset = null,
                activeMultiplier = null,
                supportedMaxMultiplier = null,
                statusMessage = "Stopped"
            )
        }
    }

    private fun matchPresetForMultiplier(multiplier: Float, maxStable: Float?): SpeedPreset? {
        return when {
            abs(multiplier - 1.0f) < 0.01f -> SpeedPreset.NORMAL_1X
            abs(multiplier - 2.0f) < 0.01f -> SpeedPreset.DOUBLE_2X
            abs(multiplier - 4.0f) < 0.01f -> SpeedPreset.QUADRUPLE_4X
            maxStable != null && abs(multiplier - maxStable) < 0.01f -> SpeedPreset.MAXIMUM
            else -> null
        }
    }
}

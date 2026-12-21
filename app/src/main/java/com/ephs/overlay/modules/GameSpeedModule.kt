package com.ephs.overlay.modules

import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.TargetBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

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
            activeMultiplier == 1.0f -> "1x (Normal)"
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
            if (_state.value.initialized) {
                refreshCompatibility()
                return
            }
            val report = targetBridge.inspectCompatibility()
            val maxMult = if (report.supportsGameSpeed) {
                targetBridge.getMaxStableSpeedMultiplier()?.takeIf { it.isFinite() && it >= 1.0f }
            } else {
                null
            }
            _state.value = GameSpeedState(
                initialized = true,
                available = report.supportsGameSpeed,
                activePreset = if (report.supportsGameSpeed) SpeedPreset.NORMAL_1X else null,
                activeMultiplier = if (report.supportsGameSpeed) 1.0f else null,
                supportedMaxMultiplier = maxMult,
                statusMessage = if (report.supportsGameSpeed) {
                    "Ready (1x Normal)"
                } else {
                    "Unavailable: ${report.statusDetail}"
                }
            )
        }
    }

    fun refreshCompatibility() {
        synchronized(lock) {
            val current = _state.value
            val report = targetBridge.inspectCompatibility()
            val available = report.supportsGameSpeed
            val maxMult = if (available) {
                targetBridge.getMaxStableSpeedMultiplier()?.takeIf { it.isFinite() && it >= 1.0f }
            } else {
                null
            }
            _state.value = if (!available) {
                GameSpeedState(
                    initialized = true,
                    available = false,
                    activePreset = null,
                    activeMultiplier = null,
                    supportedMaxMultiplier = null,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
            } else {
                current.copy(
                    initialized = true,
                    available = true,
                    activePreset = current.activePreset ?: SpeedPreset.NORMAL_1X,
                    activeMultiplier = current.activeMultiplier ?: 1.0f,
                    supportedMaxMultiplier = maxMult,
                    statusMessage = current.statusMessage.ifBlank { "Ready (1x Normal)" }
                )
            }
        }
    }

    fun selectPreset(preset: SpeedPreset): ModuleActionResult {
        synchronized(lock) {
            if (!_state.value.initialized) {
                initialize()
            }
            val report = targetBridge.inspectCompatibility()
            if (!report.supportsGameSpeed) {
                _state.value = GameSpeedState(
                    initialized = true,
                    available = false,
                    activePreset = null,
                    activeMultiplier = null,
                    supportedMaxMultiplier = null,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
                return ModuleActionResult.Unavailable(report.statusDetail)
            }

            if (_state.value.activePreset == preset && _state.value.activeMultiplier != null) {
                return ModuleActionResult.Applied("Already at ${preset.label}")
            }

            val resolvedMultiplier: Float = if (preset == SpeedPreset.MAXIMUM) {
                val maxStable = targetBridge.getMaxStableSpeedMultiplier()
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
                    val maxMult = targetBridge.getMaxStableSpeedMultiplier()
                        ?.takeIf { it.isFinite() && it >= 1.0f }
                    _state.value = _state.value.copy(
                        available = true,
                        activePreset = preset,
                        activeMultiplier = resolvedMultiplier,
                        supportedMaxMultiplier = maxMult,
                        statusMessage = if (preset == SpeedPreset.NORMAL_1X) {
                            "Normal speed restored (1x)"
                        } else {
                            "Active: ${preset.label} (${String.format(Locale.US, "%.2gx", resolvedMultiplier)})"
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
}

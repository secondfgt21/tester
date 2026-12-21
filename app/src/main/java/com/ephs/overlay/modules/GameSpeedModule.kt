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
    val confirmationState: FeatureConfirmationState = FeatureConfirmationState.UNAVAILABLE,
    val activePreset: SpeedPreset? = null,
    val activeMultiplier: Float? = null,
    val requestedMultiplier: Float? = null,
    val supportedMaxMultiplier: Float? = null,
    val statusMessage: String = "Not initialized"
) {
    val isConfirmedActive: Boolean
        get() = available &&
            confirmationState == FeatureConfirmationState.CONFIRMED_ACTIVE &&
            activeMultiplier != null &&
            activeMultiplier > 1.01f

    val activeMultiplierDisplay: String
        get() = when {
            !available -> "Unavailable"
            activeMultiplier == null -> "Unconfirmed"
            abs(activeMultiplier - 1.0f) < 0.01f -> "1x (Normal)"
            else -> String.format(Locale.US, "%.2gx (Confirmed)", activeMultiplier)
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

    fun syncFromRemote(): TargetCompatibilityReport {
        synchronized(lock) {
            val report = targetBridge.queryLiveState()
            applyCompatibilityReport(report)
            return report
        }
    }

    fun applyCompatibilityReport(report: TargetCompatibilityReport) {
        synchronized(lock) {
            val available = report.supportsGameSpeed
            if (!available) {
                _state.value = GameSpeedState(
                    initialized = true,
                    available = false,
                    confirmationState = FeatureConfirmationState.UNAVAILABLE,
                    activePreset = null,
                    activeMultiplier = null,
                    requestedMultiplier = null,
                    supportedMaxMultiplier = null,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
                return
            }

            val maxMult = (report.supportedMaxSpeedMultiplier ?: targetBridge.getMaxStableSpeedMultiplier())
                ?.takeIf { it.isFinite() && it >= 1.0f }
            val confirmedMult = report.currentSpeedMultiplier
                ?.takeIf { it.isFinite() && it >= 1.0f }
                ?: _state.value.activeMultiplier
                ?: 1.0f
            val matchedPreset = matchPresetForMultiplier(confirmedMult, maxMult)
            val isElevated = confirmedMult > 1.01f

            _state.value = GameSpeedState(
                initialized = true,
                available = true,
                confirmationState = if (isElevated) {
                    FeatureConfirmationState.CONFIRMED_ACTIVE
                } else {
                    FeatureConfirmationState.READY
                },
                activePreset = matchedPreset,
                activeMultiplier = confirmedMult,
                requestedMultiplier = null,
                supportedMaxMultiplier = maxMult,
                statusMessage = if (!isElevated) {
                    "Ready (Confirmed 1x Normal)"
                } else {
                    "Confirmed: ${String.format(Locale.US, "%.2gx", confirmedMult)}"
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

            if (preset == SpeedPreset.NORMAL_1X) {
                return resetToNormal()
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

            if (_state.value.activePreset == preset &&
                _state.value.activeMultiplier != null &&
                abs((_state.value.activeMultiplier ?: 0f) - resolvedMultiplier) < 0.01f
            ) {
                return ModuleActionResult.Applied("Already confirmed at ${preset.label}")
            }

            _state.value = _state.value.copy(
                confirmationState = FeatureConfirmationState.PENDING,
                requestedMultiplier = resolvedMultiplier,
                statusMessage = "Requesting ${preset.label}..."
            )

            return when (val result = targetBridge.setGameSpeed(resolvedMultiplier)) {
                is BridgeOperationResult.Success -> {
                    val confirmedMult = result.actualSpeedMultiplier
                        ?.takeIf { it.isFinite() && it >= 1.0f }
                    if (confirmedMult == null) {
                        val reason = "Target did not confirm applied speed multiplier"
                        _state.value = _state.value.copy(
                            confirmationState = FeatureConfirmationState.ERROR,
                            requestedMultiplier = null,
                            statusMessage = "Unconfirmed: $reason"
                        )
                        return ModuleActionResult.Failed(reason)
                    }
                    val maxMult = (result.verifiedMaxSpeedMultiplier ?: targetBridge.getMaxStableSpeedMultiplier())
                        ?.takeIf { it.isFinite() && it >= 1.0f }
                    val confirmedPreset = matchPresetForMultiplier(confirmedMult, maxMult) ?: preset
                    val isElevated = confirmedMult > 1.01f
                    _state.value = _state.value.copy(
                        available = true,
                        confirmationState = if (isElevated) {
                            FeatureConfirmationState.CONFIRMED_ACTIVE
                        } else {
                            FeatureConfirmationState.READY
                        },
                        activePreset = confirmedPreset,
                        activeMultiplier = confirmedMult,
                        requestedMultiplier = null,
                        supportedMaxMultiplier = maxMult,
                        statusMessage = if (!isElevated) {
                            "Confirmed 1x Normal"
                        } else {
                            "Confirmed: ${confirmedPreset.label} (${String.format(Locale.US, "%.2gx", confirmedMult)})"
                        }
                    )
                    ModuleActionResult.Applied(result.detail)
                }
                is BridgeOperationResult.Unavailable -> {
                    _state.value = _state.value.copy(
                        available = false,
                        confirmationState = FeatureConfirmationState.UNAVAILABLE,
                        activePreset = null,
                        activeMultiplier = null,
                        requestedMultiplier = null,
                        statusMessage = "Unavailable: ${result.reason}"
                    )
                    ModuleActionResult.Unavailable(result.reason)
                }
                is BridgeOperationResult.Error -> {
                    _state.value = _state.value.copy(
                        confirmationState = FeatureConfirmationState.ERROR,
                        requestedMultiplier = null,
                        statusMessage = "Error: ${result.reason}"
                    )
                    ModuleActionResult.Failed(result.reason)
                }
            }
        }
    }

    fun resetToNormal(): ModuleActionResult {
        synchronized(lock) {
            if (!_state.value.initialized) {
                initialize()
            }
            val report = targetBridge.inspectCompatibility()
            if (!report.supportsGameSpeed) {
                applyCompatibilityReport(report)
                return ModuleActionResult.Unavailable(report.statusDetail)
            }

            _state.value = _state.value.copy(
                confirmationState = FeatureConfirmationState.PENDING,
                requestedMultiplier = 1.0f,
                statusMessage = "Restoring 1x normal speed..."
            )

            return when (val result = targetBridge.resetGameSpeed()) {
                is BridgeOperationResult.Success -> {
                    val confirmedMult = result.actualSpeedMultiplier
                        ?.takeIf { it.isFinite() && it >= 1.0f } ?: 1.0f
                    val maxMult = (result.verifiedMaxSpeedMultiplier ?: targetBridge.getMaxStableSpeedMultiplier())
                        ?.takeIf { it.isFinite() && it >= 1.0f }
                    val isElevated = confirmedMult > 1.01f
                    _state.value = _state.value.copy(
                        available = true,
                        confirmationState = if (isElevated) {
                            FeatureConfirmationState.CONFIRMED_ACTIVE
                        } else {
                            FeatureConfirmationState.READY
                        },
                        activePreset = matchPresetForMultiplier(confirmedMult, maxMult)
                            ?: SpeedPreset.NORMAL_1X,
                        activeMultiplier = confirmedMult,
                        requestedMultiplier = null,
                        supportedMaxMultiplier = maxMult,
                        statusMessage = "Normal speed restored (${String.format(Locale.US, "%.2gx", confirmedMult)})"
                    )
                    ModuleActionResult.Applied(result.detail)
                }
                is BridgeOperationResult.Unavailable -> {
                    _state.value = _state.value.copy(
                        available = false,
                        confirmationState = FeatureConfirmationState.UNAVAILABLE,
                        activePreset = null,
                        activeMultiplier = null,
                        requestedMultiplier = null,
                        statusMessage = "Unavailable: ${result.reason}"
                    )
                    ModuleActionResult.Unavailable(result.reason)
                }
                is BridgeOperationResult.Error -> {
                    _state.value = _state.value.copy(
                        confirmationState = FeatureConfirmationState.ERROR,
                        requestedMultiplier = null,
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
                confirmationState = FeatureConfirmationState.UNAVAILABLE,
                activePreset = null,
                activeMultiplier = null,
                requestedMultiplier = null,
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

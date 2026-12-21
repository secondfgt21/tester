package com.ephs.overlay.modules

import com.ephs.overlay.bridge.BridgeEventLog
import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.EventSeverity
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OneHitDamageState(
    val initialized: Boolean = false,
    val available: Boolean = false,
    val enabled: Boolean = false,
    val confirmationState: FeatureConfirmationState = FeatureConfirmationState.UNAVAILABLE,
    val config: OneHitDamageConfig = OneHitDamageConfig(),
    val lastSelfTestSummary: String? = null,
    val statusMessage: String = "Not initialized"
) {
    val isConfirmedActive: Boolean
        get() = available && enabled && confirmationState == FeatureConfirmationState.CONFIRMED_ACTIVE
}

class OneHitDamageModule(
    private val targetBridge: TargetBridge
) {
    companion object {
        private const val TAG = "OneHitDamageModule"
    }

    private val lock = Any()
    private val _state = MutableStateFlow(OneHitDamageState())
    val state: StateFlow<OneHitDamageState> = _state.asStateFlow()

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
            val current = _state.value
            val available = report.supportsOneHitDamage
            val confirmedEnabled = available && report.currentOneHitEnabled
            val confirmation = when {
                !available -> FeatureConfirmationState.UNAVAILABLE
                confirmedEnabled -> FeatureConfirmationState.CONFIRMED_ACTIVE
                else -> FeatureConfirmationState.READY
            }
            _state.value = current.copy(
                initialized = true,
                available = available,
                enabled = confirmedEnabled,
                confirmationState = confirmation,
                statusMessage = when (confirmation) {
                    FeatureConfirmationState.UNAVAILABLE -> "Unavailable: ${report.statusDetail}"
                    FeatureConfirmationState.CONFIRMED_ACTIVE ->
                        "Confirmed ON — ${current.config.summaryLabel}"
                    else -> "Ready (OFF) — ${current.config.summaryLabel}"
                }
            )
        }
    }

    fun updateConfig(newConfig: OneHitDamageConfig): ModuleActionResult {
        synchronized(lock) {
            val current = _state.value
            _state.value = current.copy(config = newConfig)
            BridgeEventLog.record(EventSeverity.INFO, TAG, "Config updated: ${newConfig.summaryLabel}")
            if (current.isConfirmedActive) {
                return setEnabled(true)
            }
            return ModuleActionResult.Applied("Damage config set to ${newConfig.summaryLabel}")
        }
    }

    fun runSelfTest(): ModuleActionResult {
        synchronized(lock) {
            if (!_state.value.initialized) {
                initialize()
            }
            val current = _state.value
            val report = targetBridge.inspectCompatibility()
            if (!report.supportsOneHitDamage) {
                val msg = "Self-test unavailable: ${report.statusDetail}"
                _state.value = current.copy(
                    available = false,
                    enabled = false,
                    confirmationState = FeatureConfirmationState.UNAVAILABLE,
                    lastSelfTestSummary = msg,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
                return ModuleActionResult.Unavailable(report.statusDetail)
            }

            return when (val result = targetBridge.testOneHitDamage(current.config)) {
                is BridgeOperationResult.Success -> {
                    val summary = "Self-test confirmed: ${result.detail}"
                    _state.value = _state.value.copy(lastSelfTestSummary = summary)
                    ModuleActionResult.Applied(summary)
                }
                is BridgeOperationResult.Unavailable -> {
                    val summary = "Self-test unavailable: ${result.reason}"
                    _state.value = _state.value.copy(
                        available = false,
                        enabled = false,
                        confirmationState = FeatureConfirmationState.UNAVAILABLE,
                        lastSelfTestSummary = summary,
                        statusMessage = "Unavailable: ${result.reason}"
                    )
                    ModuleActionResult.Unavailable(result.reason)
                }
                is BridgeOperationResult.Error -> {
                    val summary = "Self-test failed: ${result.reason}"
                    _state.value = _state.value.copy(lastSelfTestSummary = summary)
                    ModuleActionResult.Failed(result.reason)
                }
            }
        }
    }

    fun setEnabled(enable: Boolean): ModuleActionResult {
        synchronized(lock) {
            if (!_state.value.initialized) {
                initialize()
            }
            val current = _state.value
            val report = targetBridge.inspectCompatibility()
            if (!report.supportsOneHitDamage) {
                _state.value = current.copy(
                    available = false,
                    enabled = false,
                    confirmationState = FeatureConfirmationState.UNAVAILABLE,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
                return ModuleActionResult.Unavailable(report.statusDetail)
            }

            _state.value = current.copy(
                confirmationState = FeatureConfirmationState.PENDING,
                statusMessage = if (enable) "Waiting for bridge confirmation..." else "Disabling..."
            )

            return when (val result = targetBridge.setOneHitDamage(enable, current.config)) {
                is BridgeOperationResult.Success -> {
                    val confirmed = result.actualOneHitEnabled
                    if (confirmed == null) {
                        val reason = "Target did not confirm One Hit Damage state"
                        _state.value = _state.value.copy(
                            enabled = false,
                            confirmationState = FeatureConfirmationState.ERROR,
                            statusMessage = "Unconfirmed: $reason"
                        )
                        return ModuleActionResult.Failed(reason)
                    }
                    _state.value = _state.value.copy(
                        available = true,
                        enabled = confirmed,
                        confirmationState = if (confirmed) {
                            FeatureConfirmationState.CONFIRMED_ACTIVE
                        } else {
                            FeatureConfirmationState.READY
                        },
                        statusMessage = if (confirmed) {
                            "Confirmed ON (${result.detail})"
                        } else {
                            "Ready (OFF)"
                        }
                    )
                    ModuleActionResult.Applied(result.detail)
                }
                is BridgeOperationResult.Unavailable -> {
                    _state.value = _state.value.copy(
                        available = false,
                        enabled = false,
                        confirmationState = FeatureConfirmationState.UNAVAILABLE,
                        statusMessage = "Unavailable: ${result.reason}"
                    )
                    ModuleActionResult.Unavailable(result.reason)
                }
                is BridgeOperationResult.Error -> {
                    _state.value = _state.value.copy(
                        enabled = false,
                        confirmationState = FeatureConfirmationState.ERROR,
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
            if (current.isConfirmedActive) {
                runCatching { targetBridge.setOneHitDamage(false, current.config) }
            }
            _state.value = current.copy(
                initialized = false,
                available = false,
                enabled = false,
                confirmationState = FeatureConfirmationState.UNAVAILABLE,
                statusMessage = "Stopped"
            )
        }
    }
}

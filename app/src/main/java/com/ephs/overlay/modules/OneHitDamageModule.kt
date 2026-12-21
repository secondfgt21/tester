package com.ephs.overlay.modules

import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class OneHitDamageState(
    val initialized: Boolean = false,
    val available: Boolean = false,
    val enabled: Boolean = false,
    val statusMessage: String = "Not initialized"
)

sealed class ModuleActionResult {
    data class Applied(val message: String) : ModuleActionResult()
    data class Unavailable(val reason: String) : ModuleActionResult()
    data class Failed(val reason: String) : ModuleActionResult()
}

class OneHitDamageModule(
    private val targetBridge: TargetBridge
) {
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
            val available = report.supportsOneHitDamage
            val remoteEnabled = if (available) report.currentOneHitEnabled else false
            _state.value = OneHitDamageState(
                initialized = true,
                available = available,
                enabled = remoteEnabled,
                statusMessage = when {
                    !available -> "Unavailable: ${report.statusDetail}"
                    remoteEnabled -> "Active (One Hit Damage ON)"
                    else -> "Ready (OFF)"
                }
            )
        }
    }

    fun setEnabled(enable: Boolean): ModuleActionResult {
        synchronized(lock) {
            if (!_state.value.initialized) {
                initialize()
            }
            val report = targetBridge.inspectCompatibility()
            if (!report.supportsOneHitDamage) {
                _state.value = _state.value.copy(
                    available = false,
                    enabled = false,
                    statusMessage = "Unavailable: ${report.statusDetail}"
                )
                return ModuleActionResult.Unavailable(report.statusDetail)
            }

            return when (val result = targetBridge.setOneHitDamage(enable)) {
                is BridgeOperationResult.Success -> {
                    val confirmed = result.actualOneHitEnabled ?: enable
                    _state.value = _state.value.copy(
                        available = true,
                        enabled = confirmed,
                        statusMessage = if (confirmed) "Active (${result.detail})" else "Ready (OFF)"
                    )
                    ModuleActionResult.Applied(result.detail)
                }
                is BridgeOperationResult.Unavailable -> {
                    _state.value = _state.value.copy(
                        available = false,
                        enabled = false,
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
            if (current.enabled && current.available) {
                runCatching { targetBridge.setOneHitDamage(false) }
            }
            _state.value = OneHitDamageState(
                initialized = false,
                available = false,
                enabled = false,
                statusMessage = "Stopped"
            )
        }
    }
}

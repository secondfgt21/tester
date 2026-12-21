package com.ephs.overlay.modules

import com.ephs.overlay.bridge.BridgeOperationResult
import com.ephs.overlay.bridge.TargetBridge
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
            if (_state.value.initialized) {
                refreshCompatibility()
                return
            }
            val report = targetBridge.inspectCompatibility()
            _state.value = OneHitDamageState(
                initialized = true,
                available = report.supportsOneHitDamage,
                enabled = false,
                statusMessage = if (report.supportsOneHitDamage) {
                    "Ready (OFF)"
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
            val stillAvailable = report.supportsOneHitDamage
            val nextEnabled = if (stillAvailable) current.enabled else false
            _state.value = current.copy(
                initialized = true,
                available = stillAvailable,
                enabled = nextEnabled,
                statusMessage = when {
                    !stillAvailable -> "Unavailable: ${report.statusDetail}"
                    nextEnabled -> "Active (One Hit Damage ON)"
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
                    _state.value = _state.value.copy(
                        available = true,
                        enabled = enable,
                        statusMessage = if (enable) "Active (${result.detail})" else "Ready (OFF)"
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

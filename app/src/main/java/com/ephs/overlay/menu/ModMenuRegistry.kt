package com.ephs.overlay.menu

import android.content.Context
import com.ephs.overlay.bridge.IpcTargetBridge
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import com.ephs.overlay.modules.GameSpeedModule
import com.ephs.overlay.modules.GameSpeedState
import com.ephs.overlay.modules.ModuleActionResult
import com.ephs.overlay.modules.OneHitDamageConfig
import com.ephs.overlay.modules.OneHitDamageModule
import com.ephs.overlay.modules.OneHitDamageState
import com.ephs.overlay.modules.SpeedPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class ModMenuRegistry(
    private val targetBridge: TargetBridge
) {
    val oneHitDamageModule = OneHitDamageModule(targetBridge)
    val gameSpeedModule = GameSpeedModule(targetBridge)

    val compatibility: StateFlow<TargetCompatibilityReport> = targetBridge.compatibilityState
    val oneHitState: StateFlow<OneHitDamageState> = oneHitDamageModule.state
    val gameSpeedState: StateFlow<GameSpeedState> = gameSpeedModule.state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var collectorJob: Job? = null

    fun initialize() {
        targetBridge.connect()
        val report = targetBridge.inspectCompatibility()
        oneHitDamageModule.applyCompatibilityReport(report)
        gameSpeedModule.applyCompatibilityReport(report)
        startCollectingBridgeState()
    }

    fun refreshCompatibility(): TargetCompatibilityReport {
        targetBridge.connect()
        val report = targetBridge.queryLiveState()
        oneHitDamageModule.applyCompatibilityReport(report)
        gameSpeedModule.applyCompatibilityReport(report)
        startCollectingBridgeState()
        return report
    }

    fun syncLiveState(): TargetCompatibilityReport {
        val report = gameSpeedModule.syncFromRemote()
        oneHitDamageModule.applyCompatibilityReport(report)
        return report
    }

    fun setOneHitDamage(enabled: Boolean): ModuleActionResult {
        return oneHitDamageModule.setEnabled(enabled)
    }

    fun updateOneHitConfig(config: OneHitDamageConfig): ModuleActionResult {
        return oneHitDamageModule.updateConfig(config)
    }

    fun runOneHitSelfTest(): ModuleActionResult {
        return oneHitDamageModule.runSelfTest()
    }

    fun selectSpeedPreset(preset: SpeedPreset): ModuleActionResult {
        return gameSpeedModule.selectPreset(preset)
    }

    fun resetGameSpeed(): ModuleActionResult {
        return gameSpeedModule.resetToNormal()
    }

    fun menuItems(): List<ModMenuItem> {
        val oneHit = oneHitState.value
        val speed = gameSpeedState.value
        return listOf(
            ModMenuItem(
                id = "one_hit_damage",
                title = "One Hit Damage",
                subtitle = oneHit.statusMessage,
                category = MenuTab.MODIFICATIONS,
                availability = when {
                    !oneHit.available -> FeatureAvailability.UNAVAILABLE
                    oneHit.isConfirmedActive -> FeatureAvailability.ACTIVE
                    else -> FeatureAvailability.AVAILABLE
                }
            ),
            ModMenuItem(
                id = "game_speed",
                title = "Game Speed",
                subtitle = speed.statusMessage,
                category = MenuTab.MODIFICATIONS,
                availability = when {
                    !speed.available -> FeatureAvailability.UNAVAILABLE
                    speed.isConfirmedActive -> FeatureAvailability.ACTIVE
                    else -> FeatureAvailability.AVAILABLE
                }
            )
        )
    }

    fun shutdown() {
        // Stop background collection first so stale emissions cannot race with shutdown.
        collectorJob?.cancel()
        collectorJob = null
        // Restore gameplay modifiers while the IPC bridge is still connected, then unbind.
        oneHitDamageModule.shutdown()
        gameSpeedModule.shutdown()
        targetBridge.disconnect()
    }

    private fun startCollectingBridgeState() {
        if (collectorJob?.isActive == true) return
        collectorJob = scope.launch {
            targetBridge.compatibilityState
                .distinctUntilChangedBy {
                    listOf(
                        it.bridgeStatus,
                        it.supportsOneHitDamage,
                        it.supportsGameSpeed,
                        it.supportedMaxSpeedMultiplier
                    )
                }
                .drop(1)
                .collect { report ->
                    oneHitDamageModule.applyCompatibilityReport(report)
                    gameSpeedModule.applyCompatibilityReport(report)
                }
        }
    }

    companion object {
        @Volatile
        private var instance: ModMenuRegistry? = null

        fun getInstance(context: Context): ModMenuRegistry {
            return instance ?: synchronized(this) {
                instance ?: ModMenuRegistry(IpcTargetBridge(context.applicationContext)).also {
                    instance = it
                }
            }
        }
    }
}

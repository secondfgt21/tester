package com.ephs.overlay.menu

import android.content.Context
import com.ephs.overlay.bridge.DefaultTargetBridge
import com.ephs.overlay.bridge.TargetBridge
import com.ephs.overlay.bridge.TargetCompatibilityReport
import com.ephs.overlay.modules.GameSpeedModule
import com.ephs.overlay.modules.GameSpeedState
import com.ephs.overlay.modules.ModuleActionResult
import com.ephs.overlay.modules.OneHitDamageModule
import com.ephs.overlay.modules.OneHitDamageState
import com.ephs.overlay.modules.SpeedPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ModMenuRegistry(
    private val targetBridge: TargetBridge
) {
    val oneHitDamageModule = OneHitDamageModule(targetBridge)
    val gameSpeedModule = GameSpeedModule(targetBridge)

    private val _compatibility = MutableStateFlow(targetBridge.inspectCompatibility())
    val compatibility: StateFlow<TargetCompatibilityReport> = _compatibility.asStateFlow()

    val oneHitState: StateFlow<OneHitDamageState> = oneHitDamageModule.state
    val gameSpeedState: StateFlow<GameSpeedState> = gameSpeedModule.state

    fun initialize() {
        _compatibility.value = targetBridge.inspectCompatibility()
        oneHitDamageModule.initialize()
        gameSpeedModule.initialize()
    }

    fun refreshCompatibility(): TargetCompatibilityReport {
        val report = targetBridge.inspectCompatibility()
        _compatibility.value = report
        oneHitDamageModule.refreshCompatibility()
        gameSpeedModule.refreshCompatibility()
        return report
    }

    fun setOneHitDamage(enabled: Boolean): ModuleActionResult {
        val result = oneHitDamageModule.setEnabled(enabled)
        _compatibility.value = targetBridge.inspectCompatibility()
        return result
    }

    fun selectSpeedPreset(preset: SpeedPreset): ModuleActionResult {
        val result = gameSpeedModule.selectPreset(preset)
        _compatibility.value = targetBridge.inspectCompatibility()
        return result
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
                    oneHit.enabled -> FeatureAvailability.ACTIVE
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
                    speed.activePreset != null && speed.activePreset != SpeedPreset.NORMAL_1X ->
                        FeatureAvailability.ACTIVE
                    else -> FeatureAvailability.AVAILABLE
                }
            )
        )
    }

    fun shutdown() {
        oneHitDamageModule.shutdown()
        gameSpeedModule.shutdown()
    }

    companion object {
        @Volatile
        private var instance: ModMenuRegistry? = null

        fun getInstance(context: Context): ModMenuRegistry {
            return instance ?: synchronized(this) {
                instance ?: ModMenuRegistry(DefaultTargetBridge(context.applicationContext)).also {
                    instance = it
                }
            }
        }
    }
}

package com.ephs.overlay.menu

import com.ephs.overlay.bridge.TargetCompatibilityReport
import com.ephs.overlay.modules.GameSpeedState
import com.ephs.overlay.modules.OneHitDamageState
import com.ephs.overlay.storage.OverlayRuntimeState

data class ModMenuState(
    val overlayState: OverlayRuntimeState,
    val settings: ModMenuSettings,
    val compatibility: TargetCompatibilityReport,
    val oneHitDamage: OneHitDamageState,
    val gameSpeed: GameSpeedState
)

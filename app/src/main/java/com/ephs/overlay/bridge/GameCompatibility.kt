package com.ephs.overlay.bridge

enum class BridgeStatus(val label: String) {
    TARGET_NOT_INSTALLED("TARGET NOT INSTALLED"),
    AUTHORIZED_INTERFACE_UNAVAILABLE("NO AUTHORIZED INTERFACE"),
    CONNECTING("CONNECTING"),
    CONNECTED("CONNECTED"),
    ERROR("BRIDGE ERROR")
}

data class TargetCompatibilityReport(
    val targetGameName: String,
    val targetPackage: String,
    val targetInstalled: Boolean,
    val targetVersionName: String?,
    val targetVersionCode: Long?,
    val bridgeStatus: BridgeStatus,
    val supportsOneHitDamage: Boolean,
    val supportsGameSpeed: Boolean,
    val supportedMaxSpeedMultiplier: Float?,
    val currentOneHitEnabled: Boolean = false,
    val currentSpeedMultiplier: Float? = null,
    val connectedBuildTag: String? = null,
    val statusDetail: String,
    val requiredTestInterface: String
)

object GameCompatibility {
    const val TARGET_GAME_NAME = "Oopsie Croco"
    const val TARGET_PACKAGE = "com.oopsie.croco.challenge.leisure.battle.game"
    const val AUTHORIZED_BRIDGE_ACTION =
        "com.oopsie.croco.challenge.leisure.battle.game.action.EPHS_TEST_BRIDGE"

    const val REQUIRED_INTERFACE_SPEC =
        "The retail Oopsie Croco APK does not expose an authorized bridge service " +
            "($AUTHORIZED_BRIDGE_ACTION). Android sandboxing prevents a separate non-root app " +
            "from reading or modifying another app's process memory; without an official game-side " +
            "interface, One Hit Damage and Game Speed remain UNAVAILABLE."
}

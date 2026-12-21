package com.ephs.overlay.modules

enum class FeatureConfirmationState(val badgeLabel: String) {
    UNAVAILABLE("UNAVAILABLE"),
    READY("READY"),
    PENDING("SYNCING"),
    CONFIRMED_ACTIVE("ACTIVE"),
    ERROR("ERROR")
}

enum class DamageMode(
    val label: String,
    val wireName: String,
    val defaultValue: Int
) {
    INSTANT_KILL("Instant Kill", "INSTANT_KILL", 0),
    MULTIPLIER_10X("10x Dmg", "MULTIPLIER", 10),
    MULTIPLIER_100X("100x Dmg", "MULTIPLIER", 100),
    FIXED_999K("999k Fixed", "FIXED_OVERRIDE", 999_999);

    companion object {
        fun fromName(name: String?): DamageMode {
            return entries.firstOrNull { it.name == name } ?: INSTANT_KILL
        }
    }
}

enum class DamageTargetScope(val label: String, val wireName: String) {
    ENEMIES_ONLY("Enemies Only", "ENEMIES_ONLY"),
    ALL_TEST_TARGETS("All Test Targets", "ALL_TEST_TARGETS")
}

data class OneHitDamageConfig(
    val mode: DamageMode = DamageMode.INSTANT_KILL,
    val customValue: Int = mode.defaultValue,
    val targetScope: DamageTargetScope = DamageTargetScope.ENEMIES_ONLY
) {
    val effectiveValue: Int
        get() = when (mode) {
            DamageMode.INSTANT_KILL -> 0
            else -> customValue.coerceAtLeast(1)
        }

    val summaryLabel: String
        get() = "${mode.label} (${targetScope.label})"
}

sealed class ModuleActionResult {
    data class Applied(val message: String) : ModuleActionResult()
    data class Unavailable(val reason: String) : ModuleActionResult()
    data class Failed(val reason: String) : ModuleActionResult()
}

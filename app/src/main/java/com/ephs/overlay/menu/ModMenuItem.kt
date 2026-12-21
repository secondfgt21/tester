package com.ephs.overlay.menu

enum class MenuTab(val title: String) {
    HOME("HOME"),
    MODIFICATIONS("MODS"),
    SETTINGS("SETTINGS"),
    INFO("INFO")
}

enum class FeatureAvailability(val badgeText: String) {
    AVAILABLE("READY"),
    ACTIVE("ACTIVE"),
    UNAVAILABLE("UNAVAILABLE")
}

data class ModMenuItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: MenuTab,
    val availability: FeatureAvailability
)

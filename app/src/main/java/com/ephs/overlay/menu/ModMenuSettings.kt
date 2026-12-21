package com.ephs.overlay.menu

enum class MenuSize(
    val label: String,
    val widthDp: Int,
    val maxHeightDp: Int
) {
    COMPACT("Compact", 268, 340),
    MEDIUM("Medium", 304, 420),
    LARGE("Large", 340, 500);

    companion object {
        fun fromName(name: String?): MenuSize {
            return entries.firstOrNull { it.name == name } ?: MEDIUM
        }
    }
}

data class ModMenuSettings(
    val bubbleVisible: Boolean = true,
    val menuOpacity: Float = DEFAULT_OPACITY,
    val menuSize: MenuSize = MenuSize.MEDIUM,
    val bubbleX: Int = UNSET_COORD,
    val bubbleY: Int = UNSET_COORD,
    val lastExpanded: Boolean = false
) {
    val hasSavedBubblePosition: Boolean
        get() = bubbleX != UNSET_COORD && bubbleY != UNSET_COORD

    companion object {
        const val UNSET_COORD = Int.MIN_VALUE
        const val MIN_OPACITY = 0.45f
        const val MAX_OPACITY = 1.0f
        const val DEFAULT_OPACITY = 0.92f
    }
}

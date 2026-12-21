package com.ephs.overlay.overlay

data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class ClampedPosition(
    val x: Int,
    val y: Int
)

object OverlayBounds {

    fun clampPosition(
        x: Int,
        y: Int,
        viewWidth: Int,
        viewHeight: Int,
        bounds: ScreenBounds,
        marginPx: Int = 8
    ): ClampedPosition {
        val safeMargin = marginPx.coerceAtLeast(0)
        val availW = (bounds.width - safeMargin * 2).coerceAtLeast(0)
        val availH = (bounds.height - safeMargin * 2).coerceAtLeast(0)
        val minX = bounds.left + safeMargin
        val minY = bounds.top + safeMargin

        val clampedX = if (viewWidth >= availW) {
            minX
        } else {
            x.coerceIn(minX, minX + availW - viewWidth)
        }
        val clampedY = if (viewHeight >= availH) {
            minY
        } else {
            y.coerceIn(minY, minY + availH - viewHeight)
        }
        return ClampedPosition(clampedX, clampedY)
    }

    fun defaultBubblePosition(
        bounds: ScreenBounds,
        bubbleSizePx: Int,
        marginPx: Int = 12
    ): ClampedPosition {
        val preferredX = bounds.left + marginPx
        val preferredY = bounds.top + (bounds.height * 0.22f).toInt()
        return clampPosition(
            x = preferredX,
            y = preferredY,
            viewWidth = bubbleSizePx,
            viewHeight = bubbleSizePx,
            bounds = bounds,
            marginPx = marginPx
        )
    }
}

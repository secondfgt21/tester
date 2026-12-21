package com.ephs.overlay

import android.graphics.Rect

data class ClampedPosition(
    val x: Int,
    val y: Int
)

object OverlayBounds {
    fun clampExpandedPanel(
        x: Int,
        y: Int,
        panelWidth: Int,
        panelHeight: Int,
        bounds: Rect,
        marginPx: Int = 8
    ): ClampedPosition {
        val safeMargin = marginPx.coerceAtLeast(0)
        val availW = (bounds.width() - safeMargin * 2).coerceAtLeast(0)
        val availH = (bounds.height() - safeMargin * 2).coerceAtLeast(0)
        val minX = bounds.left + safeMargin
        val minY = bounds.top + safeMargin

        val cx = if (panelWidth >= availW) minX else x.coerceIn(minX, minX + availW - panelWidth)
        val cy = if (panelHeight >= availH) minY else y.coerceIn(minY, minY + availH - panelHeight)
        return ClampedPosition(cx, cy)
    }
}

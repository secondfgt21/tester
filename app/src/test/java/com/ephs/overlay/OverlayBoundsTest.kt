package com.ephs.overlay

import com.ephs.overlay.overlay.OverlayBounds
import com.ephs.overlay.overlay.ScreenBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayBoundsTest {

    @Test
    fun clampPosition_keepsViewInsideUsableInsets() {
        // Simulates POCO X6 Pro portrait usable area with status/nav bar insets
        val bounds = ScreenBounds(left = 0, top = 110, right = 1220, bottom = 2640)
        val clamped = OverlayBounds.clampPosition(
            x = -200,
            y = 5000,
            viewWidth = 156,
            viewHeight = 156,
            bounds = bounds,
            marginPx = 12
        )
        assertEquals(12, clamped.x)
        assertEquals(2640 - 12 - 156, clamped.y)
    }

    @Test
    fun clampPosition_handlesOversizedPanelGracefully() {
        val bounds = ScreenBounds(left = 40, top = 20, right = 340, bottom = 220)
        val clamped = OverlayBounds.clampPosition(
            x = 500,
            y = 500,
            viewWidth = 400,
            viewHeight = 300,
            bounds = bounds,
            marginPx = 10
        )
        assertEquals(50, clamped.x)
        assertEquals(30, clamped.y)
    }

    @Test
    fun defaultBubblePosition_staysWithinBoundsOnLandscapeRotation() {
        val landscapeBounds = ScreenBounds(left = 100, top = 0, right = 2612, bottom = 1220)
        val pos = OverlayBounds.defaultBubblePosition(
            bounds = landscapeBounds,
            bubbleSizePx = 156,
            marginPx = 16
        )
        assertTrue(pos.x >= landscapeBounds.left + 16)
        assertTrue(pos.y >= landscapeBounds.top + 16)
        assertTrue(pos.x + 156 <= landscapeBounds.right - 16)
        assertTrue(pos.y + 156 <= landscapeBounds.bottom - 16)
    }
}

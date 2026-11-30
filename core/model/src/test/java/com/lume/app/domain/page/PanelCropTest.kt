package com.lume.app.domain.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelCropTest {
    @Test
    fun fractionsBecomePixels() {
        assertEquals(PixelBox(100, 300, 500, 900), PanelCrop.pixels(PageRect(0.1f, 0.2f, 0.5f, 0.6f), 1000, 1500))
    }

    @Test
    fun marginStaysInsideTheImage() {
        assertEquals(PixelBox(0, 0, 1000, 1000), PanelCrop.pixels(PageRect(0f, 0f, 1f, 1f), 1000, 1000, margin = 0.02f))
        assertEquals(PixelBox(80, 80, 520, 520), PanelCrop.pixels(PageRect(0.1f, 0.1f, 0.5f, 0.5f), 1000, 1000, margin = 0.02f))
    }

    @Test
    fun swappedOrEmptyRectStillGivesAPixel() {
        assertEquals(PixelBox(100, 100, 500, 500), PanelCrop.pixels(PageRect(0.5f, 0.5f, 0.1f, 0.1f), 1000, 1000))
        val empty = PanelCrop.pixels(PageRect(1f, 1f, 1f, 1f), 10, 10)
        assertEquals(1, empty.width)
        assertEquals(1, empty.height)
    }

    @Test
    fun cornerDragKeepsMinimumSize() {
        val r = PanelCrop.dragCorner(PageRect(0.2f, 0.2f, 0.6f, 0.6f), 0, 0.9f, 0.9f)
        assertEquals(0.6f - PanelCrop.MIN_SIDE, r.left, 1e-6f)
        assertEquals(0.6f - PanelCrop.MIN_SIDE, r.top, 1e-6f)
        assertEquals(0.6f, r.right, 1e-6f)
        val out = PanelCrop.dragCorner(PageRect(0.2f, 0.2f, 0.6f, 0.6f), 2, 1f, 1f)
        assertEquals(PageRect(0.2f, 0.2f, 1f, 1f), out)
    }

    @Test
    fun moveStopsAtEdges() {
        assertEquals(PageRect(0.6f, 0f, 1f, 0.4f), PanelCrop.move(PageRect(0.5f, 0.1f, 0.9f, 0.5f), 0.5f, -0.5f))
    }

    @Test
    fun picksSmallestPanelUnderTap() {
        val big = PageRect(0f, 0f, 1f, 0.5f)
        val inset = PageRect(0.6f, 0.1f, 0.9f, 0.4f)
        assertEquals(inset, PanelCrop.panelAt(listOf(big, inset), 0.7f, 0.2f))
        assertEquals(big, PanelCrop.panelAt(listOf(big, inset), 0.2f, 0.2f))
        assertNull(PanelCrop.panelAt(listOf(big, inset), 0.2f, 0.8f))
    }
}

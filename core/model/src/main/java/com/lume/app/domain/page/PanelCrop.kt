package com.lume.app.domain.page

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A crop in image pixels: left/top inclusive, right/bottom exclusive. */
data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Crop math for "Share panel": page fractions (0..1) to pixels of the full-size image. */
object PanelCrop {
    /** Smallest crop side as a page fraction, so a drag can't shrink the box to nothing. */
    const val MIN_SIDE = 0.05f

    /**
     * [rect] (page fractions) grown by [margin] on each side, then in pixels of a
     * [width]×[height] image, kept inside the image and at least one pixel wide and tall.
     */
    fun pixels(rect: PageRect, width: Int, height: Int, margin: Float = 0f): PixelBox {
        require(width > 0 && height > 0)
        val r = normalized(rect)
        val left = ((r.left - margin) * width).roundToInt().coerceIn(0, width - 1)
        val top = ((r.top - margin) * height).roundToInt().coerceIn(0, height - 1)
        val right = ((r.right + margin) * width).roundToInt().coerceIn(left + 1, width)
        val bottom = ((r.bottom + margin) * height).roundToInt().coerceIn(top + 1, height)
        return PixelBox(left, top, right, bottom)
    }

    /** Corners in order and inside the page. */
    fun normalized(rect: PageRect): PageRect = PageRect(
        left = min(rect.left, rect.right).coerceIn(0f, 1f),
        top = min(rect.top, rect.bottom).coerceIn(0f, 1f),
        right = max(rect.left, rect.right).coerceIn(0f, 1f),
        bottom = max(rect.top, rect.bottom).coerceIn(0f, 1f),
    )

    /**
     * Moves one corner of [rect] by ([dx], [dy]) page fractions. [corner]: 0 top-left, 1 top-right,
     * 2 bottom-right, 3 bottom-left. The opposite corner stays; the box keeps [MIN_SIDE].
     */
    fun dragCorner(rect: PageRect, corner: Int, dx: Float, dy: Float): PageRect {
        val norm = normalized(rect)
        var l = norm.left
        var t = norm.top
        var r = norm.right
        var b = norm.bottom
        when (corner) {
            0 -> {
                l = (l + dx).coerceIn(0f, maxOf(0f, r - MIN_SIDE))
                t = (t + dy).coerceIn(0f, maxOf(0f, b - MIN_SIDE))
            }
            1 -> {
                r = (r + dx).coerceIn(minOf(1f, l + MIN_SIDE), 1f)
                t = (t + dy).coerceIn(0f, maxOf(0f, b - MIN_SIDE))
            }
            2 -> {
                r = (r + dx).coerceIn(minOf(1f, l + MIN_SIDE), 1f)
                b = (b + dy).coerceIn(minOf(1f, t + MIN_SIDE), 1f)
            }
            else -> {
                l = (l + dx).coerceIn(0f, maxOf(0f, r - MIN_SIDE))
                b = (b + dy).coerceIn(minOf(1f, t + MIN_SIDE), 1f)
            }
        }
        return PageRect(l, t, r, b)
    }

    /** Moves the whole box by ([dx], [dy]), stopping at the page edges. */
    fun move(rect: PageRect, dx: Float, dy: Float): PageRect {
        val mx = dx.coerceIn(-rect.left, 1f - rect.right)
        val my = dy.coerceIn(-rect.top, 1f - rect.bottom)
        return PageRect(rect.left + mx, rect.top + my, rect.right + mx, rect.bottom + my)
    }

    /** The smallest panel under ([x], [y]), so a panel inside a bigger one can still be picked. */
    fun panelAt(panels: List<PageRect>, x: Float, y: Float): PageRect? =
        panels.filter { it.contains(x, y) }.minByOrNull { it.area }
}

package com.lokal.browser.ui

import kotlin.math.floor

/**
 * Places of the main screen's buttons (docs/PLAN.md, 1.3). Rows grow upwards from a line; the line's height y is all that moves.
 * Usual: under [top] only the lowest row ([usual] of them), the one above peeps out of the haze. Pulled down: all of them, and if they
 * don't fit, the list scrolls further down to the topmost row. Pure, in pixels.
 */
data class HomeGrid(val count: Int, val columns: Int, val cellWidth: Float, val rowHeight: Float, val top: Float, val bottom: Float,
    /** How many rows are seen in the usual position. */
    val usual: Int = 1,
) {
    val rows: Int = ((count + columns - 1) / columns).coerceAtLeast(1)

    /** The line's place in the usual position. */
    val closed: Float = top + minOf(rows, usual) * rowHeight
    /** The topmost row is fully seen. */
    val last: Float = top + rows * rowHeight
    /** Pulled down: the lowest row stands on the panel, or everything is seen even earlier. */
    val open: Float = last.coerceAtMost(maxOf(bottom, closed))

    val canOpen: Boolean get() = open > closed

    fun x(index: Int): Float = index % columns * cellWidth
    /** From the line up. */
    fun y(index: Int): Float = -(index / columns + 1) * rowHeight

    /** Whose place is at [x] and [up] above the line. */
    fun indexAt(x: Float, up: Float): Int {
        val column = floor(x / cellWidth).toInt().coerceIn(0, columns - 1)
        val row = floor(up / rowHeight).toInt().coerceIn(0, rows - 1)
        return (row * columns + column).coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    /** Where to go when let go at [y] with [velocity] (px/s, down is positive); null — in the scrolling part, just roll on. */
    fun settle(y: Float, velocity: Float): Float? = when {
        y >= open -> null
        velocity > FLING -> open
        velocity < -FLING -> closed
        else -> if (y - closed > (open - closed) / 2) open else closed
    }

    private companion object {
        const val FLING = 400f
    }
}

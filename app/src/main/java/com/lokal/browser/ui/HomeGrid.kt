package com.lokal.browser.ui

import kotlin.math.floor

/**
 * Places of the main screen's buttons (docs/PLAN.md, 1.3). Rows grow upwards from a line; the line's height y is all that moves.
 * Usual: all rows are above the screen. Pulled down: the topmost one stands at [top], and if they don't fit, the lowest one stands on the
 * panel and the list scrolls further down. Pure, in pixels.
 */
data class HomeGrid(val count: Int, val columns: Int, val cellWidth: Float, val rowHeight: Float, val top: Float, val bottom: Float) {
    val rows: Int = ((count + columns - 1) / columns).coerceAtLeast(1)

    /** The line's place in the usual position. */
    val closed: Float = 0f
    /** The topmost row is fully seen. */
    val last: Float = top + rows * rowHeight
    /** Pulled down: the lowest row stands on the panel, or everything is seen even earlier. */
    val open: Float = last.coerceAtMost(maxOf(bottom, top + rowHeight))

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

    companion object {
        private const val FLING = 400f

        /** Let go after pulling up from the usual position by [pull]: far or quick enough to open the tabs. [dp] — pixels in one. */
        fun opensTabs(pull: Float, velocity: Float, dp: Float): Boolean = when {
            // Thought better of it and went back.
            velocity > 300 * dp -> false
            velocity < -300 * dp -> pull > 24 * dp
            else -> pull > 90 * dp
        }
    }
}

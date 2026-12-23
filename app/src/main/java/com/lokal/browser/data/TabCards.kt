package com.lokal.browser.data

import com.lokal.browser.web.KeyboardLayout

/**
 * The cards of the tabs screen (docs/PLAN.md, 1.5): the newest is at the bottom right, the next to the left of it, then the
 * row above. So the lower rows are always full, and only the upper left place may be empty. Pure.
 */
object TabCards {
    const val COLUMNS = 2

    /** In the order the grid lays them out: from the bottom up, from right to left. */
    fun <T> order(oldestFirst: List<T>): List<T> = oldestFirst.asReversed()

    /** The rows as they are seen, from the top; null — an empty place. */
    fun <T> rows(oldestFirst: List<T>): List<List<T?>> =
        order(oldestFirst).chunked(COLUMNS) { row -> (row + List(COLUMNS - row.size) { null }).reversed() }.reversed()

    /** Every word is in the title or the address, maybe typed in the other keyboard layout. */
    fun find(tabs: List<TabState>, query: String): List<TabState> {
        val typed = query.trim().lowercase()
        if (typed.isEmpty()) return tabs
        val variants = listOf(typed, KeyboardLayout.toRussian(typed), KeyboardLayout.toEnglish(typed)).distinct().map { it.split(Regex("\\s+")) }
        return tabs.filter { tab ->
            val text = "${tab.title} ${tab.url}".lowercase()
            variants.any { words -> words.all(text::contains) }
        }
    }
}

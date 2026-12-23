package com.lokal.browser.data

import com.lokal.browser.web.KeyboardLayout

private val SPACES = Regex("\\s+")

/** Search in a list: every word of [query] is in the item's [text], maybe typed in the other keyboard layout. */
fun <T> List<T>.matching(query: String, text: (T) -> String): List<T> {
    val typed = query.trim().lowercase()
    if (typed.isEmpty()) return this
    val variants = listOf(typed, KeyboardLayout.toRussian(typed), KeyboardLayout.toEnglish(typed)).distinct().map { it.split(SPACES) }
    return filter { item ->
        val where = text(item).lowercase()
        variants.any { words -> words.all(where::contains) }
    }
}

package com.lokal.browser.web

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestTest {
    private val marks = listOf(
        Bookmark("1", "Почта", "https://mail.ru/"), Bookmark("2", "Моя почта", "https://www.gmail.com/"),
        Bookmark("3", "Почта папка"), Bookmark("4", "Remake", "https://a.ru/почта"),
    )
    private fun visit(url: String, title: String) = HistoryEntry("x", url, title, 0)
    private fun titles(typed: String, history: List<HistoryEntry> = emptyList()) = Suggest.own(typed, marks, history).map { it.text }

    @Test fun bestFirstAndNoFolders() = assertEquals(listOf("Почта", "Моя почта", "Remake"), titles("почта"))

    @Test fun wrongLayout() {
        assertEquals(listOf("Почта", "Моя почта"), titles("gjxnf").take(2))
        assertEquals(listOf("Remake"), titles("куьфлу"))
        assertEquals("привет", KeyboardLayout.toRussian("Ghbdtn"))
    }

    @Test fun everyWordIsNeeded() = assertEquals(listOf("Моя почта"), titles("почта gmail"))

    @Test fun historyWithoutBookmarksAndRepeats() {
        val h = listOf(visit("https://mail.ru", "Почта Mail"), visit("https://p.ru/#a", "Почта России"), visit("https://p.ru/", "Почта России"), visit("https://q.ru/почта", ""))
        val got = Suggest.own("почта", marks, h).filter { it.kind == Suggestion.Kind.History }
        assertEquals(listOf("Почта России", "q.ru"), got.map { it.text })
    }

    @Test fun limits() = assertEquals(5, Suggest.own("p", emptyList(), List(50) { visit("https://p$it.ru", "") }).size)

    @Test fun engineIsAskedOnlyAboutSearches() {
        assertTrue(Suggest.isForEngine("погода"))
        for (s in listOf("п", "ya.ru", "https://ya.ru/secret", "http://")) assertFalse(s, Suggest.isForEngine(s))
    }

    @Test fun answer() {
        assertEquals(listOf("a b", "ac"), Suggest.parse("""["a",["a b","",5,"ac"],[],{"x":1}]""").map { it.text })
        assertEquals(0, Suggest.parse("""["a"]""").size)
    }
}

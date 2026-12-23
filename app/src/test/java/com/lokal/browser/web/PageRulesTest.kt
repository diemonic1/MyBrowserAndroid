package com.lokal.browser.web

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRulesTest {
    @Test fun panelFollowsTheScroll() {
        val p = PanelRules(50)
        p.onScroll(40, 40); assertTrue(p.shown)
        p.onScroll(20, 60); assertFalse(p.shown)
        p.onScroll(-30, 500); assertFalse(p.shown)
        p.onScroll(10, 510); p.onScroll(-30, 480); assertFalse(p.shown)
        p.onScroll(-25, 455); assertTrue(p.shown)
        p.onScroll(60, 515); assertFalse(p.shown)
        p.onScroll(-5, 0); assertTrue(p.shown)
    }

    @Test fun shortPageIsShortenedOnceAndDoesNotJump() {
        val full = 1000
        assertTrue(PanelRules.mustShorten(false, 1000, full))
        // Content between the short and the full height stays shortened.
        assertTrue(PanelRules.mustShorten(true, 950, full))
        assertFalse(PanelRules.mustShorten(true, 1500, full))
        assertFalse(PanelRules.mustShorten(false, 0, full))
        // Scrolls by less than it takes to hide the panel.
        assertTrue(PanelRules.mustShorten(false, 1040, full, slack = 50))
        assertFalse(PanelRules.mustShorten(false, 1051, full, slack = 50))
    }

    @Test fun shortenedPageKeepsThePanel() {
        val p = PanelRules(50)
        repeat(10) { p.onScroll(20, 20 * (it + 1), shortened = true) }
        assertTrue(p.shown)
    }

    @Test fun pageStateBytes() {
        val parts = mapOf("a" to byteArrayOf(1, 2, 3), "б" to ByteArray(0))
        val bytes = PageState.write(parts)
        val back = PageState.read(bytes)!!
        assertEquals(parts.keys, back.keys)
        assertArrayEquals(parts["a"], back["a"])
        assertNull(PageState.read(bytes.copyOf(bytes.size - 3)))
        assertNull(PageState.read(byteArrayOf(127, 1, 1, 1, 5)))
    }

    @Test fun errorsInWords() {
        val e = PageError.network("https://www.ya.ru/x", -2, "net::ERR_NAME_NOT_RESOLVED")
        assertEquals("Сайт не найден", e.title)
        assertTrue(e.text.contains("ya.ru") && e.text.endsWith("ERR_NAME_NOT_RESOLVED"))
        assertEquals("Нет интернета", PageError.network("https://ya.ru", -2, "net::ERR_INTERNET_DISCONNECTED").title)
    }
}

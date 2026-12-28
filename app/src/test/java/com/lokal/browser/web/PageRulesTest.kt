package com.lokal.browser.web

import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PageRulesTest {
    @get:Rule val russian = Russian()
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

    @Test fun shortPageKeepsThePanel() {
        val full = 1000
        assertTrue(PanelRules.mustStay(950, full, slack = 50))
        // Without the panel it would scroll by less than it takes to bring the panel back.
        assertTrue(PanelRules.mustStay(1050, full, slack = 50))
        assertFalse(PanelRules.mustStay(1051, full, slack = 50))
        val p = PanelRules(50)
        repeat(10) { p.onScroll(20, 20 * (it + 1), stays = true) }
        assertTrue(p.shown)
    }

    /** The panel hides at the very bottom: the page grows and is moved back by the engine, not by a finger. */
    @Test fun panelDoesNotComeBackAtTheEnd() {
        val p = PanelRules(50)
        p.onScroll(60, 900, atEnd = true); assertFalse(p.shown)
        repeat(5) { p.onScroll(-30, 870 - it * 30, atEnd = true) }
        assertFalse(p.shown)
        p.onScroll(-60, 690); assertTrue(p.shown)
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

    @Test fun backSkipsAttemptsAndCopies() {
        assertEquals(0, BackSteps.of(listOf("a", "a")))
        assertEquals(-3, BackSteps.of(listOf("a", "data:x", "b", "data:x")))
        assertEquals(0, BackSteps.of(listOf("a", "data:x")))
        assertEquals(-3, BackSteps.of(listOf("a", "a", "b", "b")))
        assertEquals(-1, BackSteps.of(listOf("a", "b")))
        assertEquals(-2, BackSteps.of(listOf("x", "a", "b", "b")))
        assertEquals(0, BackSteps.of(emptyList()))
    }
}

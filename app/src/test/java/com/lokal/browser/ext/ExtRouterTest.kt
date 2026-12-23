package com.lokal.browser.ext

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExtRouterTest {
    private class Ctx(kind: Kind, tab: Int = -1, frame: Int = 0) : ExtContext(kind, tab, frame) {
        val got = ArrayList<JSONObject>()
        override fun send(json: String) { got += JSONObject(json) }
    }
    private val r = ExtRouter()
    private val page = Ctx(ExtContext.Kind.Content, 1).also(r.contexts::add)
    private val frame = Ctx(ExtContext.Kind.Content, 1, 5).also(r.contexts::add)
    private val back = Ctx(ExtContext.Kind.Background).also(r.contexts::add)
    private val popup = Ctx(ExtContext.Kind.Page).also(r.contexts::add)
    private val answers = ArrayList<Pair<String?, String?>>()
    private fun ask(from: Ctx, to: List<ExtContext> = r.ofExtension(from)) = r.message("{\"a\":1}", "{}", to) { a, e -> answers += a to e }

    @Test fun messagesGoToTheExtensionAndTheFirstAnswerWins() {
        ask(page)
        assertTrue(frame.got.isEmpty() && page.got.isEmpty())
        val id = back.got.single().getInt("q")
        assertEquals("{\"a\":1}", popup.got.single().getString("m"))
        // A page that wasn't asked can't answer for others.
        r.replied(frame, id, "answer", "\"fake\"")
        assertTrue(answers.isEmpty())
        r.replied(popup, id, "none", null)
        r.replied(back, id, "answer", "5")
        r.replied(back, id, "answer", "6")
        assertEquals(listOf<Pair<String?, String?>>("5" to null), answers)
    }

    @Test fun nobodyListens() {
        ask(popup, r.ofTab(7, null))
        ask(page)
        back.got.single().getInt("q").let { r.replied(back, it, "none", null); r.replied(popup, it, "none", null) }
        ask(popup)
        r.replied(back, back.got.last().getInt("q"), "done", null)
        ask(popup)
        r.remove(back)
        assertEquals(listOf<Pair<String?, String?>>(null to ExtRouter.NOBODY, null to ExtRouter.NOBODY, null to null, null to null), answers)
    }

    @Test fun tabsAndFrames() {
        assertEquals(listOf<ExtContext>(page, frame), r.ofTab(1, null))
        assertEquals(listOf<ExtContext>(frame), r.ofTab(1, 5))
        assertTrue(r.ofTab(2, null).isEmpty())
    }

    @Test fun ports() {
        r.connect(page, "p", "n", "{}", listOf(back, popup))
        assertEquals("connect", back.got.single().getString("t"))
        r.accepted(back, "p", true)
        r.accepted(popup, "p", false)
        r.post(page, "p", "1")
        assertEquals(1, popup.got.size)
        assertEquals("1", back.got.last().getString("m"))
        r.post(back, "p", "2")
        assertEquals("2", page.got.single().getString("m"))
        r.post(frame, "p", "3") // not its port
        r.disconnect(frame, "p")
        assertEquals(1, page.got.size)
        r.remove(back)
        assertEquals("closed", page.got.last().getString("t"))
        r.connect(page, "q", "n", "{}", listOf(back))
        r.accepted(back, "q", false)
        assertEquals(ExtRouter.NOBODY, page.got.last().getString("e"))
    }

    @Test fun alarms() {
        val once = ExtAlarm.create("a", 1000, null, 1.0, null)
        assertEquals(61_000L, once.at)
        assertNull(once.after(70_000))
        val often = ExtAlarm.create("a", 0, null, null, 0.01)
        assertEquals(ExtAlarm.MIN_MS, often.at)
        assertEquals(60_000L, often.after(30_000)!!.at)
        // The browser was closed for a day: once, not a thousand times.
        assertEquals(86_430_000L, often.after(86_400_000)!!.at)
        assertEquals(500L, ExtAlarm.create("a", 500, 100.0, null, null).at)
    }
}

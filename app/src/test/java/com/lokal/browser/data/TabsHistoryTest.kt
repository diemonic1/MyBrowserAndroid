package com.lokal.browser.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TabsHistoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun tabs() {
        var t = Tabs().plus(TabState("a", "u", "")).plus(TabState("b", "u", ""))
        assertEquals("b", t.activeId)
        t = t.select("a").select("gone")
        assertEquals("a", t.activeId)
        assertEquals("a", t.without("b").activeId)
        assertNull(t.without("a").activeId)
        assertEquals("new", t.update("b", "new", "T").items[1].url)
        assertSame(t, t.update("b", "u", ""))
        assertSame(t, t.update("gone", "x", ""))
    }

    @Test fun backReturnsToTheTabWithTheLink() {
        val t = Tabs().plus(TabState("a", "u", "")).plus(TabState("b", "u", "", opener = "a"))
        assertEquals("a", t.openerOf("b"))
        assertNull(t.openerOf("a"))
        assertNull(t.without("a").openerOf("b"))
        assertEquals("a", Tabs.fromJson(JSONObject(t.toJson().toString())).openerOf("b"))
        val back = t.without("a").restore(TabState("a2", "u", ""), 0).renamedOpeners(mapOf("a" to "a2"))
        assertEquals("a2", back.openerOf("b"))
    }

    @Test fun closedTabsComeBackToTheirPlaces() {
        val all = Tabs(listOf("a", "b", "c", "d").map { TabState(it, it, "") }, "d")
        var t = all.without("b").without("d")
        assertEquals(listOf("a", "c"), t.items.map { it.id })
        t = t.restore(all.items[3], 2).restore(all.items[1], 1)
        assertEquals(all.items, t.items)
        assertSame(t, t.restore(all.items[1], 0))
        assertEquals("a", Tabs().restore(all.items[0], 7).items.single().id)
    }

    @Test fun cardsFillTheLowerRowsFirst() {
        fun rows(n: Int) = TabCards.rows((1..n).toList())
        assertEquals(emptyList<List<Int?>>(), rows(0))
        assertEquals(listOf(listOf(null, 1)), rows(1))
        assertEquals(listOf(listOf(1, 2)), rows(2))
        assertEquals(listOf(listOf(null, 1), listOf(2, 3)), rows(3))
        assertEquals(listOf(listOf(1, 2), listOf(3, 4)), rows(4))
        assertEquals(listOf(listOf(null, 1), listOf(2, 3), listOf(4, 5)), rows(5))
    }

    @Test fun findsTabs() {
        val tabs = listOf(TabState("1", "https://ya.ru/", "Яндекс"), TabState("2", "https://github.com/a", "GitHub · код"), TabState("3", "https://vk.com/", ""))
        fun find(q: String) = TabCards.find(tabs, q).map { it.id }
        assertEquals(listOf("1", "2", "3"), find("  "))
        assertEquals(listOf("2"), find("код GIT"))
        assertEquals(listOf("3"), find("vk"))
        assertEquals(listOf("1"), find("zyltrc"))
        assertEquals(listOf("2"), find("пшерги"))
        assertEquals(emptyList<String>(), find("нет такого"))
    }

    @Test fun historyDoesNotRepeat() {
        var h = History.record(emptyList(), "a", "A", 1000)
        h = History.record(h, "a", "", 2000)
        assertEquals(listOf("A" to 2000L), h.map { it.title to it.time })
        h = History.record(h, "b", "B", 3000)
        h = History.record(h, "a", "A", 4000)
        assertEquals(listOf("a", "b"), h.map { it.url })
        h = History.record(h, "b", "B", 3000 + 3 * 60_000)
        assertEquals(listOf("b", "a", "b"), h.map { it.url })
        assertEquals("New", History.updateTitle(h, "a", "New")[1].title)
        assertSame(h, History.updateTitle(h, "zzz", "New"))
    }

    @Test fun historyLimit() {
        var h = emptyList<HistoryEntry>()
        for (i in 0..History.MAX) h = History.record(h, "u$i", "", i * 1000L)
        assertEquals(History.MAX, h.size)
        assertEquals("u${History.MAX}", h[0].url)
    }

    @Test fun delayedSave() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        val files = FolderFiles(tmp.root)
        fun n() = files.read("s.json")?.let { JSONObject(String(it)).getInt("n") }
        val save = DelayedSave(JsonStore(files, "s.json"), 100, executor)
        for (i in 1..5) save.put { JSONObject().put("n", i) }
        assertNull(n())
        save.flush()
        assertEquals(5, n())
        files.delete("s.json")
        save.flush()
        assertNull(n())
        save.put { JSONObject().put("n", 6) }
        executor.shutdown()
        executor.awaitTermination(5, TimeUnit.SECONDS)
        assertEquals(6, n())
    }
}

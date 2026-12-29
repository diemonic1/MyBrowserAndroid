package com.lokal.browser.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarksTest {
    private fun folder(id: String, parent: String = "") = Bookmark(id, "Папка $id", parent = parent) // found by «gfgrf», the same word in the other layout
    private fun link(id: String, parent: String = "", url: String = "https://$id.ru/") = Bookmark(id, "Site $id", url, parent)
    private fun tree(vararg b: Bookmark) = b.fold(Bookmarks()) { all, one -> all.put(one) }
    private fun Bookmarks.ids(folder: String = "") = inFolder(folder).map { it.id }

    // f(a, g(b)), c
    private val some = tree(folder("f"), link("a", "f"), folder("g", "f"), link("b", "g"), link("c"))

    @Test fun addsToTheEnd() {
        assertEquals(listOf("f", "c"), some.ids())
        assertEquals(mapOf("" to listOf("f", "c"), "f" to listOf("a", "g"), "g" to listOf("b")), some.order)
        assertEquals(listOf("f", "a", "g", "b", "c"), some.walk().map { it.id }.toList())
        assertEquals("", tree(link("x", "gone")).items.getValue("x").parent)
        assertEquals("", tree(link("l"), link("x", "l")).items.getValue("x").parent)
    }

    @Test fun changesInPlace() {
        val r = some.put(some.items.getValue("a").copy(title = "New", from = "Chrome"))
        assertEquals(listOf("a", "g"), r.ids("f"))
        assertEquals("New" to "Chrome", r.items.getValue("a").let { it.title to it.from })
    }

    @Test fun movesBetweenFolders() {
        val r = some.put(some.items.getValue("c").copy(parent = "g"))
        assertEquals(listOf("f"), r.ids())
        assertEquals(listOf("b", "c"), r.ids("g"))
        val back = r.put(r.items.getValue("g").copy(parent = ""))
        assertEquals(listOf("f", "g"), back.ids())
        assertEquals(listOf("b", "c"), back.ids("g"))
        // The last one left: an empty order isn't written.
        assertEquals(setOf("", "f"), some.put(some.items.getValue("b").copy(parent = "")).order.keys)
    }

    @Test fun folderIsNotPutInsideItself() {
        for (to in listOf("f", "g")) {
            val r = some.put(some.items.getValue("f").copy(parent = to))
            assertEquals(some.items, r.items)
            assertEquals(some.order, r.order)
        }
        assertEquals(listOf("f"), some.folders(except = "g").map { it.first.id })
        assertEquals(listOf("f" to 0, "g" to 1), some.folders().map { it.first.id to it.second })
        assertTrue(some.folders(except = "f").isEmpty())
    }

    @Test fun removesWithTheContents() {
        val r = some.remove("f")
        assertEquals(setOf("c"), r.items.keys)
        assertEquals(mapOf("" to listOf("c")), r.order)
        assertTrue(r.remove("c").let { it.items.isEmpty() && it.order.isEmpty() })
        assertSame(some, some.remove("zzz"))
    }

    @Test fun reorders() {
        assertEquals(listOf("c", "f"), some.reorder("", listOf("c", "gone", "f")).ids())
        assertEquals(listOf("g", "a"), some.reorder("f", listOf("g")).ids("f"))
    }

    @Test fun brokenCircleStaysWhereItWasShown() {
        val raw = Bookmarks(mapOf("a" to folder("a", "b"), "b" to folder("b", "a"), "c" to link("c")))
        assertEquals(listOf("a", "c"), raw.ids())
        val r = raw.put(raw.items.getValue("b").copy(parent = ""))
        assertEquals(setOf("a", "b", "c"), r.ids().toSet())
        assertEquals("", r.items.getValue("a").parent)
        assertEquals(setOf("c"), raw.remove("a").items.keys)
    }

    @Test fun findsByAddress() {
        val b = tree(link("a", url = "https://Ya.ru/Page/#top"), link("b", url = "https://ya.ru/page"))
        assertEquals("a", b.find("https://ya.ru/page")?.id)
        assertNull(b.find("https://ya.ru/other"))
    }

    @Test fun searches() {
        assertEquals(listOf("b"), some.search("b.ru").map { it.id })
        assertEquals(listOf("f", "g"), some.search("gfgrf").map { it.id })
        assertEquals(listOf("a"), some.search("a.RU site").map { it.id })
        assertEquals(listOf("f", "g"), some.path("g").map { it.id })
    }

    @Test fun bigTree() {
        var all = Bookmarks()
        // 60 folders, up to 6 deep, 3000 bookmarks — much more than a person has.
        val items = HashMap<String, Bookmark>()
        val order = HashMap<String, MutableList<String>>()
        for (i in 0 until 60) folder("f$i", if (i % 6 == 0) "" else "f${i - 1}").let { items[it.id] = it; order.getOrPut(it.parent) { ArrayList() } += it.id }
        for (i in 0 until 3000) link("l$i", "f${i % 60}").let { items[it.id] = it; order.getOrPut(it.parent) { ArrayList() } += it.id }
        all = Bookmarks(items, order)
        val start = System.nanoTime()
        for (i in 0 until 50) all = all.put(all.items.getValue("l$i").copy(parent = "f${59 - i}"))
        all = all.remove("f0")
        val r = Bookmarks.fromJson(JSONObject(all.toJson().toString()))
        assertEquals(all.items, r.items)
        assertEquals(all.order, r.order)
        assertEquals(all.items.size, r.walk().count())
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms", ms < 5_000)
    }
}

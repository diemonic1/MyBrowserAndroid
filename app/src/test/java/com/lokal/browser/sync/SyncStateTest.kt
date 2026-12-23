package com.lokal.browser.sync

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the PC's examples don't cover: JSON as text, foreign fields, the tree. */
class SyncStateTest {
    @Test fun valuesAreComparedAsJson() {
        for ((a, b) in listOf(
            """{"t":"Пример","p":""}""" to """{ "p" : "", "t" : "\u041f\u0440\u0438\u043c\u0435\u0440" }""",
            "1" to "1.0", "100" to "1e2", "0" to "-0.0", """["a\/b"]""" to """["a/b"]""", """"😀"""" to """"\uD83D\uDE00"""", "null" to " null ",
        )) assertTrue("$a $b", JsonText.same(a, b))
        for ((a, b) in listOf("1" to "\"1\"", "[1,2]" to "[2,1]", """{"a":null}""" to "{}", "true" to "false", "1766430000000" to "1766430000001", "1" to null))
            assertFalse("$a $b", JsonText.same(a, b))
        assertTrue(JsonText.same(null, null))
    }

    @Test fun textsAreKeptAsTheyCame() {
        val text = """{"items":{"ui/New":{"v":{ "x" : 1.50, "y":[ ] },"s":5,"d":"pc","future":[1]},"bm/a":{"s":7,"d":"pc","x":true}}}"""
        val state = SyncState().apply { merge(SyncItem.readShared(text), 10) }
        assertEquals("""{ "x" : 1.50, "y":[ ] }""", state.items.getValue("ui/New").value)
        assertEquals("""{"items":{"bm/a":{"s":7,"d":"pc","x":true},"ui/New":{"v":{ "x" : 1.50, "y":[ ] },"s":5,"d":"pc"}}}""", state.document())
        val again = SyncState.fromJson(state.toJson())
        assertEquals(state.toJson(), again.toJson())
    }

    @Test fun brokenJson() {
        for (bad in listOf("", "{", "[1,]", "{\"a\"}", "{\"a\":1,}", "tru", "01", "1.", "\"a", "\"\\x\"", "\"\\u12\"", "[1] 2", "\"\n\"", "{1:2}", "[".repeat(100) + "]".repeat(100)))
            assertThrows(bad, JsonError::class.java) { JsonText.parse(bad) }
        assertThrows(JsonError::class.java) { SyncItem.read("""{"s":"later"}""") }
        assertThrows(JsonError::class.java) { JsonText.fields("""{"a":{"b":}}""") }
    }

    @Test fun strings() {
        for (s in listOf("", "\"\\/", "a\n\t\u0001\u2028", "Привет 😀", "\u0000")) assertEquals(s, JsonText.string(JsonText.quote(s)))
        // Half of an emoji would make the whole file unreadable for the PC.
        assertEquals("a\uFFFD", JsonText.string(JsonText.quote("a\uD83D")))
        assertEquals("\uFFFDb", JsonText.string(JsonText.quote("\uDE00b")))
    }

    @Test fun unknownFieldsSurviveAnEdit() {
        val state = SyncState(SyncItem.readAll("""{"bm/a":{"v":{"t":"А","u":"https://a.ru/","p":"","z":[1]},"s":5,"d":"pc","l":{"t":"А","u":"https://a.ru/","p":""},"hl":true}}"""))
        val here = mapOf("bm/a" to """{"t":"Б","u":"https://a.ru/","p":""}""")
        state.diff(here, 100, "me", join = false, PhoneRecords::keepUnknown)
        val item = state.items.getValue("bm/a")
        assertTrue(JsonText.same("""{"t":"Б","u":"https://a.ru/","p":"","z":[1]}""", item.value))
        assertEquals(100L to "me", item.time to item.device)
        val before = state.toJson()
        state.diff(here, 200, "me", join = false, PhoneRecords::keepUnknown)
        assertEquals(before, state.toJson())
        // A field the phone does know and has removed stays removed.
        assertEquals("""{"t":"Б","p":""}""", PhoneRecords.keepUnknown("bm/a", """{"t":"А","u":"x","p":""}""", """{"t":"Б","p":""}"""))
    }

    private fun records(b: Bookmarks, history: List<HistoryEntry> = emptyList()) = PhoneRecords(MemFiles(), b, history)

    @Test fun treeIsPutTogetherAsOnThePc() {
        // `ApplyBookmarks` of the PC, by hand: ids go up, whoever meets a lost folder or a circle on the way goes to the bar.
        val b = Bookmarks(listOf(
            Bookmark("a", "", "https://a/", "m"), Bookmark("m", "", parent = "gone"), Bookmark("z", "", "https://z/", "m"),
            Bookmark("c", "", parent = "d"), Bookmark("d", "", parent = "c"), Bookmark("b", "", "https://b/", "d"),
        ).associateBy { it.id })
        // a: its folder m is there, but m's own is lost. b: a circle above. c is the first in the circle, d stays in it; z comes after m.
        assertEquals(mapOf("a" to "", "m" to "", "z" to "m", "c" to "", "d" to "c", "b" to ""), b.items.keys.associateWith(b::folderOf))
    }

    @Test fun captureAndApply() {
        val start = Bookmarks().put(Bookmark("f", "Папка")).put(Bookmark("x", "Икс", "https://x.ru/", "f", from = "Chrome")).put(Bookmark("y", "Игрек", "https://y.ru/"))
        val r = records(start, listOf(HistoryEntry("h1", "https://a.ru/", "А", 5, "site1")))
        assertEquals(
            mapOf(
                "bmo/" to """["f","y"]""", "bm/f" to """{"t":"Папка","p":""}""", "bmo/f" to """["x"]""",
                "bm/x" to """{"t":"Икс","u":"https://x.ru/","f":"Chrome","p":"f"}""", "bm/y" to """{"t":"Игрек","u":"https://y.ru/","p":""}""",
            ), r.capture(),
        )
        assertEquals(mapOf("h/h1" to """{"u":"https://a.ru/","t":"А","d":5,"s":"site1"}"""), r.captureHistory())
        assertEquals(r.capture(), records(Bookmarks()).apply(r.capture()).capture())
        assertEquals(r.captureHistory(), records(Bookmarks()).applyHistory(r.captureHistory()).captureHistory())
        // The folder is deleted elsewhere, a bookmark was put into it here.
        assertEquals("""["x","y"]""", r.apply(mapOf("bm/f" to null, "bmo/f" to null, "bmo/" to """["x","gone","y"]""")).capture()["bmo/"])
        // Not in the order — to the end, by id.
        assertEquals("""["y","f","q"]""", r.apply(mapOf("bm/q" to """{"t":"Q","u":"https://q/","p":""}""", "bmo/" to """["y"]""")).capture()["bmo/"])
        // Rubbish instead of a value breaks nothing.
        assertEquals(r.capture(), r.apply(mapOf("bm/w" to "5")).capture())
    }

    @Test fun adoptsIdsOfTheSame() {
        val mine = Bookmarks().put(Bookmark("f1", "Работа")).put(Bookmark("a1", "А", "https://a/", "f1")).put(Bookmark("a2", "А", "https://a/", "f1")).put(Bookmark("b1", "Б", "https://b/"))
        val theirs = Bookmarks().put(Bookmark("F", "Работа")).put(Bookmark("A", "А", "https://a/", "F")).put(Bookmark("B", "Б", "https://other/"))
        val remote = records(theirs).capture().mapValues { SyncItem(it.value, 1, "pc") }
        val r = records(mine).adoptIds(remote)
        // One of the two twins takes the id, the other stays itself; another address is another bookmark.
        assertEquals(setOf("F", "A", "a2", "b1"), r.bookmarks.items.keys)
        assertEquals(listOf("A", "a2"), r.bookmarks.inFolder("F").map { it.id })
        assertSame(r, r.adoptIds(remote))
        // Deleted there — nothing to take.
        val same = records(mine)
        assertSame(same, same.adoptIds(remote.mapValues { SyncItem(null, 2, "pc", deleted = true) }))
    }

    @Test fun connectionProblems() {
        fun c(endpoint: String = "https://s3.cloud.ru", region: String = "r", tenant: String = "", bucket: String = "b", key: String = "k", secret: String = "s", password: String = "12345678") =
            SyncConnection(endpoint, region, tenant, bucket, "mybrowser", key, secret, password)
        assertNull(c().problem())
        for (bad in listOf(c("http://s3.cloud.ru"), c("s3.cloud.ru"), c("https://"), c(region = " "), c(bucket = ""), c(key = " "), c(key = "", tenant = "t"), c(secret = ""), c(password = "1234567")))
            assertTrue(bad.problem()!!.isNotEmpty())
        assertEquals("t:k", c(tenant = " t ").accessKey)
        assertEquals("other:k", c(tenant = "t", key = "other:k").accessKey)
    }
}

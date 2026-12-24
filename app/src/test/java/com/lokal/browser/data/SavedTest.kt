package com.lokal.browser.data

import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.SavedCopy
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class SavedTest {
    @get:Rule val temp = TemporaryFolder()
    private val key = ByteArray(32) { it.toByte() }
    private fun page(id: String, url: String) = SavedPage(id.repeat(32), url, "T", 5, 7, true, Base64.getEncoder().encodeToString(key))

    @Test fun sealedFilesReadFromAnyPlace() {
        val data = ByteArray(200_000) { (it * 31 % 251).toByte() }
        val folder = SealedFolder(temp.root, key)
        folder.write(3).use { it.write(data) }
        assertFalse(temp.root.resolve("3").readBytes().contentEquals(data))
        assertArrayEquals(data, folder.open(3).use { it.readBytes() })
        for (from in listOf(0L, 1L, 16L, 65_537L, 199_999L, 200_000L)) folder.open(3).use {
            assertEquals(from, it.skip(from))
            assertEquals(data.size - from.toInt(), it.available())
            assertArrayEquals(data.copyOfRange(from.toInt(), data.size), it.readBytes())
        }
    }

    @Test fun listOfPages() {
        val saved = SavedPages().with(page("a", "https://a.ru/#1")).with(page("b", "https://b.ru/"))
        assertEquals(saved, SavedPages.fromJson(JSONObject(saved.toJson().toString())))
        assertEquals("a".repeat(32), saved.find("https://a.ru/#2")?.id)
        // The new copy takes the place of the old one.
        assertEquals(listOf("c", "b"), saved.with(page("c", "https://a.ru/#9")).items.map { it.id.take(1) })
        assertEquals(1, saved.without("a".repeat(32)).items.size)
    }

    @Test fun keptPagesMakeRoomForNew() {
        fun kept(id: String, at: Long, size: Long) = page(id, "https://$id.ru/").copy(at = at, size = size)
        val all = SavedPages().with(kept("a", 1, 10)).with(kept("b", 5, 10)).with(kept("c", 6, 10))
        fun ids(p: SavedPages) = p.items.map { it.id.take(1) }
        assertEquals(listOf("c", "b", "a"), ids(all.within(30, 0)))
        assertEquals(listOf("c", "b"), ids(all.within(29, 0)))
        assertEquals(listOf("c", "b"), ids(all.within(100, 2)))
        assertEquals(listOf("c", "a"), ids(all.withoutUrls(setOf("https://b.ru/#x"))))
    }

    @Test fun keptPageIsFoundByWhatWasAsked() {
        val saved = SavedPages().with(page("a", "https://www.a.ru/").copy(from = "https://a.ru/")).with(page("b", "https://b.ru/#/one"))
        assertEquals(saved, SavedPages.fromJson(JSONObject(saved.toJson().toString())))
        assertEquals("https://www.a.ru/", saved.find("https://a.ru/")?.url)
        assertNull(saved.find("https://b.ru/#/two"))
        assertEquals(2, saved.with(page("c", "https://b.ru/#/one")).items.size)
    }

    @Test fun tabRemembersSavedPage() {
        val tabs = Tabs().plus(TabState("x", "https://a.ru/", "A")).saved("x", "p")
        assertEquals("p", Tabs.fromJson(tabs.toJson()).items[0].saved)
        assertNull(tabs.saved("x", null).items[0].saved)
    }

    @Test fun copyFindsItsFiles() {
        val folder = temp.root
        val writer = SavedCopy.Writer(SealedFolder(folder, key))
        fun put(text: String, vararg urls: String) = writer.File(urls.toList(), "text/plain", mapOf("H" to "1")).run { write(text.toByteArray()); done() }
        put("page", "https://a.ru/", "https://a.ru/index.html")
        put("one", "https://a.ru/i.png?v=1")
        put("two", "https://a.ru/s?q=1")
        put("three", "https://a.ru/s?q=2")
        assertFalse(writer.isNew("https://a.ru/"))
        writer.finish()
        val copy = SavedCopy.load(page("a", "https://a.ru/#x"), folder)
        fun text(url: String) = copy.find(url)?.let { e -> copy.open(e).use { it.readBytes() }.toString(Charsets.UTF_8) }
        assertEquals("page", text("https://a.ru/index.html#z"))
        assertEquals("page", copy.html())
        assertEquals("one", text("https://a.ru/i.png?v=2"))
        assertEquals("three", text("https://a.ru/s?q=2"))
        assertNull(text("https://a.ru/s?q=3"))
        assertNull(text("https://a.ru/none"))
        assertEquals(mapOf("H" to "1"), copy.find("https://a.ru/")?.headers)
    }

    @Test fun textsArePacked() {
        val writer = SavedCopy.Writer(SealedFolder(temp.root, key))
        val text = "#ad {display: none}\n".repeat(20_000)
        writer.File(listOf("https://a.ru/"), "text/html; charset=utf-8", emptyMap()).run { write(text.toByteArray()); done() }
        writer.finish()
        assertTrue(temp.root.resolve("1").length() < text.length / 20)
        val copy = SavedCopy.load(page("a", "https://a.ru/"), temp.root)
        assertEquals(text, copy.html())
        assertEquals(text.length.toLong(), copy.find("https://a.ru/")?.size)
    }

    @Test fun typesAndRanges() {
        assertEquals("text/html" to "utf-8", SavedCopy.typeOf("Text/HTML; charset=\"utf-8\""))
        assertEquals("application/octet-stream" to null, SavedCopy.typeOf(""))
        assertEquals(100L, SavedCopy.startOf("bytes=100-"))
        assertNull(SavedCopy.startOf("bytes=-5"))
        assertTrue(SavedCopy.startOf("bytes=0-1") == 0L)
    }

    /** The same file the PC keeps it in: sha1 of "https://bodaiot.github.io". */
    @Test fun bookmarkIconFile() {
        assertEquals("bookmark-icons/p_" + java.security.MessageDigest.getInstance("SHA-1").digest("https://a.ru/b".toByteArray()).joinToString("") { "%02x".format(it) } + ".png", BookmarkIcons.path("https://A.ru/b/#c"))
    }
}

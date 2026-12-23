package com.lokal.browser.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val files by lazy { FolderFiles(tmp.root) }

    @Test fun writesReadsAndReplaces() {
        files.write("a/b.json", "1".toByteArray())
        files.write("a/b.json", "2".toByteArray())
        assertEquals("2", String(files.read("a/b.json")!!))
        assertEquals(listOf("a/b.json"), files.list(""))
        assertEquals(listOf("a/b.json"), files.list("a"))
        files.delete("a/b.json")
        assertNull(files.read("a/b.json"))
    }

    @Test fun pathsStayInsideTheFolder() {
        for (bad in listOf("", "../x", "a/../../x", "/etc", "a//b", "a\\b", "c:x", "./a")) {
            assertFalse(bad, FolderFiles.isSafePath(bad))
            assertThrows(IllegalArgumentException::class.java) { files.write(bad, ByteArray(0)) }
        }
        assertTrue(FolderFiles.isSafePath("tab-icons/ya.ru.png"))
    }

    @Test fun brokenFileIsKeptAside() {
        files.write("s.json", "{oops".toByteArray())
        val o = JsonStore(files, "s.json", defaults = { JSONObject().put("a", 1) }, now = { 7 }).read()
        assertEquals(1, o.getInt("a"))
        assertEquals("{oops", String(files.read("s.json.broken-7")!!))
        assertNull(files.read("s.json"))
    }

    @Test fun newerFileIsNotOverwritten() {
        files.write("s.json", """{"Version":9,"a":5}""".toByteArray())
        assertFalse(JsonStore(files, "s.json", now = { 7 }).read().has("a"))
        assertTrue(String(files.read("s.json.broken-7")!!).contains("5"))
    }

    @Test fun olderFileIsMigrated() {
        files.write("s.json", """{"Version":1,"n":1}""".toByteArray())
        val store = JsonStore(files, "s.json", version = 3, migrate = { o, _ -> o.put("n", o.getInt("n") * 10) })
        assertEquals(100, store.read().getInt("n"))
        assertEquals(3, JSONObject(String(files.read("s.json")!!)).getInt("Version"))
    }

    @Test fun recentForgetsTheOneNotUsedForLongest() {
        val r = Recent<String>(2)
        assertEquals(null, r.touch("a"))
        assertEquals(null, r.touch("b"))
        assertEquals(null, r.touch("a"))
        assertEquals("b", r.touch("c"))
        assertEquals("a", r.touch("b"))
    }
}

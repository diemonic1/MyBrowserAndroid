package com.lokal.browser.ext

import org.junit.Assert.*
import org.junit.Test

class ExtStorageTest {
    private val saved = ArrayList<String>()
    private val s = ExtStorage { saved += it }

    @Test fun onlyRealChangesAreTold() {
        val first = s.set("local", mapOf("a" to "{\"x\":1,\"y\":2}", "b" to "1"))
        assertEquals("""{"a":{"newValue":{"x":1,"y":2}},"b":{"newValue":1}}""", ExtStorage.changesJson(first))
        assertTrue(s.set("local", mapOf("a" to "{\"y\":2.0,\"x\":1}")).isEmpty())
        assertEquals("""{"b":{"oldValue":1,"newValue":2}}""", ExtStorage.changesJson(s.set("local", mapOf("b" to "2"))))
        assertEquals("""{"b":{"oldValue":2}}""", ExtStorage.changesJson(s.remove("local", listOf("b", "none"))))
        assertEquals(setOf("a"), s.clear("local").keys)
        assertTrue(s.clear("local").isEmpty())
        assertEquals(List(4) { "local" }, saved)
    }

    @Test fun areasAreApartAndLimited() {
        s.set("session", mapOf("k" to "1"))
        assertTrue(saved.isEmpty())
        assertTrue(s.get("local", null).isEmpty())
        assertEquals(mapOf("k" to "1"), s.get("session", listOf("k", "z")))
        for (action in listOf<() -> Unit>(
            { s.set("managed", mapOf("a" to "1")) }, { s.get("other", null) }, { s.set("sync", mapOf("a" to "\"${"x".repeat(9000)}\"")) },
            { s.set("local", mapOf("a" to "\"${"x".repeat(10 * 1024 * 1024)}\"")) }, { s.set("sync", (0..512).associate { "$it" to "1" }) },
        )) assertThrows(ExtStorage.Failure::class.java) { action() }
        ExtStorage(unlimited = true).set("local", mapOf("a" to "\"${"x".repeat(10 * 1024 * 1024)}\""))
        s.wipe()
        assertTrue(s.get("session", null).isEmpty())
    }

    @Test fun fileKeepsTextsAsTheyWere() {
        val items = mapOf("a" to "{\"n\":12345678901234567890.10}", "ключ" to "\"\\ud83d\"")
        assertEquals(items, ExtStorage.fromJson(org.json.JSONObject(ExtStorage.toJson(items).toString())))
        assertEquals(mapOf("a" to "1"), ExtStorage.fromLevelDb(mapOf("a" to "1".toByteArray(), "b" to "{oops".toByteArray())))
    }
}

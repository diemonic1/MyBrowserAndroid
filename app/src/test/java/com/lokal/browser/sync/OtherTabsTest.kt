package com.lokal.browser.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OtherTabsTest {
    private val tab = SharedTab("a1", "https://ya.ru/", "Ya")
    private val known = OtherTabs(mapOf("pc" to DeviceTabs("PC", "v", listOf(tab, SharedTab(null, "https://old/", "")))))

    @Test fun onlySitesGoToTheCloud() {
        val text = OtherTabs.tabsText(listOf(tab, SharedTab("b", "about:blank", ""), SharedTab("bad id", "https://x/", "\"")))
        assertEquals("""[{"Id":"a1","Url":"https://ya.ru/","Title":"Ya"},{"Url":"https://x/","Title":"\""}]""", text)
        assertEquals("[]", OtherTabs.tabsText(emptyList()))
        assertEquals(listOf(tab, SharedTab(null, "https://x/", "\"")), OtherTabs.readTabs(text))
    }

    @Test fun foreignTextIsNotTrusted() {
        assertEquals(emptyList<SharedTab>(), OtherTabs.readTabs("{"))
        assertEquals(listOf(SharedTab(null, "https://ok/", "")), OtherTabs.readTabs("""[{"Id":"../x","Url":"https://ok/"},{"Url":"javascript:alert(1)"},{"Url":5},7]"""))
        assertEquals(emptyList<CloseRequest>(), OtherTabs.readRequests("""{"me":{"Id":"a"}}""", "me"))
        assertEquals(listOf(CloseRequest("a", "https://x/", 5)), OtherTabs.readRequests("""{"me":[{"Id":"a","Url":"https://x/","At":5},{"Id":"b"}],"other":[{"Id":"c","Url":"https://y/","At":5}]}""", "me"))
    }

    @Test fun askedToCloseIsHiddenAtOnce() {
        val asked = known.ask("pc", tab, 10)
        assertEquals(listOf<String?>(null), asked.shown().getValue("pc").tabs.map { it.id })
        assertEquals("""{"pc":[{"Id":"a1","Url":"https://ya.ru/","At":10}]}""", asked.requestsText())
        // Asked twice — one request; without an id it can't be asked at all.
        assertEquals(1, asked.ask("pc", tab, 20).requests.getValue("pc").size)
        assertSame(known, known.ask("pc", known.devices.getValue("pc").tabs[1], 10))
        assertEquals("{}", known.requestsText())
    }

    @Test fun aRequestLivesUntilTheTabIsGone() {
        val asked = known.ask("pc", tab, 10)
        val day = 24 * 3600_000L
        assertEquals(asked.requests, asked.received(asked.devices, emptySet(), emptyMap(), day).requests)
        assertEquals(asked, asked.received(emptyMap(), setOf("pc"), emptyMap(), 40 * day))
        assertEquals(0, asked.received(asked.devices, emptySet(), emptyMap(), 31 * day).requests.size)
        assertEquals(0, asked.received(mapOf("pc" to DeviceTabs("PC", "w", emptyList())), emptySet(), emptyMap(), day).requests.size)
        assertEquals(OtherTabs(), asked.received(emptyMap(), emptySet(), emptyMap(), day))
        // A device without tabs isn't offered.
        assertEquals(0, OtherTabs(mapOf("pc" to DeviceTabs("PC", "w", emptyList()))).shown().size)
    }

    @Test fun survivesTheFile() {
        val all = known.ask("pc", tab, 10).copy(answered = mapOf("x" to "v1"))
        assertEquals(all, OtherTabs.fromJson(JSONObject(all.toJson().toString())))
        assertEquals(OtherTabs(), OtherTabs.fromJson(JSONObject()))
    }
}

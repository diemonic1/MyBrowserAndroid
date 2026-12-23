package com.lokal.browser.web

import com.lokal.browser.data.TabState
import com.lokal.browser.data.Tabs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "version for PC" and the search by a photo: what can be checked without a phone. */
class PageMenuTest {
    @Test fun desktopUserAgent() = assertEquals(
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36",
        BrowserIdentity.desktopUserAgent("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Mobile Safari/537.36"),
    )

    @Test fun tabRemembersDesktop() {
        val tabs = Tabs().plus(TabState("a", "https://a.ru/", "A")).plus(TabState("b", "https://b.ru/", "B")).desktop("a", true)
        // Going on to another page doesn't lose the choice.
        val saved = Tabs.fromJson(JSONObject(tabs.update("a", "https://a.ru/2", "A2").toJson().toString()))
        assertEquals(TabState("a", "https://a.ru/2", "A2", desktop = true), saved.items[0])
        assertFalse(saved.items[1].desktop)
        assertFalse(saved.desktop("a", false).items[0].desktop)
        // The choice is this phone's own.
        assertFalse("Desktop" in tabs.forSync().toString())
    }

    @Test fun photoSize() {
        assertEquals(1600 to 1200, PhotoSearch.fit(4000, 3000))
        assertEquals(300 to 1600, PhotoSearch.fit(1500, 8000))
        assertEquals(800 to 600, PhotoSearch.fit(800, 600))
        assertEquals(1600 to 1, PhotoSearch.fit(50_000, 2))
    }

    @Test fun yandexResults() {
        assertTrue(PhotoSearch.isYandexResult("https://yandex.ru/images/search?cbir_id=1%2Fabc&rpt=imageview"))
        assertFalse(PhotoSearch.isYandexResult(PhotoSearch.YANDEX))
        assertFalse(PhotoSearch.isYandexResult("https://yandex.ru/showcaptcha?retpath=images"))
        assertFalse(PhotoSearch.isYandexResult("https://example.com/?rpt=imageview"))
    }
}

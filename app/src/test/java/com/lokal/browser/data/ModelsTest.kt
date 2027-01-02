package com.lokal.browser.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    private fun again(o: JSONObject) = JSONObject(o.toString())
    private fun book(vararg b: Bookmark, order: Map<String, List<String>> = emptyMap()) = Bookmarks(b.associateBy { it.id }, order)
    private fun ids(b: List<Bookmark>) = b.map { it.id }

    @Test fun bookmarkHasTheSyncFields() {
        val o = Bookmark("a", "Name", "https://ya.ru/").toJson()
        assertEquals(setOf("t", "u", "p"), o.keys().asSequence().toSet())
        assertEquals("", o.getString("p"))
        assertTrue(Bookmark.fromJson("f", JSONObject("""{"t":"Folder","p":""}""")).isFolder)
    }

    @Test fun bookmarksSurviveAFile() {
        val b = book(Bookmark("f", "Folder"), Bookmark("a", "A", "u:a", "f", "Chrome"), order = mapOf("" to listOf("f"), "x" to emptyList()))
        val r = Bookmarks.fromJson(again(b.toJson()))
        assertEquals(b.items, r.items)
        assertEquals(mapOf("" to listOf("f")), r.order)
    }

    @Test fun orderThenTheRestById() {
        val b = book(Bookmark("c", "", "u"), Bookmark("a", "", "u"), Bookmark("b", "", "u"), order = mapOf("" to listOf("c", "gone")))
        assertEquals(listOf("c", "a", "b"), ids(b.inFolder("")))
    }

    @Test fun lostParentGoesToTheBar() {
        val b = book(Bookmark("a", "", "u", "gone"), Bookmark("l", "", "u"), Bookmark("b", "", "u", "l"))
        assertEquals(listOf("a", "b", "l"), ids(b.inFolder("")))
    }

    @Test fun circleIsBrokenAtTheSmallestId() {
        val b = book(Bookmark("b", "", parent = "a"), Bookmark("a", "", parent = "b"), Bookmark("0", "", "u", "b"), Bookmark("s", "", parent = "s"))
        // "0" is looked at while the circle above it is still there: `ApplyBookmarks` of the PC puts it on the bar too.
        assertEquals(listOf("0", "a", "s"), ids(b.inFolder("")))
        assertEquals("a", b.folderOf("b"))
    }

    @Test fun historyIsNewestFirstAndLimited() {
        val items = (0 until History.MAX + 5).map { HistoryEntry("%05d".format(it), "u", "t", it.toLong()) }
        val r = History.fromJson(again(History.toJson(items)))
        assertEquals(History.MAX, r.size)
        assertEquals((History.MAX + 4).toLong(), r.first().time)
        assertEquals(setOf("u", "t", "d"), items[0].toJson().keys().asSequence().toSet())
        assertTrue(Regex("[0-9a-f]{16}").matches(HistoryEntry.newId()))
    }

    @Test fun tabs() {
        val t = Tabs(listOf(TabState("1", "https://ya.ru/", "Ya"), TabState("2", "about:blank", "")), "1")
        assertEquals(t, Tabs.fromJson(again(t.toJson())))
        assertNull(Tabs.fromJson(again(t.copy(activeId = "9").toJson())).activeId)
    }

    @Test fun profiles() {
        val crypto = ProfileCrypto("s", 600000, "w", "p")
        val list = listOf(ProfileInfo("default", "Основной"), ProfileInfo("abc", "Work", true, "2026-01-01T00:00:00Z", crypto))
        assertEquals(list, Profiles.fromJson(again(Profiles(list).toJson())).items)
        val coloured = list.map { it.copy(color = "#FF0000") }
        assertEquals(coloured, Profiles.fromJson(again(Profiles(coloured).toJson())).items)
        assertFalse("Color" in Profiles(list).toJson().toString())
        assertEquals(list, Profiles.fromJson(Profiles(list.map { it.copy(color = "red") }).toJson()).items)
        assertEquals("default", Profiles.fromJson(JSONObject()).items.single().id)
        // The default profile can't have a password, an id can't be a path.
        assertFalse(Profiles.fromJson(Profiles(listOf(list[0].copy(crypto = crypto))).toJson()).items.single().hasPassword)
        assertEquals(1, Profiles.fromJson(Profiles(listOf(ProfileInfo("../x", ""))).toJson()).items.size)
        assertEquals(setOf("n", "b", "c"), list[1].toSync().keys().asSequence().toSet())
    }

    @Test fun settings() {
        val s = Settings(SearchEngine.Yandex, SearchEngine.Google, false, false, 3, "background-1.webp", weatherOn = true, weatherCity = City("Kazan", "Russia", 55.79, 49.12), weatherFahrenheit = true, weatherColored = false, weatherSize = 85, weatherSite = WeatherSite.Other, weatherSiteUrl = "a.ru", clearHistoryPeriod = HistoryPeriod.Week, checkUpdates = false, ecoMode = true, darkPages = true)
        assertEquals(s, Settings.fromJson(again(s.toJson())))
        assertEquals(Settings(), Settings.fromJson(JSONObject("""{"SearchEngine":"Bing"}""")))
        assertNull(Settings.fromJson(JSONObject()).errorReports)
        assertEquals(false, Settings().weatherOn)
        assertEquals(150, Settings.fromJson(JSONObject("""{"WeatherSize":900}""")).weatherSize)
        assertNull(Settings.fromJson(JSONObject("""{"WeatherCity":{"Name":"x","Latitude":99}}""")).weatherCity)
    }

    @Test fun home() {
        assertEquals(4, Settings.fromJson(JSONObject("""{"HomeColumns":9,"HomeBackground":"../x"}""")).homeColumns)
        assertNull(Settings.fromJson(JSONObject("""{"HomeBackground":"../x"}""")).homeBackground)
        val b = listOf(HomeButton("1", "https://ya.ru", "Ya"), HomeButton("2", "https://a.ru", ""))
        assertEquals(b, Home.fromJson(again(Home.toJson(b + b))))
        assertEquals(listOf(2, 3, 1), listOf(1, 2, 3).moved(0, 2))
        assertEquals(listOf(3, 1, 2), listOf(1, 2, 3).moved(2, 0))
        assertEquals(listOf(1), listOf(1).moved(0, 5))
    }

    @Test fun deletedAndLastProfiles() {
        val locked = ProfileInfo("b", "B", crypto = ProfileCrypto("s", 1, "w", "p"))
        val all = Profiles(listOf(ProfileInfo("default", "A"), locked, ProfileInfo("c", "C")), last = "c")
        assertEquals("c", all.first.id)
        // One with a password never opens by itself.
        assertEquals("default", all.copy(last = "b").first.id)
        assertEquals("default", all.without("c").first.id)
        assertEquals(setOf("c"), Profiles.fromJson(again(all.without("c").toJson())).deleted)
        assertEquals(all, all.without("default"))
        // The user's own profile can't get on the list of the deleted, whatever the file says.
        val o = all.toJson().put("Deleted", org.json.JSONArray(listOf("default", "../x", "d")))
        assertEquals(setOf("d"), Profiles.fromJson(o).deleted)
    }

    /** What the weather opens is chosen once, where the app has never been; whoever has it already keeps what they had. */
    @Test fun aNewPhoneBeginsWithItsOwnWeatherSite() {
        assertEquals(Settings(), Settings.first("ru"))
        for (language in listOf("en", "de", "xx")) assertEquals(WeatherSite.WeatherCom, Settings.first(language).weatherSite)
        assertNull(Settings.first("en").weatherCity)
        assertEquals(WeatherSite.Yandex, Settings.fromJson(JSONObject()).weatherSite)
        val folder = java.nio.file.Files.createTempDirectory("mb").toFile()
        try {
            val texts = com.lokal.browser.l10n.MadeUpTexts(mapOf("ru" to "{}", "en" to "{}"))
            var phone = "en-US"
            fun start() { com.lokal.browser.l10n.L.start(texts, { listOf(phone) }) {}; AppData.init(folder) }
            start()
            assertEquals(WeatherSite.WeatherCom, AppData.settings.weatherSite)
            phone = "ru-RU"
            start()
            assertEquals("another language later changes nothing", WeatherSite.WeatherCom, AppData.settings.weatherSite)
            folder.deleteRecursively()
            start()
            assertEquals(WeatherSite.Yandex, AppData.settings.weatherSite)
            phone = "en-US"
            start()
            assertEquals(WeatherSite.Yandex, AppData.settings.weatherSite)
        } finally {
            folder.deleteRecursively()
            com.lokal.browser.l10n.L.start(com.lokal.browser.l10n.MadeUpTexts(emptyMap()), { emptyList() }) {}
        }
    }
}

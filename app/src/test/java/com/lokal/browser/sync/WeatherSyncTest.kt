package com.lokal.browser.sync

import com.lokal.browser.data.City
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.Settings
import com.lokal.browser.data.WeatherSite
import com.lokal.browser.l10n.Russian
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Settings of the weather travel between phones, through the PC too, which has none of them (SYNC.md, 5.1). */
class WeatherSyncTest {
    @get:Rule val russian = Russian()
    private val cloud = TestCloud()
    private val clock = TestDevice.Clock()
    private fun phone(id: String, own: Settings = Settings()) = TestDevice(cloud, id, pc = false, clock).also { it.own = own }
    private fun pc(id: String = "ppp") = TestDevice(cloud, id, pc = true, clock)
    private fun settle(vararg devices: TestDevice) = repeat(3) { devices.forEach { it.sync(force = true) } }

    private val kazan = City("Kazan", "Tatarstan, Russia", 55.78874, 49.12214)
    private val oslo = City("Oslo", "Norway", 59.0, 10.75)
    private val full = Settings(
        weatherOn = true, weatherCity = kazan, weatherFahrenheit = true, weatherColored = false, weatherSize = 135,
        weatherSite = WeatherSite.Other, weatherSiteUrl = "my.site/\"a\"?x=1&y=2",
    )
    private val keys = listOf("On", "City", "Fahrenheit", "Colored", "Size", "Site", "SiteUrl").map { "ui/Weather$it" }

    private fun records(d: TestDevice) = keys.associateWith { d.published("c", it) }

    private fun assertQuiet(vararg devices: TestDevice) {
        val before = devices.map { it.writes() }
        cloud.written.clear()
        for (d in devices) repeat(2) { d.sync(force = true) }
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(before, devices.map { it.writes() })
    }

    // ───────────────────────────── values ─────────────────────────────

    private fun capture(s: Settings) = CommonRecords.capture(s, Profiles(emptyList())).filterKeys { it.startsWith("ui/Weather") }

    @Test fun everySettingGoesThereAndBack() {
        assertEquals(keys.toSet(), capture(full).keys)
        assertTrue(keys.all(CommonRecords::supports))
        assertEquals(full, CommonRecords.apply(Settings(), capture(full)))
        for (site in WeatherSite.entries) full.copy(weatherSite = site).let { assertEquals(it, CommonRecords.apply(Settings(), capture(it))) }
        // Written to the file and read again it is still no edit.
        val again = capture(Settings.fromJson(JSONObject(full.toJson().toString())))
        for ((key, value) in capture(full)) assertTrue(key, JsonText.same(value, again[key]))
    }

    @Test fun noCityIsNoRecordAndADeletedOneClearsIt() {
        assertEquals(keys.toSet() - "ui/WeatherCity", capture(full.copy(weatherCity = null)).keys)
        assertEquals(full.copy(weatherCity = null), CommonRecords.apply(full, mapOf("ui/WeatherCity" to null)))
        assertEquals("all deleted — as at first", Settings(), CommonRecords.apply(full, keys.associateWith { null }))
    }

    @Test fun whatMakesNoSenseChangesNothing() {
        val bad = mapOf(
            "ui/WeatherOn" to listOf("\"true\"", "1", "null", "{}"),
            "ui/WeatherFahrenheit" to listOf("\"no\"", "0"),
            "ui/WeatherColored" to listOf("[]", "5"),
            "ui/WeatherSize" to listOf("49", "151", "-100", "0", "100.5", "4294967396", "1e999999999", "\"100\"", "true", "null"),
            "ui/WeatherSite" to listOf("\"Nobody\"", "\"yandex\"", "2", "null"),
            "ui/WeatherSiteUrl" to listOf("5", "{}", "null"),
            "ui/WeatherCity" to listOf(
                "\"Kazan\"", "5", "null", "[]", "{}", """{"Name":"x"}""", """{"Name":"","Latitude":1,"Longitude":1}""", """{"Latitude":1,"Longitude":1}""",
                """{"Name":"x","Latitude":90.1,"Longitude":0}""", """{"Name":"x","Latitude":0,"Longitude":-180.5}""", """{"Name":"x","Latitude":"north","Longitude":0}""", """{"Name":"x","Latitude":null,"Longitude":0}""",
            ),
        )
        for ((key, values) in bad) for (v in values) assertEquals("$key $v", full, CommonRecords.apply(full, mapOf(key to v)))
        for (size in listOf(50, 150)) assertEquals(size, CommonRecords.apply(full, mapOf("ui/WeatherSize" to "$size.0")).weatherSize)
    }

    // ───────────────────────────── devices ─────────────────────────────

    @Test fun aNewPhoneGetsTheWeather() {
        val a = phone("aaa", full)
        a.sync()
        // Its id is the greater one, and it began not in Russian.
        val b = phone("zzz", Settings.first("en"))
        settle(b, a)
        assertEquals(full, b.own)
        assertEquals(full, a.own)
        assertQuiet(a, b)
        a.restart(); b.restart()
        assertQuiet(a, b)
    }

    @Test fun aNewPhoneTakesWhatWasSentWithoutATimeToo() {
        // This phone itself joined a cloud with data, so its records are of the time 0, as those of the next one would be.
        val pc = pc("mmm")
        pc.link("x"); pc.sync()
        val a = phone("aaa", full)
        settle(a, pc)
        assertEquals(0L, a.published("c", "ui/WeatherOn")!!.time)
        val b = phone("zzz", Settings(weatherOn = true, weatherCity = oslo, weatherSize = 60))
        settle(b, a, pc)
        assertEquals(full, b.own)
        assertEquals(full, a.own)
        assertQuiet(a, b, pc)
    }

    @Test fun weatherNobodyHasSetUpIsNotSent() {
        for (first in listOf(Settings(), Settings.first("en"))) {
            val a = phone("a" + first.weatherSite.name.lowercase(), first)
            a.sync()
            assertTrue(records(a).values.all { it == null })
            assertQuiet(a)
        }
        val a = phone("aaa"); val b = phone("bbb", full)
        settle(a, b)
        assertEquals(full, a.own)
        assertEquals(full, b.own)
    }

    @Test fun everyEditTravels() {
        val a = phone("aaa", full); val b = phone("bbb")
        settle(a, b)
        val edits = listOf<(Settings) -> Settings>(
            { it.copy(weatherOn = false) }, { it.copy(weatherCity = oslo) }, { it.copy(weatherFahrenheit = false) }, { it.copy(weatherColored = true) },
            { it.copy(weatherSize = 50) }, { it.copy(weatherSiteUrl = "") }, { it.copy(weatherSite = WeatherSite.Gismeteo) }, { it.copy(weatherSize = 100) }, { it.copy(weatherSite = WeatherSite.Yandex) },
            // Everything is as at first again, yet this has been chosen.
            { it.copy(weatherCity = null) }, { it.copy(weatherOn = true) }, { it.copy(weatherCity = kazan) },
        )
        for ((i, edit) in edits.withIndex()) {
            val (from, to) = if (i % 2 == 0) b to a else a to b
            from.own = edit(from.own)
            settle(from, to)
            assertEquals("edit $i", from.own, to.own)
            assertQuiet(a, b)
        }
        assertEquals(kazan, a.own.weatherCity)
    }

    @Test fun differentSettingsChangedOnBothAreBothKept() {
        val a = phone("aaa", full); val b = phone("bbb")
        settle(a, b)
        a.own = a.own.copy(weatherSize = 80)
        b.own = b.own.copy(weatherCity = null, weatherColored = true)
        settle(a, b)
        assertEquals(full.copy(weatherSize = 80, weatherCity = null, weatherColored = true), a.own)
        assertEquals(a.own, b.own)
        assertQuiet(a, b)
    }

    @Test fun aValueFromTheFutureStaysInTheCloud() {
        val a = phone("aaa", full); val b = phone("bbb")
        settle(a, b)
        // As a later version would have written them; this one only passes them on.
        a.knowsWeather = false
        val state = SyncState.fromJson(String(a.stateFiles.read(SyncEngine.COMMON)!!))
        for ((key, value) in listOf("ui/WeatherSize" to "900", "ui/WeatherSite" to "\"Meteoblue\"", "ui/WeatherCity" to """{"Name":"x","Latitude":99,"Longitude":0}"""))
            state.items.getValue(key).change(value, clock.now, "aaa")
        for ((key, it) in state.items) if (key in keys) { it.hasLocal = true; it.local = null; it.pending = true }
        a.stateFiles.write(SyncEngine.COMMON, state.toJson().toByteArray())
        a.restart()
        settle(a, b)
        assertEquals(full, b.own)
        assertEquals("900", b.published("c", "ui/WeatherSize")!!.value)
        assertEquals("\"Meteoblue\"", b.published("c", "ui/WeatherSite")!!.value)
        assertQuiet(b)
        b.own = b.own.copy(weatherSize = 70)
        settle(b)
        assertEquals("70", b.published("c", "ui/WeatherSize")!!.value)
    }

    // ───────────────────────────── the update of a connected phone ─────────────────────────────

    private fun update(d: TestDevice) { d.knowsWeather = true; d.restart() }

    @Test fun anUpdatedPhoneSendsWhatTheCloudHasNot() {
        val pc = pc()
        val a = phone("aaa", full).apply { knowsWeather = false }
        settle(a, pc)
        assertTrue(records(a).values.all { it == null })
        update(a)
        settle(a, pc)
        assertEquals(full, a.own)
        assertTrue(records(a).values.all { it!!.value != null && it.device == "aaa" })
        assertQuiet(a, pc)
        val b = phone("bbb")
        settle(b, a, pc)
        assertEquals(full, b.own)
    }

    @Test fun anUpdatedPhoneTakesWhatWaitedForIt() {
        val old = phone("old", Settings(weatherOn = true, weatherCity = oslo, weatherSize = 60)).apply { knowsWeather = false }
        old.sync()
        val a = phone("aaa", full)
        settle(a, old)
        assertEquals("not touched before the update", oslo, old.own.weatherCity)
        update(old)
        settle(old, a)
        assertEquals(full, old.own)
        assertEquals(full, a.own)
        assertQuiet(a, old)
    }

    @Test fun whatCameInTheVeryPassAfterTheUpdateWinsToo() {
        // The greater id and a later clock: by the times alone it would win.
        val old = phone("zzz", Settings(weatherOn = true, weatherCity = oslo, weatherSize = 60)).apply { knowsWeather = false }
        old.sync()
        phone("aaa", full.copy(weatherCity = null)).sync()
        update(old)
        old.sync(force = true)
        // The cloud has no city: the one from here is sent.
        assertEquals(full.copy(weatherCity = oslo), old.own)
        assertQuiet(old)
        val a = phone("bbb")
        settle(a, old)
        assertEquals(old.own, a.own)
    }

    // ───────────────────────────── through others ─────────────────────────────

    @Test fun thePcAndAnOlderPhoneOnlyPassThemOn() {
        val a = phone("aaa", full); val pc = pc(); val old = phone("old").apply { knowsWeather = false }
        settle(a, pc, old)
        pc.link("y"); pc.settings["ui/AccentColor"] = "\"#112233\""; old.link("z")
        settle(pc, old, a)
        assertEquals(full, a.own)
        assertTrue(pc.settings.keys.none { "Weather" in it })
        assertEquals(Settings(), old.own)
        for (d in listOf(pc, old)) for ((key, r) in records(d)) assertTrue(key, JsonText.same(a.published("c", key)!!.value, r!!.value))
        assertQuiet(a, pc, old)
        // The phone is gone together with its folder: a new one gets them from the PC.
        cloud.files.keys.filter { "/aaa/" in it || "/old/" in it }.forEach(cloud.files::remove)
        val new = phone("nnn")
        settle(new, pc)
        assertEquals(full, new.own)
        // A cleared city goes through the PC as well.
        new.own = new.own.copy(weatherCity = null)
        settle(new, pc)
        assertNull(records(pc).getValue("ui/WeatherCity")!!.value)
        assertNotNull(records(pc).getValue("ui/WeatherOn")!!.value)
        val last = phone("qqq")
        cloud.files.keys.filter { "/nnn/" in it }.forEach(cloud.files::remove)
        settle(last, pc)
        assertEquals(full.copy(weatherCity = null), last.own)
    }

    @Test fun aCrashBeforeTheDataAreWrittenLosesNothing() {
        phone("aaa", full).sync()
        val b = phone("bbb")
        b.failFlush = true
        runCatching { b.sync(force = true) }
        b.failFlush = false
        b.crash()
        settle(b)
        assertEquals(full, b.own)
        assertQuiet(b)
    }
}

package com.lokal.browser.sync

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.DelayedSave
import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.Session
import com.lokal.browser.data.Settings
import com.lokal.browser.l10n.Russian
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executors

/** What connects the sync to the app and doesn't need Android: settings and profiles as records, the rhythm, the connection, failures of the disk. */
class SyncAppTest {
    @get:Rule val russian = Russian()
    // ───────────────────────────── settings and profiles ─────────────────────────────

    private val default = Profiles.fromJson(JSONObject())
    private fun crypto(public: String, salt: String = "s") = ProfileCrypto(salt, 1, "w", public)

    @Test fun onlySettingsOfTheSameMeaningAreShared() {
        val keys = CommonRecords.capture(Settings(errorReports = true, homeColumns = 3), default).keys
        assertEquals(setOf("ui/SearchEngine", "ui/ImageSearchEngine", "ui/SuggestBookmarks", "ui/WeatherOn", "ui/WeatherFahrenheit", "ui/WeatherColored", "ui/WeatherSize", "ui/WeatherSite", "ui/WeatherSiteUrl", "profile/default"), keys)
        assertTrue(keys.all(CommonRecords::supports))
        for (key in listOf("ui/AccentColor", "ui/ErrorReports", "ui/HomeColumns", "site/x", "sites", "pins", "exh/x", "f/icons/x.png", "f/tablo/settings.json", "anything"))
            assertFalse(key, CommonRecords.supports(key))
        assertTrue(CommonRecords.supports("ext/x"))
    }

    @Test fun settingsComeAndUnknownValuesChangeNothing() {
        val s = Settings(searchEngine = SearchEngine.Yandex, imageSearchEngine = SearchEngine.Google, homeColumns = 2)
        assertEquals(s.copy(searchEngine = SearchEngine.Google), CommonRecords.apply(s, mapOf("ui/SearchEngine" to "\"Google\"")))
        assertEquals(s, CommonRecords.apply(s, mapOf("ui/SearchEngine" to "\"DuckDuckGo\"", "ui/ImageSearchEngine" to "5")))
        assertEquals(s.copy(imageSearchEngine = SearchEngine.Yandex), CommonRecords.apply(s, mapOf("ui/ImageSearchEngine" to null)))
        val off = CommonRecords.apply(s, mapOf("ui/SuggestBookmarks" to "false"))
        assertEquals(s.copy(suggestBookmarks = false), off)
        assertEquals("false", CommonRecords.capture(off, default)["ui/SuggestBookmarks"])
        assertEquals(off, CommonRecords.apply(off, mapOf("ui/SuggestBookmarks" to "\"yes\"")))
        assertEquals(s, CommonRecords.apply(off, mapOf("ui/SuggestBookmarks" to null)))
    }

    @Test fun profilesComeWithTheirPasswords() {
        val key = crypto("pub").toJson().toString()
        val new = CommonRecords.apply(default, mapOf("profile/work" to """{"n":"Work","b":true,"c":"2026-01-02T03:04:05.1234567Z"}""", "pcrypto/work" to key, "profile/../x" to """{"n":"Bad"}"""))
        assertEquals(listOf("default", "work"), new.items.map { it.id })
        assertEquals(ProfileInfo("work", "Work", true, "2026-01-02T03:04:05.1234567Z", crypto("pub")), new.of("work"))
        // What has been applied looks the same as in the cloud: the next pass finds no edit.
        val back = CommonRecords.capture(Settings(), new)
        assertTrue(JsonText.same("""{"n":"Work","b":true,"c":"2026-01-02T03:04:05.1234567Z"}""", back["profile/work"]))
        assertTrue(JsonText.same(key, back["pcrypto/work"]))
    }

    @Test fun anotherPasswordIsTakenOnlyWithTheSameKeys() {
        val all = default.copy(items = default.items + ProfileInfo("a", "A", crypto = crypto("one")) + ProfileInfo("b", "B"))
        fun apply(id: String, c: ProfileCrypto?) = CommonRecords.apply(all, mapOf("pcrypto/$id" to c?.toJson()?.toString())).of(id)!!.crypto
        assertEquals(crypto("one", "new"), apply("a", crypto("one", "new")))
        assertEquals(crypto("one"), apply("a", crypto("two")))
        assertEquals(crypto("one"), apply("a", null))
        assertNull(apply("b", crypto("two")))
        assertNull(apply("default", crypto("two")))
    }

    @Test fun aProfileDeletedElsewhereStaysUntilTheUserDecides() {
        val all = default.copy(items = default.items + ProfileInfo("a", "A"))
        assertEquals(all, CommonRecords.apply(all, mapOf("profile/a" to null, "profile/default" to null)))
    }

    @Test fun aProfileDeletedHereDoesNotComeBackBeforeARestart() {
        val all = default.copy(deleted = setOf("a"))
        val changes = mapOf<String, String?>("profile/a" to """{"n":"A","b":false,"c":"2026-01-01T00:00:00Z"}""")
        assertEquals(all, CommonRecords.apply(all, changes))
        assertTrue(CommonRecords.waits(all, "profile/a") && CommonRecords.waits(all, "avatar/a"))
        assertNotNull(CommonRecords.apply(all.copy(deleted = emptySet()), changes).of("a"))
    }

    // ───────────────────────────── when ─────────────────────────────

    @Test fun answersAreLookedForOftenButNotForLong() {
        val r = SyncRhythm()
        r.watch(0)
        r.started(0)
        assertEquals(SyncRhythm.WATCH, r.next)
        r.failed(1_000)
        assertEquals(61_000L, r.next)
        r.started(SyncRhythm.WATCH_FOR)
        assertEquals(SyncRhythm.WATCH_FOR + SyncRhythm.EVERY, r.next)
        r.watch(0)
        r.stopWatching()
        r.started(0)
        assertEquals(SyncRhythm.EVERY, r.next)
    }

    @Test fun savingPowerItAsksSeldomButSendsAtOnce() {
        var eco = true
        val r = SyncRhythm { eco }
        r.ecoEnded(0)
        assertEquals("nothing is planned yet", Long.MAX_VALUE, r.next)
        r.started(0)
        assertEquals(SyncRhythm.EVERY_ECO, r.next)
        r.edited(10_000)
        assertEquals(10_000 + SyncRhythm.AFTER_EDIT, r.next)
        r.started(20_000)
        eco = false
        r.ecoEnded(30_000)
        assertEquals(30_000 + SyncRhythm.EVERY, r.next)
        r.started(40_000); r.failed(40_000)
        r.ecoEnded(40_001)
        assertEquals("the pause after a failure stays", 100_000, r.next)
    }

    @Test fun rhythm() {
        val r = SyncRhythm()
        assertEquals(Long.MAX_VALUE, r.next)
        r.opened(0)
        assertEquals(1_000, r.next)
        r.started(1_000); r.succeeded(2_000)
        assertEquals(61_000, r.next)
        r.edited(10_000); r.edited(12_000)
        assertEquals("one edit after another don't put it off", 15_000, r.next)
        r.edited(14_999)
        assertEquals(15_000, r.next)
    }

    @Test fun afterFailuresItGoesMoreAndMoreSeldom() {
        val r = SyncRhythm()
        val pauses = (1..7).map { r.started(0); r.failed(0); r.next / 1000 }
        assertEquals(listOf(60L, 120, 240, 480, 600, 600, 600), pauses)
        r.edited(0)
        assertEquals("an edit doesn't hurry it", 600_000, r.next)
        r.opened(5)
        assertEquals(1_005, r.next)
        r.started(5); r.failed(5)
        assertEquals("the count began anew", 60_005, r.next)
    }

    @Test fun comingBackEveryFewSecondsDoesNotAskTheCloudEachTime() {
        val r = SyncRhythm()
        r.opened(0); r.started(1_000); r.succeeded(1_500)
        r.opened(5_000)
        assertEquals(31_500, r.next)
        r.opened(6_000, edited = true)
        assertEquals(7_000, r.next)
        r.opened(100_000)
        assertEquals(101_000, r.next)
    }

    // ───────────────────────────── the connection ─────────────────────────────

    /** "Encrypts" with a name of the phone. */
    private class Box(private val phone: String) : SecretBox {
        override fun seal(text: String) = "$phone:${text.reversed()}"
        override fun open(sealed: String) = if (sealed.startsWith("$phone:")) sealed.drop(phone.length + 1).reversed() else null
    }

    @Test fun nothingSecretLiesOpen() {
        val box = Box("a")
        val s = SyncSettings.load(JSONObject(), box, "Phone").copy(bucket = "b", keyId = "k", secret = box.seal("hidden-value"), password = box.seal("open-sesame"), enabled = true)
        val text = s.toJson().toString()
        assertFalse("hidden-value" in text || "open-sesame" in text)
        val back = SyncSettings.load(JSONObject(text), box, "Another name")
        assertEquals(s, back)
        assertNull(back.connection(box, false).problem())
        assertFalse("hidden-value" in back.connection(box, false).toString())
    }

    @Test fun aNewPhoneOffersTheTrialFolderAndIsOff() {
        val s = SyncSettings.load(JSONObject(), Box("a"), "Phone")
        assertEquals("mybrowser-test", s.folder)
        assertTrue(s.isTestFolder && !s.enabled && s.deviceId.matches(Regex("[0-9a-f]{12}")))
        assertFalse(s.copy(folder = "mybrowser").isTestFolder)
        assertTrue(s.copy(folder = " mybrowser-test/ ").isTestFolder)
    }

    @Test fun dataCopiedToAnotherPhoneMakeAnotherDevice() {
        val box = Box("a")
        val s = SyncSettings.load(JSONObject(), box, "Phone").copy(bucket = "b", secret = box.seal("x"), password = box.seal("y"), enabled = true)
        val other = SyncSettings.load(s.toJson(), Box("b"), "Second")
        assertNotEquals(s.deviceId, other.deviceId)
        assertEquals(SyncSettings(bucket = "b", deviceId = other.deviceId, deviceName = "Second", deviceCheck = other.deviceCheck), other)
    }

    private fun connection(endpoint: String, local: Boolean) = SyncConnection(endpoint, "r", "", "b", "f", "k", "s", "12345678", local)

    @Test fun openHttpIsOnlyForTheComputerAtHandAndOnlyInADebugBuild() {
        assertNull(connection("https://s3.cloud.ru", false).problem())
        for (bad in listOf("http://s3.cloud.ru", "http://127.0.0.1.evil.ru", "http://192.168.0.5:9000", "http://localhost@evil.ru", "ftp://127.0.0.1", "s3.cloud.ru", "https://")) {
            assertNotNull(bad, connection(bad, true).problem())
            assertThrows(SyncException::class.java) { connection(bad, true).store() }
        }
        for (good in listOf("http://127.0.0.1:9000", "http://localhost:9000")) {
            assertNull(connection(good, true).problem())
            assertNotNull(connection(good, false).problem())
            assertThrows(SyncException::class.java) { connection(good, false).store() }
        }
    }

    @Test fun thePlaceIsTheCloudAndNotTheKeys() {
        fun place(e: String = "https://s3/", b: String = "b", f: String = "f", k: String = "k", p: String = "12345678") = SyncConnection(e, "r", "", b, f, k, "s", p).place
        assertEquals(place(), place(e = "https://S3", f = "/f/", k = "other", p = "87654321"))
        assertEquals(4, setOf(place(), place(b = "c"), place(f = "g"), place(e = "https://s4")).size)
    }

    @Test fun sizeInWords() {
        val text = SyncTexts.size(mapOf("t/devices/a/manifest" to 500L, "t/devices/a/p-default" to 3000L, "t/devices/a/h-default" to 2_000_000L, "t/devices/a/k-1" to 10_240L, "t/devices/a/b-c" to 100L), listOf("Secret"))
        assertEquals("Всего 1,9 МБ: настройки, профили, закладки и вкладки — 3 КБ, история — 1,9 МБ, значки — 10 КБ. Без закрытых профилей с паролем: «Secret» — они добавятся, когда вы их откроете.", text)
    }

    // ───────────────────────────── the disk ─────────────────────────────

    private class Full : ProfileFiles {
        val inner = MemFiles()
        var full = false
        override fun read(path: String) = inner.read(path)
        override fun write(path: String, data: ByteArray) { if (full) throw IOException("No room"); inner.write(path, data) }
        override fun delete(path: String) = inner.delete(path)
        override fun list(prefix: String) = inner.list(prefix)
    }

    /** The write by the timer fails where nobody sees it; the next one must not think that all is written. */
    @Test fun whatCouldNotBeWrittenIsNotForgotten() {
        val files = Full()
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val save = DelayedSave(JsonStore(files, "s.json"), 100_000, executor)
            save.put { JSONObject().put("n", 1) }
            files.full = true
            repeat(2) { assertThrows(IOException::class.java) { save.flush() } }
            files.full = false
            save.flush()
            assertEquals(1, JsonStore(files, "s.json").read().getInt("n"))
            save.put { JSONObject().put("n", 2) }
            files.full = true
            assertThrows(IOException::class.java) { save.flush() }
            save.put { JSONObject().put("n", 3) }
            files.full = false
            save.flush()
            assertEquals("the newer one", 3, JsonStore(files, "s.json").read().getInt("n"))
        } finally {
            executor.shutdownNow()
        }
    }

    /** An empty list instead of a broken file would look like everything deleted, and the deletion would go to the other devices. */
    @Test fun aBrokenFileOfBookmarksDeletesNothingElsewhere() {
        val cloud = TestCloud()
        val clock = TestDevice.Clock()
        val a = TestDevice(cloud, "aaa", pc = true, clock)
        val b = TestDevice(cloud, "bbb", clock = clock)
        for (i in 1..5) a.link("b$i")
        repeat(2) { a.sync(true); b.sync(true) }
        val files = b.files.getValue(ProfileInfo.DEFAULT_ID)
        files.write(Bookmarks.FILE, "{broken".toByteArray())
        val read = Bookmarks.fromJson(Session.bookmarksStore(files).read())
        assertEquals(emptyMap<String, Bookmark>(), read.items)
        b.edit { read }
        b.restart()
        repeat(2) { b.sync(true); a.sync(true) }
        assertEquals("b1 b2 b3 b4 b5", a.tree())
        assertEquals(a.tree(), b.tree())
    }

    @Test fun colourOfTheSync() {
        fun of(on: Boolean = true, user: Boolean = false, failed: Boolean = false, edited: Boolean = false) = SyncPhase.of(on, user, failed, edited)
        assertEquals(SyncPhase.Off, of(on = false, failed = true))
        assertEquals(SyncPhase.Synced, of())
        assertEquals(SyncPhase.Edited, of(edited = true))
        assertEquals(SyncPhase.Error, of(failed = true, edited = true))
        assertEquals(SyncPhase.Working, of(user = true, failed = true))
    }
}

package com.lokal.browser.sync

import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.l10n.Russian
import com.lokal.browser.profiles.ProfileVault
import com.lokal.browser.profiles.ProfileVaultTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CancellationException
import kotlin.random.Random

/** Two devices and one cloud in memory: the checks of SYNC.md, 10, each under its own name, then what else can go wrong. */
class SyncDevicesTest {
    @get:Rule val russian = Russian()
    private val cloud = TestCloud()
    private val clock = TestDevice.Clock()
    private fun pc(id: String = "aaa") = TestDevice(cloud, id, pc = true, clock)
    private fun phone(id: String = "bbb", key: ByteArray = TestDevice.KEY) = TestDevice(cloud, id, pc = false, clock, key)

    /** Until everyone knows everything. */
    private fun settle(vararg devices: TestDevice) = repeat(3) { devices.forEach { it.sync(force = true) } }

    private fun assertQuiet(vararg devices: TestDevice) {
        val before = devices.map { it.writes() }
        cloud.written.clear()
        for (d in devices) repeat(2) { d.sync(force = true) }
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(before, devices.map { it.writes() })
    }

    private fun assertSameTrees(a: TestDevice, b: TestDevice) = assertEquals(a.tree(), b.tree())

    // ───────────────────────────── SYNC.md, 10 ─────────────────────────────

    @Test fun repeatedPassWritesNothingAlsoAfterRestart() {
        val a = pc()
        val b = phone()
        a.folder("f"); a.link("x", parent = "f"); a.site("s", "Mail", "https://mail/"); a.settings["ui/SearchEngine"] = "\"Google\""
        a.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        a.setHistory(listOf(HistoryEntry("h", "https://x/", "X", 5)))
        settle(a, b)
        assertEquals("f(x)", b.tree())
        assertQuiet(a, b)
        a.restart(); b.restart()
        assertQuiet(a, b)
    }

    @Test fun secondDeviceWithSimilarDataGetsNoTwinsAndTakesSettingsFromTheCloud() {
        val a = pc()
        val b = pc("bbb")
        for (d in listOf(a, b)) {
            d.folder("f${d.id}", "Work"); d.link("x${d.id}", "xray", "f${d.id}"); d.link("y${d.id}", "yankee")
            d.site("s${d.id}", "Mail", if (d === a) "https://Mail.ru/" else "https://mail.ru")
            d.settings["ui/SearchEngine"] = if (d === a) "\"Yandex\"" else "\"Google\""
        }
        b.link("own", "own")
        a.sync()
        clock.now += 100_000 // the second one is connected later and still doesn't win
        settle(b, a)
        assertEquals("Work(xray) yankee own", b.tree())
        assertSameTrees(a, b)
        assertEquals(setOf("faaa", "xaaa", "yaaa", "own"), b.bookmarks().items.keys)
        assertEquals(setOf("saaa"), b.sites().keys)
        assertEquals(a.sites(), b.sites())
        assertEquals("\"Yandex\"", b.settings["ui/SearchEngine"])
        assertEquals("\"Yandex\"", a.settings["ui/SearchEngine"])
        assertEquals(0L, b.published("p-default", "bm/own")!!.time)
        assertQuiet(a, b)
    }

    @Test fun phoneWithSimilarBookmarksGetsNoTwins() {
        val a = pc()
        val b = phone()
        for (d in listOf(a, b)) { d.folder("f${d.id}", "Work"); d.link("x${d.id}", "xray", "f${d.id}") }
        settle(a, b)
        assertEquals("Work(xray)", b.tree())
        assertEquals(a.bookmarks().items, b.bookmarks().items)
        assertQuiet(a, b)
    }

    @Test fun renamedAndFilledHereFolderDeletedThereLosesNothing() {
        val a = pc()
        val b = phone()
        a.folder("f", "Folder"); a.link("old", parent = "f")
        settle(a, b)
        b.edit { it.put(it.items.getValue("f").copy(title = "New name")) }
        b.link("added", parent = "f")
        clock.now += 1000
        a.edit { it.remove("f") }
        // Both changes were made before either device heard of the other.
        settle(b, a)
        assertTrue("added" in a.bookmarks().items)
        assertSameTrees(a, b)
        assertEquals("added", a.tree())
        assertQuiet(a, b)
    }

    @Test fun foldersPutIntoEachOtherGiveTheSameTree() {
        val a = pc()
        val b = phone()
        a.folder("f"); a.folder("g"); a.link("x", parent = "f"); a.link("y", parent = "g")
        settle(a, b)
        a.edit { it.put(it.items.getValue("f").copy(parent = "g")) }
        b.edit { it.put(it.items.getValue("g").copy(parent = "f")) }
        settle(b, a)
        assertSameTrees(a, b)
        assertEquals(setOf("f", "g", "x", "y"), a.bookmarks().walk().map { it.id }.toSet())
        assertQuiet(a, b)
        // An edit nearby doesn't bring the circle back.
        b.link("z", parent = "g")
        settle(b, a)
        assertSameTrees(a, b)
        assertEquals(5, a.bookmarks().walk().count())
    }

    @Test fun deletionsReachTheOther() {
        val a = pc()
        val b = pc("bbb")
        a.link("x"); a.link("y"); a.site("s", "Mail", "https://mail/"); a.site("t", "Chat", "https://chat/")
        a.setHistory(listOf(HistoryEntry("h1", "https://1/", "1", 20), HistoryEntry("h2", "https://2/", "2", 10)))
        settle(a, b)
        b.edit { it.remove("x") }
        b.editSites { it.copy(sites = it.sites - "s") }
        b.setHistory(b.history().filter { it.id != "h1" })
        settle(b, a)
        assertEquals("y", a.tree())
        assertEquals(setOf("t"), a.sites().keys)
        assertEquals(listOf("h2"), a.history().map { it.id })
        assertTrue(a.published("h-default", "h/h1")!!.deleted)
        assertQuiet(a, b)
        // And from the PC to the phone.
        val c = phone("ccc")
        settle(c, a)
        a.edit { it.remove("y") }
        settle(a, c)
        assertEquals("", c.tree())
    }

    @Test fun fullHistoryAndTenNewOnesElsewhereThenPeace() {
        val a = pc()
        val b = phone()
        a.setHistory(List(5000) { HistoryEntry("a%04d".format(it), "https://site.ru/$it", "Page $it", 1_000_000L - it) })
        settle(a, b)
        assertEquals(a.history(), b.history())
        b.setHistory((List(10) { HistoryEntry("new$it", "https://new.ru/$it", "New $it", 2_000_000L - it) } + b.history()).take(5000))
        settle(b, a)
        assertEquals(5000, a.history().size)
        assertEquals("new0", a.history().first().id)
        assertEquals(a.history(), b.history())
        // Pushed out is not deleted.
        assertNull(a.published("h-default", "h/a4999"))
        assertNull(b.published("h-default", "h/a4999"))
        assertQuiet(a, b)
    }

    @Test fun clearedCloudDeletesNothingAndIsFilledAgain() {
        val a = pc()
        val b = phone()
        a.folder("f"); a.link("x", parent = "f"); a.site("s", "Mail", "https://mail/")
        a.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        settle(a, b)
        val names = b.ownFiles().filter { !it.startsWith("k-") }
        cloud.files.clear()
        settle(b, a)
        assertEquals("f(x)", a.tree())
        assertEquals("f(x)", b.tree())
        assertEquals(setOf("s"), a.sites().keys)
        assertEquals(names, b.ownFiles().filter { !it.startsWith("k-") })
        assertEquals(1, b.ownFiles().count { it.startsWith("k-") })
        assertNotNull(b.published("p-default", "site/s"))
        assertQuiet(a, b)
    }

    private fun lostHalf(answer: Boolean?): Pair<TestDevice, TestDevice> {
        val a = pc()
        val b = phone()
        repeat(30) { a.link("x%02d".format(it)) }
        settle(a, b)
        b.answer = answer
        b.edit { all -> (0 until 25).fold(all) { r, i -> r.remove("x%02d".format(i)) } }
        settle(b, a)
        return a to b
    }

    @Test fun massDeletionWaitsForTheAnswer() {
        val (a, b) = lostHalf(null)
        assertTrue(b.asked > 0)
        assertEquals(30, a.bookmarks().items.size)
        assertEquals(5, b.bookmarks().items.size)
        assertFalse(b.published("p-default", "bm/x00")!!.deleted)
        assertFalse(b.item("bm/x00")!!.deleted)
    }

    @Test fun massDeletionBringBack() {
        val (a, b) = lostHalf(false)
        assertEquals(1, b.asked)
        assertEquals(30, a.bookmarks().items.size)
        assertEquals(a.bookmarks().items, b.bookmarks().items)
        assertSameTrees(a, b)
        assertQuiet(a, b)
    }

    @Test fun massDeletionEverywhere() {
        val (a, b) = lostHalf(true)
        assertEquals(1, b.asked)
        assertEquals(5, a.bookmarks().items.size)
        assertSameTrees(a, b)
        assertQuiet(a, b)
    }

    @Test fun nineteenAreDeletedWithoutAQuestion() {
        val a = pc()
        val b = phone()
        repeat(19) { a.link("x$it") }
        settle(a, b)
        b.edit { all -> (0 until 19).fold(all) { r, i -> r.remove("x$i") } }
        settle(b, a)
        assertEquals(0, b.asked)
        assertEquals("", a.tree())
    }

    private fun secret(crypto: Boolean = true) = ProfileInfo("p1", "Secret", createdUtc = "2026-01-01T00:00:00Z", crypto = ProfileVaultTest.KEYS.crypto.takeIf { crypto })

    @Test fun profileWithAPasswordIsReadOnlyAfterIt() {
        val a = pc()
        val b = phone()
        a.addProfile(secret())
        a.keys["p1"] = ProfileVaultTest.KEYS.privateKey.copyOf()
        a.open = "p1"
        a.link("x", "secret", profile = "p1")
        settle(a, b)
        // The profile has come with its keys, the data are closed.
        assertEquals("Secret", b.profile("p1")!!.name)
        assertTrue(b.profile("p1")!!.hasPassword)
        assertTrue(b.bookmarks("p1").items.isEmpty())
        assertTrue("p-p1" !in b.manifest().files)
        for (name in listOf("p-p1", "h-p1", "t-p1", "b-p1")) assertEquals(name, 1, a.content(name)[0].toInt())
        assertEquals(0, a.content("p-default")[0].toInt())

        val key = ProfileVault.unlock(b.profile("p1")!!.crypto!!, "1234")!!
        b.keys["p1"] = key
        b.open = "p1"
        settle(b, a)
        assertEquals(setOf("x"), b.bookmarks("p1").items.keys)
        b.link("y", "answer", profile = "p1")
        settle(b, a)
        assertEquals(setOf("x", "y"), a.bookmarks("p1").items.keys)
        assertEquals(1, b.content("p-p1")[0].toInt())
        // The engine wipes only its own copies of the key.
        assertArrayEquals(ProfileVaultTest.KEYS.privateKey, key)
        assertQuiet(a, b)

        // Closed again: its files stay in the cloud as they are.
        val version = b.manifest().files["p-p1"]
        b.keys.clear(); b.open = "default"; b.engine.forget("p1")
        b.link("z")
        settle(b, a)
        assertEquals(version, b.manifest().files["p-p1"])
    }

    @Test fun passwordSetElsewhereStopsTheProfileUntilItIsSetHere() {
        val a = pc()
        val b = phone()
        a.addProfile(secret(crypto = false))
        a.link("x", profile = "p1")
        settle(a, b)
        assertEquals(setOf("x"), b.bookmarks("p1").items.keys)
        val packs = a.ownFiles().toSet()
        a.setPassword("p1", ProfileVaultTest.KEYS.crypto, ProfileVaultTest.KEYS.privateKey.copyOf())
        a.link("y", profile = "p1")
        settle(a, b)
        assertEquals(1, a.content("p-p1")[0].toInt())
        assertTrue(packs.isNotEmpty())
        assertTrue(b.engine.skipped.getValue("p1").contains("Secret"))
        assertEquals(setOf("x"), b.bookmarks("p1").items.keys)
        b.setPassword("p1", ProfileVaultTest.KEYS.crypto, ProfileVaultTest.KEYS.privateKey.copyOf())
        settle(b, a)
        assertTrue(b.engine.skipped.isEmpty())
        assertEquals(setOf("x", "y"), b.bookmarks("p1").items.keys)
        assertEquals(1, b.content("p-p1")[0].toInt())
    }

    @Test fun wrongSyncPasswordChangesNothingInTheCloud() {
        val a = pc()
        a.link("x")
        a.sync()
        val before = cloud.files.mapValues { SyncCrypto.hash(it.value) }
        val b = phone(key = ByteArray(32) { 7 })
        b.link("y")
        val e = assertThrows(SyncPasswordException::class.java) { b.sync() }
        assertTrue(e.message!!.contains("Пароль синхронизации не подходит"))
        assertEquals(before, cloud.files.mapValues { SyncCrypto.hash(it.value) })
        assertEquals("y", b.tree())
        // The check before turning on says the same and leaves no trial file.
        cloud.author = b.id
        assertThrows(SyncPasswordException::class.java) { b.engine.test() }
        assertEquals(before.keys, cloud.files.keys)
    }

    @Test fun afterANewSyncPasswordNoFilesUnderTheOldKeyRemain() {
        val b = phone()
        b.link("x")
        b.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        b.addProfile(secret())
        b.keys["p1"] = ProfileVaultTest.KEYS.privateKey.copyOf()
        b.sync()
        assertTrue("p-p1" in b.ownFiles())
        // The profile with a password is closed now, its files can't be made anew.
        b.keys.clear()
        val key = ByteArray(32) { 9 }
        b.restart(key)
        b.sync()
        for ((name, file) in cloud.files) SyncCrypto.open(key, name, file)
        assertEquals(1, b.ownFiles().count { it.startsWith("k-") })
        assertTrue("p-p1" !in b.ownFiles())
        b.keys["p1"] = ProfileVaultTest.KEYS.privateKey.copyOf()
        b.sync()
        assertTrue("p-p1" in b.ownFiles())
    }

    @Test fun brokenOnTheManifestIsFinishedNextTimeWithoutSendingPicturesAgain() {
        for (restart in listOf(false, true)) {
            cloud.files.clear()
            val b = phone()
            b.link("x")
            b.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
            cloud.failOn = { it.endsWith("/manifest") }
            assertThrows(S3Exception::class.java) { b.sync() }
            assertTrue("manifest" !in b.ownFiles())
            cloud.failOn = { false }
            cloud.written.clear()
            if (restart) b.restart()
            b.sync()
            assertEquals(listOf("mybrowser/devices/bbb/manifest"), cloud.written)
            val a = pc()
            a.sync()
            assertEquals("x", a.tree())
            assertArrayEquals(byteArrayOf(1, 2, 3), a.files.getValue("default").read("tab-icons/x.ru.png"))
            settle(a, b)
            assertQuiet(a, b)
        }
    }

    @Test fun recordsUnknownToThePhonePassThroughItUnchanged() {
        val a = pc()
        a.settings["ui/Unknown"] = """{ "New" : 1.50 }"""
        a.settings["ext/abcdefghijklmnopabcdefghijklmnop"] = """{"s":"Unpacked","k":"key","h":"b:0123456789012345678901234567890123456789"}"""
        a.settings["ui/AccentColor"] = "\"#112233\""
        a.site("s", "Mail", "https://mail/")
        a.files.getValue("default").write("tablo/settings.json", "{}".toByteArray())
        a.files.getValue("default").write("icons/s.png", byteArrayOf(5))
        a.sync()
        val b = phone()
        settle(b)
        // The phone works, edits its own; the first device disappears, a third one comes and has only the phone's copy.
        b.link("x"); b.sync(); b.restart(); b.sync()
        val common = listOf("ui/Unknown", "ui/AccentColor", "ext/abcdefghijklmnopabcdefghijklmnop")
        val own = listOf("site/s", "sites", "f/tablo/settings.json", "f/icons/s.png")
        for ((section, keys) in listOf("c" to common, "p-default" to own)) for (key in keys) {
            val was = a.published(section, key)!!
            val now = b.published(section, key)!!
            assertEquals(key, listOf(was.value, was.time, was.device, was.deleted), listOf(now.value, now.time, now.device, now.deleted))
            val item = b.item(key, if (section == "c") SyncEngine.COMMON else SyncEngine.MAIN)!!
            assertEquals(key, listOf(true, null, true), listOf(item.hasLocal, item.local, item.pending))
        }
        cloud.files.keys.removeAll { "/aaa/" in it }
        val c = pc("ccc")
        settle(c)
        assertEquals("""{ "New" : 1.50 }""", c.item("ui/Unknown", SyncEngine.COMMON)!!.value)
        assertEquals("\"#112233\"", c.settings["ui/AccentColor"])
        assertEquals(a.sites(), c.sites())
        assertArrayEquals("{}".toByteArray(), c.files.getValue("default").read("tablo/settings.json"))
        assertArrayEquals(byteArrayOf(5), c.files.getValue("default").read("icons/s.png"))
        settle(b, c)
        assertQuiet(b, c)
    }

    // ───────────────────────────── beyond the list ─────────────────────────────

    @Test fun killedBetweenDataAndStateTakesNothingOldForAnEdit() {
        val a = pc()
        val b = phone()
        a.link("x", "one")
        settle(a, b)
        a.edit { it.put(it.items.getValue("x").copy(title = "two")) }
        a.sync()
        // The data can't be saved: the state isn't either, and after the restart the old title isn't an edit.
        b.failFlush = true
        assertThrows(java.io.IOException::class.java) { b.sync() }
        b.failFlush = false
        b.crash()
        assertEquals("one", b.tree())
        settle(b, a)
        assertEquals("two", b.tree())
        assertEquals("two", a.tree())
        // And the other way: the data are saved, the state is lost.
        a.edit { it.put(it.items.getValue("x").copy(title = "three")) }
        a.sync()
        val state = b.files.getValue("default").read(SyncEngine.MAIN)!!
        b.sync()
        b.files.getValue("default").write(SyncEngine.MAIN, state)
        b.crash()
        settle(b, a)
        assertEquals("three", b.tree())
        assertEquals("three", a.tree())
        assertQuiet(a, b)
    }

    @Test fun anEditMadeDuringThePassIsKept() {
        val a = pc()
        val b = phone()
        a.link("x")
        settle(a, b)
        a.link("y")
        a.sync()
        b.meanwhile = { b.link("mine") }
        b.sync()
        assertEquals(setOf("x", "y", "mine"), b.bookmarks().items.keys)
        settle(b, a)
        assertEquals(setOf("x", "y", "mine"), a.bookmarks().items.keys)
        assertSameTrees(a, b)
    }

    private fun sentNames() = cloud.written.map { it.substringAfterLast('/') }

    @Test fun historyAndTabsWaitFiveMinutesAndDoNotGoAlong() {
        val b = phone()
        b.link("x")
        b.sync()
        val before = b.manifest().files
        cloud.written.clear()
        b.setHistory(listOf(HistoryEntry("h", "https://x/", "", 5)))
        b.tabs = emptyList()
        b.sync()
        assertTrue(b.engine.waiting)
        assertEquals(emptyList<String>(), sentNames())
        // A bookmark goes alone: the manifest still names the former history and tabs.
        b.link("y")
        b.sync()
        assertEquals(listOf("p-default", "manifest"), sentNames())
        for (name in listOf("h-default", "t-default")) assertEquals(before[name], b.manifest().files[name])
        assertTrue(b.engine.waiting)
        cloud.written.clear()
        repeat(3) { b.sync() }
        assertEquals(emptyList<String>(), sentNames())
        b.sync()
        assertEquals(setOf("h-default", "t-default", "manifest"), sentNames().toSet())
        assertFalse(b.engine.waiting)
        assertEquals("[]", String(b.content("t-default").drop(1).toByteArray()))
        // Asked by the user — at once.
        cloud.written.clear()
        b.setHistory(emptyList())
        b.sync(force = true)
        assertEquals(listOf("h-default", "manifest"), sentNames())
    }

    // ───────────────────────────── tabs of other devices ─────────────────────────────

    private fun tab(id: String?, url: String) = SharedTab(id, url, "T")

    @Test fun tabsOfAnotherDeviceAreSeenAndClosedThere() {
        val a = pc()
        val b = phone()
        a.tabs = listOf(tab("1", "https://one/"), tab("2", "https://two/"))
        settle(a, b)
        assertEquals("Device aaa", b.others.shown().getValue("aaa").name)
        assertEquals(a.tabs, b.others.shown().getValue("aaa").tabs)
        assertFalse("nothing is asked — no file", "q-default" in b.ownFiles())
        cloud.read.clear()
        b.sync()
        assertFalse("read only once", cloud.read.any { "/aaa/t-" in it })

        b.others = b.others.ask("aaa", a.tabs[0], clock.now)
        assertEquals(listOf("2"), b.others.shown().getValue("aaa").tabs.map { it.id })
        cloud.written.clear()
        b.sync()
        assertEquals(listOf("q-default", "manifest"), sentNames())
        assertEquals(mapOf(SyncKind.Requests to 1), b.engine.report().sent)
        // The tabs of the one that was asked go in the same pass, though nobody hurries it.
        cloud.written.clear()
        a.sync()
        assertEquals(listOf("2"), a.tabs.map { it.id })
        assertEquals(1, a.engine.report().closed)
        assertEquals(listOf("t-default", "manifest"), sentNames())
        b.sync()
        assertEquals(emptyMap<String, Any>(), b.others.requests)
        assertEquals("{}", String(b.content("q-default").drop(1).toByteArray()))
        settle(a, b)
        assertQuiet(a, b)
        a.restart(); b.restart()
        assertQuiet(a, b)
    }

    @Test fun aTabThatHasMovedOnIsNotClosed() {
        val a = pc()
        val b = phone()
        a.tabs = listOf(tab("1", "https://one/"))
        settle(a, b)
        b.others = b.others.ask("aaa", a.tabs[0], clock.now)
        b.sync()
        a.tabs = listOf(tab("1", "https://other/"))
        a.sync(force = true)
        assertEquals(1, a.tabs.size)
        b.sync()
        assertEquals("the request is over, the tab is seen again", a.tabs, b.others.shown().getValue("aaa").tabs)
        // Opened again at the same address, but it is another tab.
        a.tabs = listOf(tab("9", "https://one/"))
        settle(a, b)
        assertEquals(1, a.tabs.size)
    }

    @Test fun requestsToADeviceThatIsGoneAreForgotten() {
        val a = pc()
        val b = phone()
        a.tabs = listOf(tab("1", "https://one/"))
        settle(a, b)
        b.others = b.others.ask("aaa", a.tabs[0], clock.now)
        cloud.files.keys.removeAll { "/aaa/" in it }
        b.restart()
        b.sync(force = true)
        assertEquals(emptyMap<String, Any>(), b.others.requests)
        assertEquals(emptyMap<String, Any>(), b.others.shown())
    }

    @Test fun tabsOfAProfileWithAPasswordAreClosedWithItsKey() {
        val a = pc()
        val b = phone()
        settle(a, b)
        for (d in listOf(a, b)) {
            d.addProfile(secret())
            d.keys["p1"] = ProfileVaultTest.KEYS.privateKey.copyOf()
            d.open = "p1"
            d.others = OtherTabs()
        }
        a.tabs = listOf(tab("1", "https://one/"))
        settle(a, b)
        assertEquals(a.tabs, b.others.shown().getValue("aaa").tabs)
        b.others = b.others.ask("aaa", a.tabs[0], clock.now)
        b.sync()
        assertEquals(1, b.content("q-p1")[0].toInt())
        assertEquals(1, b.content("t-p1")[0].toInt())
        a.sync()
        assertEquals(0, a.tabs.size)
    }

    // ───────────────────────────── the journal ─────────────────────────────

    @Test fun aPassTellsWhatItHasDone() {
        val a = pc()
        val b = phone()
        settle(a, b)
        assertTrue(b.engine.report().isEmpty)
        a.link("x"); a.link("y")
        a.settings["ui/SearchEngine"] = "\"Google\""
        a.sync()
        assertEquals(mapOf(SyncKind.Bookmarks to 2, SyncKind.Settings to 1), a.engine.report().sent)
        b.sync()
        assertEquals(mapOf("Device aaa" to mapOf(SyncKind.Bookmarks to 2, SyncKind.Settings to 1)), b.engine.report().got)
        settle(a, b)
        assertTrue(a.engine.report().isEmpty)
        assertTrue(b.engine.report().isEmpty)
    }

    @Test fun settledDeviceOnlyAsksForManifests() {
        val a = pc()
        val b = phone()
        a.link("x")
        settle(a, b)
        cloud.read.clear()
        b.sync()
        assertEquals(listOf("mybrowser/devices/aaa/manifest"), cloud.read)
    }

    @Test fun deletedProfileIsAskedAbout() {
        val a = pc()
        val b = phone()
        a.addProfile(secret(crypto = false))
        a.link("x", profile = "p1")
        settle(a, b)
        a.removeProfile("p1")
        settle(a, b)
        assertEquals(listOf("profile/p1"), b.engine.deletedElsewhere("profile/"))
        assertNotNull(b.profile("p1"))
        assertTrue("p-p1" !in a.ownFiles())
        // "Keep": it comes back to everyone, with the data.
        b.engine.restoreProfile("p1")
        settle(b, a)
        assertTrue(b.engine.deletedElsewhere("profile/").isEmpty())
        assertEquals(setOf("x"), a.bookmarks("p1").items.keys)
        // "Delete" here too.
        a.removeProfile("p1")
        settle(a, b)
        b.removeProfile("p1")
        settle(b, a)
        assertTrue(b.engine.deletedElsewhere("profile/").isEmpty())
        assertTrue(b.ownFiles().none { "p1" in it })
        assertQuiet(a, b)
    }

    @Test fun lostPackIsSentAgain() {
        val b = phone()
        b.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        b.sync()
        cloud.files.keys.removeAll { "/k-" in it }
        b.sync(force = true)
        assertEquals(1, b.ownFiles().count { it.startsWith("k-") })
        val a = pc()
        a.sync()
        assertArrayEquals(byteArrayOf(1, 2, 3), a.files.getValue("default").read("tab-icons/x.ru.png"))
    }

    @Test fun pictureThatDidNotComeWaits() {
        val a = pc()
        a.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        a.sync()
        val packs = cloud.files.filterKeys { "/k-" in it }
        cloud.files.keys.removeAll(packs.keys)
        val b = phone()
        b.sync()
        assertTrue(b.item("f/tab-icons/x.ru.png")!!.pending)
        cloud.files.putAll(packs)
        b.sync()
        assertArrayEquals(byteArrayOf(1, 2, 3), b.files.getValue("default").read("tab-icons/x.ru.png"))
        assertFalse(b.item("f/tab-icons/x.ru.png")!!.pending)
    }

    @Test fun clearedIconCacheIsNotADeletion() {
        val a = pc()
        val b = phone()
        a.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        settle(a, b)
        b.files.getValue("default").delete("tab-icons/x.ru.png")
        settle(b, a)
        assertNotNull(a.files.getValue("default").read("tab-icons/x.ru.png"))
        assertFalse(b.published("p-default", "f/tab-icons/x.ru.png")!!.deleted)
        assertQuiet(a, b)
    }

    /** Three devices, a hundred random stories of edits made apart: in the end everyone has the same and is quiet. */
    @Test fun randomEditsComeTogether() {
        for (seed in 0 until 100) {
            val random = Random(seed)
            val cloud = TestCloud()
            val devices = listOf(TestDevice(cloud, "aaa", true, clock), TestDevice(cloud, "bbb", false, clock), TestDevice(cloud, "ccc", false, clock))
            var made = 0
            repeat(60) {
                val d = devices.random(random)
                val all = d.bookmarks().items.values.sortedBy { it.id }
                val folders = all.filter { it.isFolder }.map { it.id } + ""
                clock.now += random.nextLong(0, 50)
                when (random.nextInt(10)) {
                    0, 1 -> d.folder("%c%02d".format('a' + random.nextInt(26), made++), parent = folders.random(random))
                    2, 3, 4 -> d.link("%c%02d".format('a' + random.nextInt(26), made++), parent = folders.random(random))
                    5 -> all.randomOrNull(random)?.let { b -> d.edit { it.put(b.copy(title = "t${made++}")) } }
                    6 -> all.randomOrNull(random)?.let { b -> d.edit { it.put(b.copy(parent = folders.random(random))) } }
                    7 -> all.randomOrNull(random)?.let { b -> if (random.nextInt(3) == 0) d.edit { it.remove(b.id) } }
                    8 -> folders.random(random).let { f -> d.edit { it.reorder(f, it.inFolder(f).map { b -> b.id }.shuffled(random)) } }
                    else -> { if (random.nextInt(5) == 0) d.restart(); d.sync(force = true) }
                }
            }
            repeat(4) { devices.forEach { it.sync(force = true) } }
            // The same bookmarks in the same folders, and in the same order all that the shared order mentions. The rest stands after them, but among
            // themselves they may differ: PC's `Apply` goes on from the order shown before, not from ids (docs/agents/SYNC.md).
            fun listed(d: TestDevice) = d.bookmarks().items.values.filter { it.isFolder }.map { it.id }.plus("").associateWith { f ->
                val order = PhoneRecords.ids(devices[0].item("bmo/$f")?.shared)
                d.bookmarks().inFolder(f).map { it.id }.filter { it in order }
            }
            for (d in devices.drop(1)) {
                assertEquals("seed $seed", devices[0].bookmarks().items, d.bookmarks().items)
                assertEquals("seed $seed", listed(devices[0]), listed(d))
            }
            cloud.written.clear()
            devices.forEach { it.sync(force = true) }
            assertEquals("seed $seed", emptyList<String>(), cloud.written)
        }
    }

    @Test fun dangerousPathsAreNotTouched() {
        for (bad in listOf("icons/../../x", "tab-icons/..", "../tab-icons/x", "tab-icons/a\\b", "tab-icons/c:x", "tablo/other", "tablo/settings.json.bak", "other/x", "tab-icons", "/tab-icons/x", ""))
            assertFalse(bad, SyncEngine.isKnownFile(bad))
        for (good in listOf("tab-icons/ya.ru.png", "bookmark-icons/pinned.txt", "icons/a.png", "tablo/wallpaper")) assertTrue(good, SyncEngine.isKnownFile(good))
    }

    @Test fun dryRunOnlyCounts() {
        val b = phone()
        b.link("x")
        val writes = b.writes()
        val memory = MemoryStore()
        val engine = b.engine(store = memory, dry = true)
        engine.run()
        assertEquals(writes, b.writes())
        assertTrue(engine.sentBytes > 0)
        assertTrue(cloud.files.isEmpty())
        assertEquals(memory.files.values.sumOf { it.size.toLong() } - memory.files.getValue("mybrowser/devices/bbb/manifest").size, engine.sentBytes)
    }

    @Test fun ownFolderCanBeDeleted() {
        val a = pc()
        val b = phone()
        a.link("x")
        settle(a, b)
        cloud.author = "bbb"
        b.engine.test()
        assertEquals(listOf("Device aaa"), b.engine.devices.map { it.name })
        b.engine.deleteOwn()
        assertTrue(b.ownFiles().isEmpty())
        assertEquals("x", b.tree())
        settle(a)
        assertEquals("x", a.tree())
    }

    private fun folderOf(id: String) = cloud.files.keys.filter { it.startsWith("mybrowser/devices/$id/") && "/k-" !in it }

    @Test fun removedDeviceLeavesTheCloudAndNothingIsDeletedElsewhere() {
        val a = pc()
        val b = phone()
        a.link("x")
        settle(a, b)
        val own = folderOf("bbb")
        cloud.author = "aaa" // the only time another's folder is written to
        for (id in listOf("bbb", "", "unknown")) b.engine.removeDevice(id)
        assertTrue(folderOf("aaa").isNotEmpty())
        b.engine.removeDevice("aaa")
        assertEquals("-mybrowser/devices/aaa/manifest", cloud.written.last())
        assertEquals(emptyList<String>(), folderOf("aaa"))
        assertEquals(own, folderOf("bbb"))
        assertEquals(0, b.engine.devices.size)
        b.sync(force = true)
        assertEquals("x", b.tree())
    }

    /** It is alive, and has written a manifest before it looks at the list of its files. */
    @Test fun removedButConnectedDeviceSendsItsWholeCopyAgain() {
        val a = pc()
        val b = phone()
        a.link("x")
        a.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        settle(a, b)
        val whole = folderOf("aaa")
        cloud.author = "aaa"
        b.engine.removeDevice("aaa")
        a.link("y")
        a.sync()
        assertTrue("mybrowser/devices/aaa/manifest" in folderOf("aaa"))
        assertFalse("mybrowser/devices/aaa/c" in folderOf("aaa"))
        a.sync(force = true)
        assertEquals(whole, folderOf("aaa"))
        assertTrue(cloud.files.keys.any { it.startsWith("mybrowser/devices/aaa/k-") })
        settle(b, a)
        assertEquals("x y", b.tree())
        assertEquals(listOf("aaa"), b.engine.devices.map { it.id })
        assertQuiet(a, b)
    }

    /** From the trial folder to the working one: what was deleted for a trial must not be deleted for real. */
    @Test fun anotherCloudIsJoinedAsIfForTheFirstTime() {
        val a = pc()
        val b = phone()
        val trial = TestCloud()
        for (i in 1..4) a.link("b$i")
        settle(a, b)
        assertEquals("b1 b2 b3 b4", b.tree())
        fun trialPass() { clock.now += 60_000; trial.author = "bbb"; b.engine.run(true) }
        b.engine = b.engine(store = trial, place = "trial")
        trialPass()
        b.edit { it.remove("b1").remove("b2") }
        b.link("new")
        trialPass()
        assertTrue(String(b.content("p-default", trial)).contains("\"x\":true"))
        b.engine = b.engine()
        settle(b, a)
        assertEquals("b1 b2 b3 b4 new", a.tree())
        assertSameTrees(a, b)
        assertQuiet(a, b)
    }

    @Test fun theSameCloudAfterAPauseGoesOn() {
        val a = pc()
        val b = phone()
        b.engine = b.engine(place = "p")
        for (i in 1..4) a.link("b$i")
        settle(a, b)
        b.edit { it.remove("b1") }
        a.link("b5")
        a.sync(true)
        b.engine = b.engine(place = "p")
        settle(b, a)
        assertEquals("b2 b3 b4 b5", a.tree())
        assertSameTrees(a, b)
    }

    /** Its keys are deleted together with it: sent now, its data would be open to whoever knows the password of the sync. */
    @Test fun aProfileWithAPasswordDeletedElsewhereIsNotSentWithoutItsKey() {
        val a = pc()
        val b = phone()
        val keys = ProfileVault.create("1234")
        a.addProfile(ProfileInfo("p1", "Secret", createdUtc = "2026-01-01T00:00:00Z"))
        a.setPassword("p1", keys.crypto, keys.privateKey)
        settle(a, b)
        b.setPassword("p1", keys.crypto, keys.privateKey)
        settle(a, b)
        assertEquals(1, b.content("p-p1")[0].toInt())
        a.removeProfile("p1")
        a.sync(true)
        b.link("x", profile = "p1")
        b.sync(true)
        assertEquals(1, b.content("p-p1")[0].toInt())
        assertTrue(b.engine.skipped.getValue("p1").contains("удалён"))
        b.engine.restoreProfile("p1")
        settle(b)
        assertEquals(1, b.content("p-p1")[0].toInt())
        assertTrue(b.engine.skipped.isEmpty())
        settle(a, b)
        assertEquals("Secret", a.profile("p1")!!.name)
        assertEquals(keys.crypto, a.profile("p1")!!.crypto)
    }

    // ───────────────────────────── calls ─────────────────────────────

    private fun TestDevice.openTab(id: String) { tabs = tabs + SharedTab(id, "https://$id.ru/", id) }
    private fun OtherTabs.urls() = devices.values.flatMap { it.tabs }.map { it.url }

    @Test fun calledDeviceSendsTabsAtOnceAndOnlyOnce() {
        val a = pc()
        val b = phone()
        settle(a, b)
        a.openTab("new")
        a.sync()
        b.sync()
        assertFalse("https://new.ru/" in b.others.urls())
        b.engine.call = "1"
        b.sync(force = true)
        assertEquals("1", b.manifest().call)
        a.sync()
        b.sync()
        assertTrue("https://new.ru/" in b.others.urls())
        // The answer is not a call, and the same call isn't answered again: the next tab waits for its time.
        assertNull(a.manifest().call)
        a.openTab("later")
        a.sync()
        b.sync()
        assertFalse("https://later.ru/" in b.others.urls())
        b.engine.call = "2"
        b.sync()
        a.sync()
        b.sync()
        assertTrue("https://later.ru/" in b.others.urls())
        assertQuiet(a, b)
    }

    @Test fun callIsAnsweredAfterFailure() {
        val a = pc()
        val b = phone()
        settle(a, b)
        a.openTab("new")
        a.sync()
        b.engine.call = "1"
        cloud.failOn = { it.endsWith("bbb/manifest") }
        assertThrows(SyncException::class.java) { b.sync() }
        cloud.failOn = { false }
        b.sync()
        assertEquals("1", b.manifest().call)
        cloud.failOn = { it.endsWith("aaa/t-default") }
        assertThrows(SyncException::class.java) { a.sync() }
        cloud.failOn = { false }
        a.sync()
        b.sync()
        assertTrue("https://new.ru/" in b.others.urls())
    }

    @Test fun newerFormatStops() {
        val b = phone()
        b.link("x")
        val name = "mybrowser/devices/zzz/manifest"
        cloud.files[name] = SyncCrypto.seal(TestDevice.KEY, name, SyncManifest("New PC", "", emptyMap(), 2).toJson().toByteArray())
        assertTrue(assertThrows(SyncException::class.java) { b.sync() }.message!!.contains("New PC"))
        assertTrue(b.ownFiles().isEmpty())
    }

    @Test fun canBeStopped() {
        val b = phone()
        val engine = SyncEngine(b, cloud, TestDevice.KEY, "mybrowser", "bbb", "b", isCancelled = { true })
        assertThrows(CancellationException::class.java) { engine.run() }
        assertTrue(cloud.files.isEmpty())
    }
}

package com.lokal.browser.sync

import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.l10n.Russian
import com.lokal.browser.profiles.ProfileVaultTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A profile deleted on another device keeps all that belongs to it here until the user answers (SYNC.md, 7.5): picture, colour, password. */
class ProfileDeletedSyncTest {
    @get:Rule val russian = Russian()
    private val cloud = TestCloud()
    private val clock = TestDevice.Clock()
    private val keys = ProfileVaultTest.KEYS
    private fun device(id: String, pc: Boolean = false) = TestDevice(cloud, id, pc, clock)
    private fun sync(vararg devices: TestDevice) = devices.forEach { it.sync(true) }
    private var TestDevice.avatar: String?
        get() = avatars[P]?.let { String(it) }
        set(value) { if (value == null) avatars.remove(P) else avatars[P] = value.toByteArray() }
    private fun TestDevice.delete() { removeProfile(P); avatar = null }
    /** "Оставить", as SyncHub.answer does. */
    private fun TestDevice.keep() { engine.restoreProfile(P) }
    private fun TestDevice.asks() = engine.deletedElsewhere("profile/") == listOf("profile/$P")

    /** Both have the profile with a picture and a colour; it is deleted on the first one, the second one knows of it. */
    private fun deleted(password: Boolean = false): Pair<TestDevice, TestDevice> {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z", color = RED, crypto = keys.crypto.takeIf { password }))
        if (password) a.keys[P] = keys.privateKey.copyOf()
        a.avatar = "лицо"
        sync(a, b)
        if (password) b.keys[P] = keys.privateKey.copyOf()
        sync(b, a)
        assertEquals("лицо", b.avatar)
        a.delete()
        sync(a, b)
        assertTrue(b.asks())
        assertEquals("the question about the profile itself comes first", emptyList<String>(), b.engine.lostKeys())
        return a to b
    }

    @Test fun pictureStaysUntilTheAnswer() {
        val (_, b) = deleted()
        assertEquals("лицо", b.avatar)
        b.restart()
        sync(b, b)
        assertTrue(b.asks())
        assertEquals("лицо", b.avatar)
        assertTrue(b.published("c", "avatar/$P")!!.deleted)
    }

    @Test fun keptProfileComesBackWithItsPicture() {
        val (a, b) = deleted()
        b.restart()
        sync(b)
        b.keep()
        sync(b)
        // Nobody else has the picture any more; a new device gets it too.
        cloud.files.keys.removeAll { it.startsWith("mybrowser/devices/aaa/") }
        val c = device("ccc")
        sync(c, a)
        for (d in listOf(a, b, c)) {
            assertEquals("лицо", d.avatar)
            assertEquals(RED, d.profile(P)!!.color)
        }
        assertFalse(b.asks())
    }

    @Test fun deletedHereTooItTakesThePictureWithIt() {
        val (a, b) = deleted()
        b.delete()
        sync(b, a, b)
        for (d in listOf(a, b)) {
            assertNull(d.avatar)
            for (key in CommonRecords.OF_PROFILE.filter { it != "pcrypto/" }) assertTrue(key, d.published("c", key + P)!!.deleted)
        }
        assertFalse(b.asks())
    }

    @Test fun pictureChangedOrRemovedBeforeTheAnswerIsTheUsersChoice() {
        val (a, b) = deleted()
        b.avatar = "другое"
        sync(b)
        b.keep()
        sync(b, a)
        assertEquals("другое" to "другое", a.avatar to b.avatar)
        a.delete()
        sync(a, b)
        b.avatar = null
        sync(b)
        b.keep()
        sync(b, a)
        assertNull(a.avatar)
        assertNull(b.avatar)
        assertEquals("Работа", a.profile(P)!!.name)
    }

    @Test fun pictureRemovedFromALiveProfileGoesEverywhere() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z"))
        a.avatar = "лицо"
        a.avatars[ProfileInfo.DEFAULT_ID] = "я".toByteArray()
        sync(a, b)
        assertArrayEquals("я".toByteArray(), b.avatars[ProfileInfo.DEFAULT_ID])
        a.avatars.clear()
        sync(a, b)
        assertEquals(emptySet<String>(), b.avatars.keys)
        b.avatar = "новое"
        sync(b, a)
        assertEquals("новое", a.avatar)
    }

    @Test fun keptProfileComesBackWithItsPassword() {
        val (a, b) = deleted(password = true)
        b.keep()
        sync(b, a)
        assertEquals(keys.crypto, a.profile(P)!!.crypto)
        assertEquals("closed with the key of the profile", 1, b.content("p-$P")[0].toInt())
    }

    /** A new name brings the profile back for everyone: then all the rest comes too, first of all its keys. */
    @Test fun renamedBeforeTheAnswerIsKeptAsAWhole() {
        val (a, b) = deleted(password = true)
        b.changeProfile(P) { it.copy(storedName = "Другое имя") }
        sync(b)
        assertFalse(b.asks())
        assertEquals("closed with the key of the profile", 1, b.content("p-$P")[0].toInt())
        sync(a)
        assertEquals("Другое имя", a.profile(P)!!.name)
        assertEquals(keys.crypto, a.profile(P)!!.crypto)
        assertEquals(RED to RED, a.profile(P)!!.color to b.profile(P)!!.color)
        assertEquals("лицо" to "лицо", a.avatar to b.avatar)
    }

    // ───────────────────────────── a password here, no keys in the shared data ─────────────────────────────

    /** Both have the profile with a password, a picture and a colour. */
    private fun locked(): Pair<TestDevice, TestDevice> {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z", color = RED, crypto = keys.crypto))
        a.keys[P] = keys.privateKey.copyOf()
        a.avatar = "лицо"
        sync(a, b)
        b.keys[P] = keys.privateKey.copyOf()
        b.link("mine", profile = P)
        sync(b, a)
        assertEquals(1 to 1, a.seal() to b.seal())
        return a to b
    }

    /** The first byte of the profile's file: 1 — closed with its key, 0 — only with the password of the sync. */
    private fun TestDevice.seal() = content("p-$P")[0].toInt()
    private fun TestDevice.dropPassword() = setPassword(P, null, null)
    private fun assertWhole(name: String, vararg devices: TestDevice) = devices.forEach {
        assertEquals(listOf(name, keys.crypto, RED, "лицо"), listOf(it.profile(P)?.name, it.profile(P)?.crypto, it.profile(P)?.color, it.avatar))
    }

    /** The password was taken off on another device: here it is still set, and nothing goes out without its key until the user decides. */
    @Test fun withoutItsKeysAProfileWithAPasswordSendsNothing() {
        val (a, b) = locked()
        a.dropPassword()
        sync(a)
        assertEquals("taken off on purpose", 0, a.seal())
        sync(b)
        b.link("secret", profile = P)
        sync(b)
        b.restart()
        sync(b, b)
        assertEquals(1, b.seal())
        assertEquals(1, b.content("h-$P")[0].toInt())
        assertTrue(b.engine.skipped.getValue(P), "только на этом телефоне" in b.engine.skipped.getValue(P))
        assertFalse(b.asks())
        assertFalse(b.published("c", "profile/$P")!!.deleted)
        assertEquals(listOf(P), b.engine.lostKeys())
    }

    /** "Вернуть пароль": the same state of the records as after "Оставить" in the old versions of the PC, which lost the keys. */
    @Test fun lostPasswordComesBackForEveryone() {
        val (a, b) = locked()
        a.dropPassword()
        sync(a, b)
        b.restart()
        sync(b)
        b.keep()
        sync(b)
        assertFalse(b.published("c", "pcrypto/$P")!!.deleted)
        assertEquals(1, b.seal())
        assertEquals(emptyList<String>() to false, b.engine.lostKeys() to (P in b.engine.skipped))
        sync(a)
        assertTrue("Задайте этот же пароль" in a.engine.skipped.getValue(P))
    }

    /** Also when nobody here has ever synced: the cloud says there is no password. */
    @Test fun withoutItsKeysNothingGoesAfterAFreshStart() {
        val (a, b) = locked()
        a.dropPassword()
        sync(a)
        b.stateFiles.files.clear()
        cloud.files.keys.removeAll { it.startsWith("mybrowser/devices/bbb/") }
        b.restart()
        sync(b, b)
        assertFalse(b.ownFiles().toString(), b.ownFiles().any { it.endsWith("-$P") })
        assertTrue(P in b.engine.skipped)
    }

    @Test fun passwordTakenOffHereTooSyncsAgain() {
        val (a, b) = locked()
        a.dropPassword()
        sync(a, b)
        b.dropPassword()
        sync(b, a)
        assertEquals(0, b.seal())
        assertFalse(P in b.engine.skipped)
        assertTrue("mine" in a.bookmarks(P).items)
    }

    @Test fun passwordJustSetGoesOutClosed() {
        val a = device("aaa")
        a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z"))
        sync(a)
        assertEquals(0, a.seal())
        a.setPassword(P, keys.crypto, keys.privateKey.copyOf())
        sync(a)
        assertEquals(1, a.seal())
        assertFalse(P in a.engine.skipped)
    }

    // ───────────────────────────── renamed here later than deleted there ─────────────────────────────

    @Test fun renamedBeforeTheDeletionHasComeIsKeptAsAWhole() {
        val (a, b) = locked()
        a.delete()
        sync(a)
        b.changeProfile(P) { it.copy(storedName = "Другое") }
        sync(b)
        assertFalse(b.asks())
        assertEquals(1, b.seal())
        assertFalse(P in b.engine.skipped)
        for (key in CommonRecords.OF_PROFILE) assertFalse(key, b.published("c", key + P)!!.deleted)
        sync(a)
        assertWhole("Другое", a, b)
    }

    /** The deletion comes through a third device: the one that deleted is gone. */
    @Test fun renamedBeforeTheDeletionHasComeThroughAnother() {
        val (a, b) = locked()
        val c = device("ccc", pc = true)
        sync(c)
        a.delete()
        sync(a, c)
        c.delete()
        sync(c)
        cloud.files.keys.removeAll { it.startsWith("mybrowser/devices/aaa/") }
        b.changeProfile(P) { it.copy(storedName = "Другое") }
        sync(b)
        assertEquals(1, b.seal())
        sync(c)
        assertWhole("Другое", b, c)
    }

    /** The password was taken off first, the profile was deleted later: that isn't one deletion, the keys don't come back by themselves. */
    @Test fun passwordTakenOffBeforeTheDeletionIsAsked() {
        val (a, b) = locked()
        a.dropPassword()
        sync(a)
        a.delete()
        sync(a)
        b.changeProfile(P) { it.copy(storedName = "Другое") }
        sync(b, b)
        assertFalse(b.asks())
        assertEquals(1, b.seal())
        assertTrue(b.published("c", "pcrypto/$P")!!.deleted)
        assertEquals(listOf(P), b.engine.lostKeys())
    }

    // ───────────────────────────── a password set while the profile is closed ─────────────────────────────

    /** A profile without a password, all its files are in the cloud, tabs and an icon too. */
    private fun openInTheCloud(): TestDevice {
        val a = device("aaa")
        a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z"))
        a.open = P
        a.link("sent", profile = P)
        a.files.getValue(P).write("tab-icons/ya.ru.png", ICON)
        sync(a)
        a.open = ProfileInfo.DEFAULT_ID
        a.engine.forget(P)
        sync(a)
        for (name in listOf("p-$P", "h-$P", "t-$P", "b-$P")) assertEquals(name, 0, a.content(name)[0].toInt())
        return a
    }

    /** What of the profile lies in the folder of the device without its key. */
    private fun TestDevice.leftOpen() = ownFiles().filter { (it.endsWith("-$P") || it.startsWith("k-")) && content(it)[0].toInt() == 0 }

    /** A new device that knows the password gets everything. */
    private fun assertAllThere(why: String) {
        val c = TestDevice(TestCloud().also { it.files.putAll(cloud.files) }, "ccc", clock = clock)
        c.sync(true)
        c.keys[P] = keys.privateKey.copyOf()
        c.sync(true)
        assertTrue(why, "sent" in c.bookmarks(P).items)
        assertArrayEquals(why, ICON, c.files.getValue(P).files["tab-icons/ya.ru.png"])
    }

    @Test fun passwordSetOnAClosedProfileLeavesNothingOpenInTheCloud() {
        val a = openInTheCloud()
        a.link("unsent", profile = P)
        a.setPassword(P, keys.crypto, null)
        sync(a)
        assertEquals(emptyList<String>(), a.leftOpen())
        assertEquals("the old pack is gone, the new one is there", 1, a.ownFiles().count { it.startsWith("k-") })
        for (name in listOf("p-$P", "h-$P", "t-$P", "b-$P")) assertTrue(name, name in a.manifest().files)
        assertAllThere("closed")
        // Once is enough.
        cloud.written.clear()
        cloud.read.clear()
        a.sync()
        a.restart()
        a.sync()
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(emptyList<String>(), cloud.read.filter { it.startsWith("mybrowser/devices/aaa/") })
        // Opened at last: what hadn't been sent goes too, the pictures don't go again.
        a.keys[P] = keys.privateKey.copyOf()
        a.open = P
        sync(a)
        assertTrue(cloud.written.toString(), cloud.written.none { "/k-" in it })
        val b = device("bbb")
        sync(b)
        b.keys[P] = keys.privateKey.copyOf()
        sync(b)
        assertEquals(setOf("sent", "unsent"), b.bookmarks(P).items.keys)
    }

    /** Broken off at any file, with the app killed or not: nothing is lost for the others, and the next pass finishes the work. */
    @Test fun closingTheFilesMayBreakOffAnywhere() {
        for (killed in listOf(false, true)) {
            var step = 0
            while (true) {
                cloud.files.clear()
                val a = openInTheCloud()
                a.setPassword(P, keys.crypto, null)
                var left = step
                cloud.failOn = { left-- == 0 }
                val failed = try { sync(a); false } catch (_: S3Exception) { true }
                cloud.failOn = { false }
                val where = "step $step, killed $killed"
                assertAllThere(where)
                if (killed) a.restart()
                a.sync()
                assertEquals(where, emptyList<String>(), a.leftOpen().filterNot { it.startsWith("k-") })
                assertAllThere(where)
                sync(a)
                assertEquals(where, emptyList<String>(), a.leftOpen())
                assertEquals(where, 1, a.ownFiles().count { it.startsWith("k-") })
                assertAllThere(where)
                if (!failed) break
                step++
            }
            assertTrue("$step", step >= 7)
        }
    }

    /** The very first sending broke off at any file, and then the password was set: what had got there is closed too. */
    @Test fun halfSentProfileIsClosedToo() {
        for (step in 0..7) {
            cloud.files.clear()
            val a = device("aaa")
            a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z"))
            a.open = P
            a.link("sent", profile = P)
            a.files.getValue(P).write("tab-icons/ya.ru.png", ICON)
            var left = step
            cloud.failOn = { left-- == 0 }
            try { sync(a) } catch (_: S3Exception) {}
            cloud.failOn = { false }
            a.open = ProfileInfo.DEFAULT_ID
            a.setPassword(P, keys.crypto, null)
            sync(a)
            assertEquals("step $step", emptyList<String>(), a.leftOpen())
            a.keys[P] = keys.privateKey.copyOf()
            sync(a)
            assertAllThere("step $step")
        }
    }

    /** A profile that has come with its password and was never opened here: there is nothing to close, and nothing is looked for. */
    @Test fun aProfileNeverOpenedHereAsksTheCloudForNothing() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z", crypto = keys.crypto))
        a.keys[P] = keys.privateKey.copyOf()
        sync(a, b)
        cloud.read.clear()
        sync(b)
        assertEquals(emptyList<String>(), cloud.read.filter { it.startsWith("mybrowser/devices/bbb/") })
        assertFalse(b.ownFiles().any { it.endsWith("-$P") })
    }

    // ───────────────────────────── a password set on another device ─────────────────────────────

    /** The PC has set a password; this phone, where the profile is open, has sent everything before that and doesn't know the password. */
    private fun passwordElsewhere(): Pair<TestDevice, TestDevice> {
        val pc = device("pcc", pc = true)
        val a = device("aaa")
        pc.addProfile(ProfileInfo(P, "Работа", createdUtc = "2026-01-01T00:00:00Z"))
        sync(pc, a)
        a.open = P
        a.link("sent", profile = P)
        a.setHistory(listOf(HistoryEntry("h1", "https://h.ru/", "И", 1_766_000_000_000)), P)
        a.files.getValue(P).write("tab-icons/ya.ru.png", ICON)
        sync(a)
        assertEquals(emptyList<String>(), listOf("p-$P", "h-$P", "t-$P", "b-$P") - a.leftOpen().toSet())
        // The PC doesn't know of the last edits of the phone yet.
        pc.setPassword(P, keys.crypto, keys.privateKey.copyOf())
        sync(pc)
        return pc to a
    }

    private fun assertPcGetsAll(why: String, pc: TestDevice) {
        assertTrue(why, "sent" in pc.bookmarks(P).items)
        assertEquals(why, listOf("h1"), pc.history(P).map { it.id })
        assertArrayEquals(why, ICON, pc.files.getValue(P).files["tab-icons/ya.ru.png"])
    }

    @Test fun passwordSetElsewhereLeavesNothingOpenInTheCloud() {
        val (pc, a) = passwordElsewhere()
        a.link("unsent", profile = P)
        val state = a.files.getValue(P).files.mapValues { String(it.value) }
        sync(a)
        assertEquals(emptyList<String>(), a.leftOpen())
        assertTrue(a.engine.skipped.getValue(P), "Задайте этот же пароль" in a.engine.skipped.getValue(P))
        assertEquals("nothing here is touched", state, a.files.getValue(P).files.mapValues { String(it.value) })
        assertNull(a.profile(P)!!.crypto)
        sync(pc)
        assertPcGetsAll("closed", pc)
        assertFalse("waits for the password", "unsent" in pc.bookmarks(P).items)

        // Once is enough, after a restart too.
        a.sync(true)
        cloud.written.clear()
        cloud.read.clear()
        a.sync()
        a.restart()
        a.sync(true)
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(emptyList<String>(), cloud.read.filter { it.startsWith("mybrowser/devices/aaa/") })

        // The password is entered: the exchange goes on.
        a.setPassword(P, keys.crypto, keys.privateKey.copyOf())
        sync(a, pc)
        assertEquals(setOf("sent", "unsent"), pc.bookmarks(P).items.keys)
        assertEquals(emptyList<String>(), a.leftOpen())
        assertFalse(P in a.engine.skipped)
    }

    @Test fun closingAfterAPasswordElsewhereMayBreakOffAnywhere() {
        for (killed in listOf(false, true)) {
            var step = 0
            while (true) {
                cloud.files.clear()
                val (pc, a) = passwordElsewhere()
                var left = step
                cloud.failOn = { left-- == 0 }
                val failed = try { sync(a); false } catch (_: S3Exception) { true }
                cloud.failOn = { false }
                val where = "step $step, killed $killed"
                // Others may look at the half of it.
                sync(pc)
                if (killed) a.restart()
                a.sync()
                sync(a)
                assertEquals(where, emptyList<String>(), a.leftOpen())
                assertEquals(where, 1, a.ownFiles().count { it.startsWith("k-") })
                sync(pc)
                assertPcGetsAll(where, pc)
                assertTrue(where, "sent" in a.bookmarks(P).items)
                if (!failed) break
                step++
            }
            assertTrue("$step", step >= 6)
        }
    }

    /** So an earlier version could leave it: all is closed but the tabs, and there are no marks. */
    @Test fun aSingleFileLeftOpenIsClosedToo() {
        for (name in listOf("t-$P", "h-$P", "p-$P")) for (closed in listOf(true, false)) {
            cloud.files.clear()
            val (pc, a) = passwordElsewhere()
            val path = "mybrowser/devices/aaa/$name"
            val open = cloud.files.getValue(path)
            sync(a)
            cloud.files[path] = open
            val published = JsonText.fields(String(a.stateFiles.files.getValue(SyncEngine.PUBLISHED)))
            published.remove("Sealed")
            a.stateFiles.write(SyncEngine.PUBLISHED, JsonText.of(published.toList()).toByteArray())
            if (closed) { a.setPassword(P, keys.crypto, null); a.open = ProfileInfo.DEFAULT_ID }
            a.restart()
            assertEquals(listOf(name), a.leftOpen())
            a.sync()
            assertEquals("$name $closed", emptyList<String>(), a.leftOpen())
            sync(pc)
            assertPcGetsAll(name, pc)
        }
    }

    /** The profile is closed in the middle of a pass: its tabs aren't there any more, but the former ones must not stay open. */
    @Test fun closedInTheMiddleOfAPassLeavesNothingOpen() {
        val (_, a) = passwordElsewhere()
        a.setPassword(P, keys.crypto, keys.privateKey.copyOf())
        a.open = ProfileInfo.DEFAULT_ID
        sync(a)
        assertEquals(emptyList<String>(), a.leftOpen())
    }

    @Test fun passwordTakenOffEverywhereOpensTheFilesAgain() {
        val (pc, a) = passwordElsewhere()
        sync(a, pc)
        pc.setPassword(P, null, null)
        sync(pc, a, a)
        assertEquals(listOf(0, 0, 0, 0), listOf("p-$P", "h-$P", "t-$P", "b-$P").map { a.content(it)[0].toInt() })
        sync(pc)
        assertPcGetsAll("open again", pc)
        // And with the same keys again.
        pc.setPassword(P, keys.crypto, keys.privateKey.copyOf())
        sync(pc, a, a)
        assertEquals(emptyList<String>(), a.leftOpen())
    }

    @Test fun countingTheSizeClosesNothing() {
        val (_, a) = passwordElsewhere()
        val before = String(a.stateFiles.files.getValue(SyncEngine.PUBLISHED))
        cloud.written.clear()
        a.engine(store = MemoryStore(), dry = true).run(true)
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(before, String(a.stateFiles.files.getValue(SyncEngine.PUBLISHED)))
    }

    private companion object {
        val ICON = "значок".toByteArray()
        const val P = "p1"
        const val RED = "#FF0000"
    }
}

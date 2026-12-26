package com.lokal.browser.sync

import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.profiles.ProfileVaultTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A profile deleted on another device keeps all that belongs to it here until the user answers (SYNC.md, 7.5): picture, colour, password. */
class ProfileDeletedSyncTest {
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
        b.changeProfile(P) { it.copy(name = "Другое имя") }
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
        b.changeProfile(P) { it.copy(name = "Другое") }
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
        b.changeProfile(P) { it.copy(name = "Другое") }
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
        b.changeProfile(P) { it.copy(name = "Другое") }
        sync(b, b)
        assertFalse(b.asks())
        assertEquals(1, b.seal())
        assertTrue(b.published("c", "pcrypto/$P")!!.deleted)
        assertEquals(listOf(P), b.engine.lostKeys())
    }

    private companion object {
        const val P = "p1"
        const val RED = "#FF0000"
    }
}

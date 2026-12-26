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
    private fun TestDevice.keep() { for (key in CommonRecords.OF_PROFILE) engine.restore(key + P) }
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

    private companion object {
        const val P = "p1"
        const val RED = "#FF0000"
    }
}

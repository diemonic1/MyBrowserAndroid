package com.lokal.browser.sync

import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Colours of profiles between devices (SYNC.md, 5.1; PC UnitTests/ProfileColorTests.cs). The devices apply them with [CommonRecords], as the app does. */
class ProfileColorSyncTest {
    private val cloud = TestCloud()
    private val clock = TestDevice.Clock()
    private fun device(id: String, pc: Boolean = false, profile: Boolean = true) =
        TestDevice(cloud, id, pc, clock).also { if (profile) it.addProfile(ProfileInfo("p1", "Работа", createdUtc = "2026-01-01T00:00:00Z")) }

    private var TestDevice.color: String?
        get() = profile("p1")!!.color
        set(value) = changeProfile("p1") { it.copy(color = value) }
    private fun TestDevice.inCloud() = published("c", KEY)
    private fun sync(vararg devices: TestDevice) = devices.forEach { it.sync(true) }

    @Test fun notChosenColourIsNotARecord() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        sync(a, b, a, b)
        for (d in listOf(a, b)) assertTrue("pcolor" !in String(d.content("c")))
    }

    @Test fun colourComesChangesAndGoesBack() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.color = RED
        sync(a, b)
        assertEquals(RED, b.color)
        b.color = BLUE
        sync(b, a)
        assertEquals(BLUE, a.color)
        assertEquals("\"$BLUE\"", a.inCloud()!!.value)
        a.color = null
        sync(a, b)
        assertNull(b.color)
        assertTrue(b.inCloud()!!.deleted)
        b.color = RED
        sync(b, a)
        assertEquals(RED, a.color)
    }

    @Test fun nothingIsSentAgain() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.color = RED
        sync(a, b, a, b)
        val writes = listOf(a, b).map { it.writes() }
        cloud.written.clear()
        sync(a, b)
        a.restart(); b.restart()
        sync(a, b)
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(writes, listOf(a, b).map { it.writes() })
    }

    @Test fun newProfileComesWithItsColour() {
        val a = device("aaa", pc = true)
        val b = device("bbb", profile = false)
        a.color = RED
        sync(a, b)
        assertEquals(RED, b.color)
    }

    @Test fun oldDeviceBetweenNewOnesLosesNothing() {
        val a = device("aaa", pc = true)
        val old = device("old").apply { knowsColors = false }
        val c = device("ccc")
        sync(old)
        a.color = RED
        sync(a)
        val made = a.inCloud()!!
        sync(old, old)
        old.changeProfile("p1") { it.copy(name = "Другое имя") }
        sync(old)
        old.restart()
        sync(old)
        val passed = old.inCloud()!!
        assertEquals(listOf(made.value, made.time, made.device, false), listOf(passed.value, passed.time, passed.device, passed.deleted))
        // The new one sees only the folder of the old one.
        cloud.files.keys.removeAll { it.startsWith("mybrowser/devices/aaa/") }
        sync(c)
        assertEquals(RED to "Другое имя", c.color to c.profile("p1")!!.name)
        c.color = null
        sync(c, old)
        assertTrue(old.inCloud()!!.deleted)
        sync(a)
        assertNull(a.color)
    }

    /** The colour has come before this version of the app: it is applied, not taken for deleted. */
    @Test fun afterAnUpdateTheWaitingColourIsTaken() {
        val a = device("aaa", pc = true)
        val b = device("bbb").apply { knowsColors = false }
        a.color = RED
        sync(a, b, b)
        assertNull(b.color)
        b.knowsColors = true
        b.restart()
        sync(b, a)
        assertEquals(RED to RED, b.color to a.color)
    }

    @Test fun afterAnUpdateTheUsersOwnChoiceIsNewer() {
        val a = device("aaa", pc = true)
        val b = device("bbb").apply { knowsColors = false }
        a.color = RED
        sync(a, b)
        b.knowsColors = true
        b.color = BLUE
        b.restart()
        sync(b, a)
        assertEquals(BLUE to BLUE, b.color to a.color)
    }

    @Test fun deletedProfileTakesItsColourAndTheKeptOneComesBackWithIt() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.color = RED
        sync(a, b)
        a.removeProfile("p1")
        sync(a)
        assertTrue(a.inCloud()!!.deleted)
        // The user hasn't answered yet.
        sync(b)
        b.restart()
        sync(b)
        assertEquals(listOf("profile/p1"), b.engine.deletedElsewhere("profile/"))
        assertEquals(RED, b.color)
        // "Оставить", as SyncHub.answer does.
        for (key in CommonRecords.OF_PROFILE) b.engine.restore(key + "p1")
        sync(b, a)
        assertEquals(RED to RED, b.color to a.color)
        // "Удалить".
        a.removeProfile("p1")
        sync(a, b)
        b.removeProfile("p1")
        sync(b, a)
        assertNull(a.profile("p1"))
        assertTrue(b.inCloud()!!.deleted)
    }

    @Test fun colourChosenBeforeTheAnswerIsKept() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        a.color = RED
        sync(a, b)
        a.removeProfile("p1")
        sync(a, b)
        b.color = BLUE
        sync(b)
        for (key in CommonRecords.OF_PROFILE) b.engine.restore(key + "p1")
        sync(b, a)
        assertEquals(BLUE to BLUE, b.color to a.color)
    }

    @Test fun badValueChangesNothingAndStaysAsItIs() {
        val a = device("aaa", pc = true)
        val b = device("bbb")
        b.color = RED
        sync(b, a)
        a.color = "зелёный"
        sync(a, b, b)
        assertEquals(RED, b.color)
        assertEquals("\"зелёный\"", b.inCloud()!!.value)
        a.color = BLUE
        sync(a, b)
        assertEquals(BLUE, b.color)
    }

    private val all = Profiles.fromJson(JSONObject()).let { it.copy(items = it.items + ProfileInfo("p1", "Работа", color = RED)) }

    @Test fun strangeRecordsAreSkippedAndAnUnknownProfileIsWaitedFor() {
        fun check(key: String, value: String?, done: Boolean, color: String? = RED, alive: Boolean = true) {
            val new = CommonRecords.applyColors(all, mapOf(key to value)) { if (alive) "{}" else null }
            assertEquals("$key $value", color, new.of("p1")!!.color)
            assertEquals("$key $value", done, CommonRecords.isDone(new, key, value))
        }
        for (bad in listOf("\"red\"", "\"#12345\"", "\"#1234567\"", "\"#GG0000\"", "5", "{}", "null", "\"\"")) check(KEY, bad, done = true)
        check(KEY, "\"#00ff00\"", done = true, color = "#00FF00")
        check(KEY, null, done = true, color = null)
        check(KEY, null, done = true, alive = false)
        // Such a profile will never be.
        check("pcolor/../p1", "\"#00FF00\"", done = true)
        // This one may still come.
        check("pcolor/p9", "\"#00FF00\"", done = false)
        check("pcolor/p9", null, done = true)
        // Deleted here, its cookies go at the next start: until then it can't come back, and its colour waits with it.
        assertTrue(CommonRecords.waits(all.copy(deleted = setOf("p9")), "pcolor/p9"))
        assertFalse(CommonRecords.waits(all, "pcolor/p9"))
    }

    @Test fun theDefaultProfileHasAColourToo() {
        val new = CommonRecords.applyColors(all, mapOf("pcolor/default" to "\"$BLUE\"")) { null }
        assertEquals(BLUE, new.of("default")!!.color)
        assertNotNull(CommonRecords.capture(com.lokal.browser.data.Settings(), new)["pcolor/default"])
        assertTrue(CommonRecords.supports("pcolor/default"))
    }

    private companion object {
        const val RED = "#FF0000"
        const val BLUE = "#0000FF"
        const val KEY = "pcolor/p1"
    }
}

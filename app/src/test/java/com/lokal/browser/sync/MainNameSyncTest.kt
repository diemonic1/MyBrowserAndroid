package com.lokal.browser.sync

import com.lokal.browser.data.MainName
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.Settings
import com.lokal.browser.l10n.L
import com.lokal.browser.l10n.Russian
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The name of the main profile between devices with different languages and versions (SYNC.md, 5.1; PC UnitTests/MainNameTests.cs). */
class MainNameSyncTest {
    @get:Rule val russian = Russian()
    private val cloud = TestCloud()
    private val clock = TestDevice.Clock()

    /** A device whose app has [language]; [old] — 1.0.139 or a PC 2.0.181 and earlier: it shows the name as it is written. */
    private inner class Phone(id: String, val language: String, val old: Boolean = false, pc: Boolean = false, name: String? = null) {
        val device = TestDevice(cloud, id, pc, clock).apply {
            knowsTypedNames = !old
            changeProfile(MAIN) { it.copy(storedName = name ?: if (language == "ru") "Основной" else "Main", createdUtc = "2026-01-01T00:00:00Z") }
        }
        val main get() = device.profile(MAIN)!!
        val shown get() = if (old) main.storedName else speaking(language) { main.name }
        fun rename(name: String) = device.changeProfile(MAIN) { if (old) it.copy(storedName = name) else speaking(language) { MainName.rename(it, name) } }
        fun inCloud(key: String = TYPED) = device.published("c", key)
    }

    private fun <T> speaking(language: String, action: () -> T): T { L.choose(language); return try { action() } finally { L.choose("ru") } }
    private fun sync(vararg all: Phone) = all.forEach { it.device.sync(true) }
    private fun rounds(vararg all: Phone) = repeat(3) { sync(*all) }

    /** They have all agreed: nobody writes anything more, not even after a restart. */
    private fun quiet(vararg all: Phone) {
        rounds(*all)
        cloud.written.clear()
        rounds(*all)
        all.forEach { it.device.restart() }
        rounds(*all)
        assertEquals(emptyList<String>(), cloud.written)
    }

    @Test fun wordsAreThoseOfTheTexts() {
        for (language in listOf("ru", "en")) assertTrue(speaking(language) { L.t("profiles.default_name") } in MainName.WORDS)
        assertEquals(listOf("Основной", "Main", "Main"), listOf("Основной", "Main", "Ana").map(MainName::first))
        assertEquals("Main", speaking("en") { Profiles.fromJson(JSONObject()).items[0].storedName })
    }

    /** The file of an earlier version is read and written back as it was, whatever the language. */
    @Test fun theFileStaysAsItWas() {
        val old = """{"Items":[{"Id":"default","Name":"Основной","NotifyInBackground":true,"CreatedUtc":"2026-01-01T00:00:00Z","Color":"#FF0000"}],"Last":"default","Deleted":[]}"""
        speaking("en") {
            val all = Profiles.fromJson(JSONObject(old))
            assertEquals("Main", all.items[0].name)
            assertTrue(JsonText.same(old, all.toJson().toString()))
            assertNull(CommonRecords.capture(Settings(), all)[TYPED])
            val typed = all.change(MAIN) { MainName.rename(it, "Основной") }
            assertEquals("Основной", Profiles.fromJson(JSONObject(typed.toJson().toString())).items[0].name)
            assertEquals("\"Основной\"", CommonRecords.capture(Settings(), typed)[TYPED])
        }
    }

    @Test fun typingWhatIsShownIsNotAnEditAndOtherProfilesAreAsNamed() {
        val main = ProfileInfo(MAIN, "Основной")
        assertEquals(main, speaking("en") { MainName.rename(main, "Main") })
        val other = MainName.rename(ProfileInfo("p1", "Main"), "Основной")
        assertEquals("Основной" to null, speaking("en") { other.name } to other.typedName)
    }

    /** A fresh device joins: everyone sees the name in their own language, the word of the first stays in the cloud. */
    @Test fun untouchedNameIsInTheLanguageOfEachDevice() {
        for ((one, two) in listOf("ru" to "en", "en" to "ru", "ru" to "ru", "en" to "en")) for ((oldOne, oldTwo) in listOf(false to false, true to false, false to true)) for (swap in listOf(false, true)) {
            cloud.files.clear()
            val a = Phone(if (swap) "bbb" else "aaa", one, oldOne, pc = true)
            val b = Phone(if (swap) "aaa" else "bbb", two, oldTwo)
            val word = a.main.storedName
            sync(a, b)
            quiet(a, b)
            fun default(language: String) = if (language == "ru") "Основной" else "Main"
            assertEquals("$one $two $oldOne $oldTwo $swap", (if (oldOne) word else default(one)) to (if (oldTwo) word else default(two)), a.shown to b.shown)
            assertEquals(word to word, a.main.storedName to b.main.storedName)
            assertNull(a.inCloud()); assertNull(b.inCloud())
        }
    }

    /** Both have been synced by earlier versions and are updated in any order: nothing changes and nothing is sent. */
    @Test fun anUpdateChangesNothing() {
        for (name in listOf("Основной", "Main", "Home")) for (first in 0..1) {
            cloud.files.clear()
            val all = listOf(Phone("aaa", "ru", old = true, pc = true, name = name), Phone("bbb", "ru", old = true, name = name))
            quiet(*all.toTypedArray())
            for (p in listOf(all[first], all[1 - first])) {
                p.device.knowsTypedNames = true
                p.device.restart()
                rounds(*all.toTypedArray())
            }
            assertEquals(emptyList<String>(), cloud.written)
            assertEquals(listOf(name, name), all.map { it.main.storedName })
            if (name != "Main") assertEquals(listOf(name, name), all.map { it.main.name })
        }
    }

    @Test fun typedNameComesToEveryone() {
        val a = Phone("aaa", "ru", pc = true)
        val b = Phone("bbb", "en")
        rounds(a, b)
        for (name in listOf("Main", "Home", "Основной", "Main", "Work")) {
            (if (name == "Home" || name == "Основной") b else a).rename(name)
            quiet(a, b)
            assertEquals(name to name, a.shown to b.shown)
        }
    }

    @Test fun theLaterOfTwoOfflineRenamesWins() {
        for ((first, second) in listOf("Home" to "Work", "Main" to "Home", "Home" to "Main")) {
            cloud.files.clear()
            val a = Phone("aaa", "ru", pc = true)
            val b = Phone("bbb", "ru")
            rounds(a, b)
            val before = HashMap(cloud.files)
            a.rename(first)
            sync(a)
            val sent = cloud.files.filterKeys { "/aaa/" in it }
            for (key in sent.keys) cloud.files[key] = before.getValue(key) // the other one hasn't seen it yet
            b.rename(second)
            sync(b)
            cloud.files.putAll(sent)
            quiet(b, a)
            assertEquals(second to second, a.shown to b.shown)
        }
    }

    @Test fun joiningATypedNameBeatsAnUntouchedOne() {
        for ((there, here, expected) in listOf(Triple("Home", null, "Home"), Triple(null, "Home", "Home"), Triple("Work", "Home", "Work"), Triple("Main", null, "Main"), Triple(null, "Main", "Main"), Triple("Main", "Home", "Main")))
            for ((one, two) in listOf("aaa" to "bbb", "bbb" to "aaa")) {
                cloud.files.clear()
                val a = Phone(one, "ru", pc = true)
                val b = Phone(two, "ru")
                a.device.changeProfile(MAIN) { it.copy(notifyInBackground = true) }
                there?.let(a::rename)
                here?.let(b::rename)
                sync(a, b)
                quiet(a, b)
                assertEquals("$there $here $one", expected to expected, a.shown to b.shown)
                assertTrue("the rest is the cloud's", a.main.notifyInBackground && b.main.notifyInBackground)
            }
    }

    /** Two devices were connected to an empty cloud without seeing each other. */
    @Test fun untouchedNameSentLaterDoesNotRename() {
        val a = Phone("aaa", "ru", name = "Home")
        val b = Phone("bbb", "en")
        sync(a)
        val sent = HashMap(cloud.files)
        cloud.files.clear()
        sync(b)
        cloud.files.putAll(sent)
        quiet(a, b)
        assertEquals("Home" to "Home", a.shown to b.shown)
    }

    @Test fun oldDevicePassesTheRecordOnAndSeesAnOrdinaryName() {
        val a = Phone("aaa", "ru", pc = true)
        val old = Phone("bbb", "ru", old = true)
        rounds(old, a)
        a.rename("Main")
        sync(a)
        val made = a.inCloud()!!
        rounds(old)
        assertEquals("Main", old.shown)
        old.device.changeProfile(MAIN) { it.copy(notifyInBackground = true) }
        sync(old)
        old.device.restart()
        sync(old)
        val passed = old.inCloud()!!
        assertEquals(listOf(made.value, made.time, made.device, false), listOf(passed.value, passed.time, passed.device, passed.deleted))
        // The new one sees only the folder of the old one.
        cloud.files.keys.removeAll { "/aaa/" in it }
        val c = Phone("ccc", "ru")
        sync(c)
        assertEquals("Main", c.shown)
        old.rename("Home")
        quiet(old, a, c)
        assertEquals(listOf("Home", "Home", "Home"), listOf(a.shown, old.shown, c.shown))
    }

    @Test fun afterAnUpdateTheWaitingRecordIsTaken() {
        val a = Phone("aaa", "ru", pc = true)
        val b = Phone("bbb", "ru", old = true)
        rounds(a, b)
        a.rename("Main")
        rounds(a, b)
        b.device.knowsTypedNames = true
        b.device.restart()
        quiet(b, a)
        assertEquals("Main", b.main.name)
    }

    @Test fun strangeRecordsChangeNothing() {
        val all = Profiles(listOf(ProfileInfo(MAIN, "Main", typedName = "Main")))
        for (bad in listOf("5", "{}", "[]", "null")) assertEquals(all, CommonRecords.apply(all, mapOf(TYPED to bad)))
        assertTrue(CommonRecords.supports(TYPED) && CommonRecords.isDone(all, TYPED, "5"))
        assertFalse(CommonRecords.supports("pname/p1"))
    }

    private companion object {
        const val MAIN = ProfileInfo.DEFAULT_ID
        const val TYPED = "pname/default"
    }
}

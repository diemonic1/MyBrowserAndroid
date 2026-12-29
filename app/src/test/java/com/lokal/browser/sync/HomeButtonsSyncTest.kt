package com.lokal.browser.sync

import com.lokal.browser.data.HomeButton
import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Buttons of the main screen travel between phones, through the PC too, which has none (SYNC.md, 5.2). */
class HomeButtonsSyncTest {
    @get:Rule val russian = Russian()
    private val cloud = TestCloud()
    private val clock = TestDevice.Clock()
    private fun phone(id: String) = TestDevice(cloud, id, pc = false, clock)
    private fun pc() = TestDevice(cloud, "ppp", pc = true, clock)
    private fun button(id: String, name: String = id) = HomeButton(id, "https://$name.ru/", name)
    private fun settle(vararg devices: TestDevice) = repeat(3) { devices.forEach { it.sync(force = true) } }
    private fun names(d: TestDevice) = d.buttons().joinToString(" ") { it.name }

    private fun assertQuiet(vararg devices: TestDevice) {
        val before = devices.map { it.writes() }
        cloud.written.clear()
        for (d in devices) repeat(2) { d.sync(force = true) }
        assertEquals(emptyList<String>(), cloud.written)
        assertEquals(before, devices.map { it.writes() })
    }

    @Test fun aNewPhoneGetsButtonsAndTheirOrder() {
        val a = phone("aaa")
        a.setButtons(listOf(button("3", "mail"), button("1", "maps"), button("2", "news")))
        a.sync()
        val b = phone("bbb")
        settle(b, a)
        assertEquals("mail maps news", names(b))
        assertEquals(a.buttons(), b.buttons())
        assertQuiet(a, b)
        a.restart(); b.restart()
        assertQuiet(a, b)
    }

    @Test fun everyEditTravels() {
        val a = phone("aaa"); val b = phone("bbb")
        a.setButtons(listOf(button("1", "one"), button("2", "two"), button("3", "three")))
        settle(a, b)
        b.setButtons(listOf(button("3", "three"), HomeButton("1", "https://other.ru/", "other")))
        settle(b, a)
        assertEquals("three other", names(a))
        assertEquals("https://other.ru/", a.buttons()[1].url)
        b.setButtons(emptyList())
        settle(b, a)
        assertTrue(a.buttons().isEmpty())
        assertQuiet(a, b)
    }

    @Test fun addedOnBothAtOnceNothingIsLost() {
        val a = phone("aaa"); val b = phone("bbb")
        a.setButtons(listOf(button("1", "one")))
        settle(a, b)
        a.setButtons(a.buttons() + button("5", "five"))
        b.setButtons(listOf(button("4", "four")) + b.buttons())
        settle(a, b)
        assertEquals(setOf("one", "four", "five"), a.buttons().map { it.name }.toSet())
        assertEquals(a.buttons(), b.buttons())
        assertQuiet(a, b)
    }

    @Test fun theSameButtonsSetUpAgainAreNotDoubled() {
        val a = phone("aaa"); val b = phone("bbb")
        a.setButtons(listOf(button("1", "one"), button("2", "two")))
        a.sync()
        b.setButtons(listOf(button("x", "two"), button("y", "own"), button("z", "one")))
        settle(b, a)
        assertEquals(setOf("1", "2", "y"), b.buttons().map { it.id }.toSet())
        assertEquals(a.buttons(), b.buttons())
        assertQuiet(a, b)
    }

    @Test fun thePcAndAnOlderPhoneOnlyPassThemOn() {
        val a = phone("aaa"); val pc = pc(); val old = phone("old").apply { knowsButtons = false }
        a.setButtons(listOf(button("1", "one"), button("2", "two")))
        a.link("x")
        settle(a, pc, old)
        pc.link("y"); old.link("z")
        settle(pc, old, a)
        assertEquals("one two", names(a))
        for (d in listOf(pc, old)) assertNotNull(d.published("p-default", "hb/1")!!.value)
        // The phone is gone together with its folder: a new one gets them from the PC.
        cloud.files.keys.filter { "/aaa/" in it || "/old/" in it }.forEach(cloud.files::remove)
        val new = phone("nnn")
        settle(new, pc)
        assertEquals("one two", names(new))
        // The older version has been updated: what it kept is shown, not deleted.
        old.knowsButtons = true
        old.restart()
        settle(old, new, pc)
        assertEquals("one two", names(old))
        assertEquals("one two", names(new))
    }

    @Test fun aButtonMovedDuringThePassIsKept() {
        val a = phone("aaa"); val b = phone("bbb")
        a.setButtons(listOf(button("1", "one"), button("2", "two")))
        settle(a, b)
        a.setButtons(a.buttons() + button("3", "three"))
        a.sync()
        b.meanwhile = { b.setButtons(b.buttons() + button("4", "four")) }
        settle(b, a)
        assertEquals(setOf("1", "2", "3", "4"), b.buttons().map { it.id }.toSet())
        assertEquals(a.buttons(), b.buttons())
    }
}

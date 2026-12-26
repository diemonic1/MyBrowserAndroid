package com.lokal.browser.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The colour counted from the id against the PC's examples — SyncVectorsTest; on several devices — ProfileColorSyncTest. */
class ProfileColorTest {
    @Test fun chosenColourGoesBeforeTheCountedOne() {
        val p = ProfileInfo("p1", "Работа")
        assertEquals(ProfileColor.default("p1"), ProfileColor.of(p))
        assertEquals("#FF0000", ProfileColor.of(p.copy(color = "#ff0000")))
        assertEquals(ProfileColor.default("p1"), ProfileColor.of(p.copy(color = "red")))
        for (bad in listOf(null, "", "red", "#12345", "#1234567", "#GG0000", "#FF0000\n", "FF0000")) assertNull(bad, ProfileColor.normal(bad))
    }

    @Test fun theLetterCanBeSeen() {
        for (c in ProfileColor.PALETTE) assertFalse(c, ProfileColor.needsDarkLetter(c))
        for (c in listOf("#FFFFFF", "#FFFF00", "#C0C0C0", "#00FF80")) assertTrue(c, ProfileColor.needsDarkLetter(c))
        for (c in listOf("#000000", "#0000FF", "#FF0000", "#A0A0A0")) assertFalse(c, ProfileColor.needsDarkLetter(c))
    }

    /** Otherwise "Сохранить" without a move would change the colour. */
    @Test fun thePaletteGivesBackTheSameColour() {
        val random = Random(1)
        val all = ProfileColor.PALETTE + listOf("#000000", "#FFFFFF", "#808080", "#010000", "#FEFFFF") + List(20_000) { "#%06X".format(random.nextInt(0x1000000)) }
        for (c in all) assertEquals(c, Hsv.of(c).toColor())
    }

    @Test fun edgesOfThePalette() {
        assertEquals("#FF0000", Hsv(0f, 1f, 1f).toColor())
        assertEquals("#FF0000", Hsv(360f, 1f, 1f).toColor())
        assertEquals("#00FF00", Hsv(120f, 1f, 1f).toColor())
        assertEquals("#0000FF", Hsv(240f, 1f, 1f).toColor())
        assertEquals("#FFFFFF", Hsv(200f, 0f, 1f).toColor())
        assertEquals("#000000", Hsv(200f, 1f, 0f).toColor())
    }
}

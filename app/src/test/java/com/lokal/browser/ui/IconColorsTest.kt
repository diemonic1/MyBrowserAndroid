package com.lokal.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconColorsTest {
    private fun picture(vararg parts: Pair<Long, Int>) = parts.flatMap { (c, n) -> List(n) { c.toInt() } }.toIntArray()
    private fun red(c: Int) = c shr 16 and 255
    private fun green(c: Int) = c shr 8 and 255
    private fun blue(c: Int) = c and 255

    @Test fun greyIconsAreNeutral() {
        assertEquals(IconColors.NEUTRAL, IconColors.calm(picture(0xFFFFFFFF to 60, 0xFF000000 to 40, 0xFF808388 to 20)))
        assertEquals(IconColors.NEUTRAL, IconColors.calm(IntArray(100)))
        assertEquals(IconColors.NEUTRAL, IconColors.calm(IntArray(0)))
        // Clear red under a transparent edge isn't seen.
        assertEquals(IconColors.NEUTRAL, IconColors.calm(picture(0x20FF0000L to 90, 0xFFFFFFFF to 10)))
    }

    @Test fun theMainColourWins() {
        val youtube = IconColors.calm(picture(0xFFFFFFFF to 60, 0xFFFF0000 to 38, 0xFF0000FF to 5))
        assertTrue(red(youtube) > 2 * green(youtube) && red(youtube) > 2 * blue(youtube))
        val telegram = IconColors.calm(picture(0xFF29A9EB to 70, 0xFFFFFFFF to 30))
        assertTrue(blue(telegram) > green(telegram) && green(telegram) > red(telegram))
        assertNotEquals(youtube, telegram)
        // Red lies on both sides of the beginning of the circle.
        val reds = IconColors.calm(picture(0xFFE01010 to 20, 0xFFE01014 to 20, 0xFF10B010 to 25))
        assertTrue(red(reds) > green(reds))
    }

    @Test fun aWhiteSignNeedsADarkCircle() {
        assertTrue(IconColors.isWhite(picture(0x00000000L to 60, 0xFFFFFFFF to 40)))
        // A white square with a sign is seen by itself, a black sign is seen on white.
        assertFalse(IconColors.isWhite(picture(0xFFFFFFFF to 95, 0xFF000000 to 5)))
        assertFalse(IconColors.isWhite(picture(0x00000000L to 60, 0xFF000000 to 40)))
        assertFalse(IconColors.isWhite(IntArray(10)))
    }

    @Test fun whiteTextIsReadableOnAnyOfThem() {
        for (h in 0 until 360 step 7) for (v in listOf(0.3f, 0.6f, 1f)) {
            fun part(shift: Int) = ((1 - (kotlin.math.abs((h / 60f + shift) % 6 - 3) - 1).coerceIn(0f, 1f)) * v * 255).toInt()
            val bright = (255 shl 24) or (part(0) shl 16) or (part(4) shl 8) or part(2)
            val c = IconColors.calm(IntArray(50) { bright })
            assertEquals(255, c ushr 24)
            val contrast = 1.05f / (IconColors.luminance(c) + 0.05f)
            assertTrue("%08x -> %08x: $contrast".format(bright, c), contrast >= 4.4f && contrast < 12f)
        }
    }
}

package com.lokal.browser.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.Random

class PageShotTest {
    @Test fun `the file is named by the time, as on the PC`() {
        val taken = Calendar.getInstance().apply { set(2026, 11, 5, 3, 21, 9) }.time
        assertEquals("05.12.2026 - 03h21m09s.png", PageShot(emptyList(), 1, 1, false, taken).fileName)
    }

    @Test fun `an ordinary page is taken as it is`() = assertEquals(ShotPlan(20_000, 1f, 1080, 20_000, false), ShotPlan.of(1080, 20_000, 3f))

    @Test fun `a long page is made smaller, an endless one is cut`() {
        val long = ShotPlan.of(1080, 120_000, 3f)
        assertFalse(long.cut)
        assertTrue(long.scale < 1 && long.width.toLong() * long.height <= ShotPlan.MAX_PIXELS && long.height <= ShotPlan.MAX_HEIGHT)
        val endless = ShotPlan.of(1080, 5_000_000, 3f)
        assertTrue(endless.cut)
        assertEquals(150_000, endless.source)
    }

    /** `javax.imageio` isn't seen from these tests, so the file is read by hand. */
    @Test fun `a png holds the same pixels`() {
        val random = Random(1)
        val rows = List(300) { IntArray(70) { random.nextInt() or (0xFF shl 24) } }
        val file = ByteArrayOutputStream().also { out -> PngWriter(out, 70, 300).use { png -> rows.forEach(png::row) } }.toByteArray()
        val data = java.io.DataInputStream(ByteArrayInputStream(file)).apply { skipBytes(8) }
        val packed = ByteArrayOutputStream()
        var last = ""
        while (data.available() > 0) {
            val body = ByteArray(data.readInt())
            val name = ByteArray(4).also(data::readFully)
            data.readFully(body)
            assertEquals(java.util.zip.CRC32().apply { update(name); update(body) }.value.toInt(), data.readInt())
            last = String(name)
            if (last == "IDAT") packed.write(body)
        }
        assertEquals("IEND", last)
        val raw = java.util.zip.InflaterInputStream(ByteArrayInputStream(packed.toByteArray())).readBytes()
        assertEquals(300 * (1 + 70 * 3), raw.size)
        val above = ByteArray(210)
        rows.forEachIndexed { y, row ->
            val at = y * 211
            assertEquals(2, raw[at].toInt())
            for (i in 0 until 210) above[i] = (above[i] + raw[at + 1 + i]).toByte()
            row.forEachIndexed { x, c -> assertEquals(c and 0xFFFFFF, (above[x * 3].toInt() and 255 shl 16) or (above[x * 3 + 1].toInt() and 255 shl 8) or (above[x * 3 + 2].toInt() and 255)) }
        }
    }
}

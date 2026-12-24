package com.lokal.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGridTest {
    private fun grid(count: Int, columns: Int = 4) = HomeGrid(count, columns, 100f, 150f, 200f, 1700f)

    @Test fun usuallyAllRowsAreAboveTheScreen() {
        for (n in listOf(0, 1, 4, 50)) {
            assertEquals(0f, grid(n).closed)
            assertTrue(grid(n).canOpen)
        }
        assertEquals(350f, grid(1).open)
    }

    @Test fun lightnessUnderTheClock() {
        // The upper half is white; on a screen twice as wide only the middle half of the height is seen.
        val p = IntArray(100) { if (it < 50) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        assertEquals(1f, Blur.lightAt(p, 10, 100, 100, 0f, 30f), 0.001f)
        assertEquals(0f, Blur.lightAt(p, 10, 100, 100, 60f, 90f), 0.001f)
        assertEquals(1f, Blur.lightAt(p, 10, 200, 100, 0f, 40f), 0.001f)
        assertEquals(0f, Blur.lightAt(p, 10, 200, 100, 55f, 100f), 0.001f)
    }

    @Test fun rowsGrowUpwards() {
        val g = grid(5)
        assertEquals(2, g.rows)
        assertEquals(0f to -150f, g.x(0) to g.y(0))
        assertEquals(300f to -150f, g.x(3) to g.y(3))
        assertEquals(0f to -300f, g.x(4) to g.y(4))
    }

    @Test fun fewRowsOpenUntilAllAreSeen() {
        val g = grid(9)
        assertEquals(650f, g.open)
        assertEquals(g.open, g.last)
    }

    @Test fun manyRowsStandOnThePanelAndScroll() {
        val g = grid(50)
        assertEquals(1700f, g.open)
        assertEquals(200f + 13 * 150f, g.last)
        assertNull(g.settle(1750f, 5000f))
    }

    @Test fun settles() {
        val g = grid(50)
        assertEquals(g.closed, g.settle(400f, 0f))
        assertEquals(g.open, g.settle(1200f, 0f))
        assertEquals(g.open, g.settle(400f, 900f))
        assertEquals(g.closed, g.settle(1200f, -900f))
    }

    @Test fun theWayUpOpensTabs() {
        assertTrue(HomeGrid.opensTabs(300f, 0f, 3f))
        assertTrue(HomeGrid.opensTabs(100f, -2000f, 3f))
        // A touch, a short slow move, and one taken back.
        assertEquals(false, HomeGrid.opensTabs(40f, -2000f, 3f))
        assertEquals(false, HomeGrid.opensTabs(200f, 0f, 3f))
        assertEquals(false, HomeGrid.opensTabs(600f, 1500f, 3f))
    }

    @Test fun findsThePlaceUnderTheFinger() {
        val g = grid(9)
        for (i in 0 until 9) assertEquals(i, g.indexAt(g.x(i) + 50, -g.y(i) - 75))
        assertEquals(8, g.indexAt(350f, 440f))
        assertEquals(0, g.indexAt(-20f, -20f))
        assertTrue(grid(0).indexAt(0f, 0f) == 0)
    }

    @Test fun blurKeepsTheBrightness() {
        val p = IntArray(100) { 0xFF102030.toInt() }
        Blur.box(p, 10, 10, 2)
        assertTrue(p.all { it == 0xFF102030.toInt() })
        p[55] = 0xFFFFFFFF.toInt()
        Blur.box(p, 10, 10, 1)
        assertTrue(p[44] and 255 > 0x30 && p[55] and 255 < 255)
        assertEquals(0x30, p[0] and 255)
    }

    @Test fun lightnessOfTheTop() {
        val p = IntArray(100) { if (it < 10) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        assertEquals(1f, Blur.light(p, 10), 0.001f)
        assertEquals(0.5f, Blur.light(p, 20), 0.001f)
        assertEquals(0f, Blur.light(IntArray(0), 5), 0f)
    }
}

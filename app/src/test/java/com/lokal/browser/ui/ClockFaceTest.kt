package com.lokal.browser.ui

import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime

class ClockFaceTest {
    @get:Rule val russian = Russian()
    private val at = LocalDateTime.of(2026, 12, 24, 0, 5, 59, 250_000_000)

    @Test fun saysTheTimeAndTheDate() {
        assertEquals("00:05", ClockFace.time(at))
        assertEquals("23:51", ClockFace.time(at.withHour(23).withMinute(51)))
        assertEquals("четверг, 24 декабря", ClockFace.date(at))
        assertEquals(750L, ClockFace.untilNext(at))
        assertEquals(60_000L, ClockFace.untilNext(at.withSecond(0).withNano(0)))
    }

    @Test fun inkIsSeenOverThePicture() {
        assertTrue(ClockFace.isDark(0.75f, 0.6f, 0.4f))
        assertFalse(ClockFace.isDark(0.2f, 0.6f, 0.4f))
    }
}

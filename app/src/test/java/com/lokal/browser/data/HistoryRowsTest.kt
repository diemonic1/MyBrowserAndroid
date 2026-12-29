package com.lokal.browser.data

import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class HistoryRowsTest {
    @get:Rule val russian = Russian()
    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 12, 23)
    private fun at(id: String, day: LocalDate, hour: Int, minute: Int = 0) =
        HistoryEntry(id, "https://site.ru/$id", "Page $id", LocalDateTime.of(day.year, day.month, day.dayOfMonth, hour, minute).atZone(zone).toInstant().toEpochMilli())

    @Test fun underTheirDays() {
        val yesterday = today.minusDays(1)
        val rows = History.rows(listOf(at("a", today, 0), at("b", yesterday, 23, 59), at("c", yesterday, 0), at("d", LocalDate.of(2025, 5, 9), 12)), zone, today)
        assertEquals(
            listOf("Сегодня", "a", "Вчера", "b", "c", "9 мая 2025", "d"),
            rows.map { if (it is History.Day) it.text else it.key },
        )
        assertEquals("21 декабря, понедельник", History.dayText(LocalDate.of(2026, 12, 21), today))
    }

    @Test fun keysAreUniqueEvenIfTheClockWasMoved() {
        val rows = History.rows(listOf(at("a", today, 5), at("b", today.minusDays(3), 5), at("c", today, 4)), zone, today)
        assertEquals(6, rows.size)
        assertEquals(6, rows.map { it.key }.toSet().size)
    }

    @Test fun clearedForAPeriod() {
        val now = 1_000_000_000_000L
        val hour = 3_600_000L
        val items = listOf("new" to -1L, "hour" to 1L, "day" to 23 * hour, "week" to 6 * 24 * hour, "old" to 8 * 24 * hour).map { (id, ago) -> HistoryEntry(id, "https://site.ru/$id", id, now - ago) }
        fun left(period: HistoryPeriod) = History.without(items, period, now).map { it.id }
        assertEquals(listOf("day", "week", "old"), left(HistoryPeriod.Hour))
        assertEquals(listOf("week", "old"), left(HistoryPeriod.Day))
        assertEquals(listOf("old"), left(HistoryPeriod.Week))
        assertEquals(emptyList<String>(), left(HistoryPeriod.All))
    }

    @Test fun search() {
        val items = listOf(at("one", today, 5), at("two", today, 4))
        assertEquals(listOf("two"), History.search(items, "TWO page").map { it.id })
        assertEquals(2, History.search(items, " ").size)
        assertEquals(0, History.search(items, "three").size)
    }
}

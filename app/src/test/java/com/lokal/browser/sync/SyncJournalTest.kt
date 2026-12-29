package com.lokal.browser.sync

import com.lokal.browser.l10n.Russian
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class SyncJournalTest {
    @get:Rule val russian = Russian()
    private val report = SyncReport(mapOf(SyncKind.Bookmarks to 2, SyncKind.Settings to 1), mapOf("PC" to mapOf(SyncKind.Tabs to 7)))

    @Test fun kindsOfRecords() {
        // The order of a folder changes with its bookmark, but alone it is a change too.
        assertEquals(mapOf(SyncKind.Bookmarks to 1), SyncKind.count(listOf("bm/a", "bmo/", "bmo/b")))
        assertEquals(mapOf(SyncKind.Bookmarks to 1), SyncKind.count(listOf("bmo/")))
        assertEquals(
            mapOf(SyncKind.Settings to 1, SyncKind.Profiles to 3, SyncKind.Extensions to 1, SyncKind.Sites to 1, SyncKind.Icons to 1, SyncKind.StartPage to 1, SyncKind.History to 1, SyncKind.Other to 1),
            SyncKind.count(listOf("ui/A", "profile/x", "pcolor/x", "avatar/x", "ext/x", "site/x", "sites", "f/tab-icons/x", "f/tablo/x", "h/1", "new/1")),
        )
    }

    @Test fun words() {
        assertEquals(listOf("Отправлено: закладки — 2, настройки — 1", "Получено с «PC»: вкладки — 7"), report.lines())
        assertEquals(listOf("Закрыто вкладок по просьбе другого устройства: 1", "Ошибка: No connection"), SyncReport(closed = 1, error = "No connection").lines())
    }

    @Test fun keepsTheLastOnesAndNothingEmpty() {
        val all = (1..60).fold(emptyList<JournalEntry>()) { l, n -> SyncJournal.add(l, JournalEntry(n.toLong(), report)) }
        assertEquals(SyncJournal.MAX, all.size)
        assertEquals(60L, all.first().at)
        assertSame(all, SyncJournal.add(all, JournalEntry(61, SyncReport())))
        assertEquals(all, SyncJournal.fromJson(JSONObject(SyncJournal.toJson(all).toString())))
        val failed = listOf(JournalEntry(1, SyncReport(closed = 2, error = "x")))
        assertEquals(failed, SyncJournal.fromJson(JSONObject(SyncJournal.toJson(failed).toString())))
    }
}

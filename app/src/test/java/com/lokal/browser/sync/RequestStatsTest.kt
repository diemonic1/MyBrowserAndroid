package com.lokal.browser.sync

import com.lokal.browser.l10n.Russian
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class RequestStatsTest {
    @get:Rule val russian = Russian()
    private var month = "2026-12"
    private val stats = RequestStats { month }
    private fun saved(s: RequestStats) = JSONObject(s.toSave()!!.toString())

    @Test fun countsAllDevicesByKind() {
        repeat(3) { stats.count("GET") }
        stats.count("PUT")
        stats.received("pc", "PC", RequestCounts("2026-12", mapOf("GET" to 10, "PATCH" to 2, "HEAD" to 1)))
        val devices = stats.devices("Phone")
        assertEquals(listOf("Phone", "PC"), devices.map { it.name })
        assertEquals(listOf("GET" to 13L, "PUT" to 1L, "POST" to 0L, "DELETE" to 0L, "Прочие" to 3L), RequestStats.byKind(devices.map { it.requests }))
    }

    @Test fun newMonthBeginsFromZero() {
        stats.count("GET")
        stats.received("pc", "PC", RequestCounts("2026-12", mapOf("GET" to 10)))
        month = "2027-01"
        assertEquals(listOf(DeviceRequests("Me", RequestCounts("2027-01", emptyMap()))), stats.devices("Me"))
        // The other one hasn't sent anything since then.
        stats.received("pc", "PC", RequestCounts("2026-12", mapOf("GET" to 12)))
        assertEquals(1, stats.devices("Me").size)
        stats.received("pc", "PC", RequestCounts("2027-01", mapOf("GET" to 1)))
        assertEquals(1L, stats.devices("Me")[1].requests.total)
    }

    @Test fun livesThroughARestart() {
        stats.count("GET")
        stats.received("pc", "PC", RequestCounts("2026-12", mapOf("PUT" to 5)))
        val file = saved(stats)
        assertNull(stats.toSave())
        val next = RequestStats { month }
        next.count("GET") // before the file is read
        next.load(file)
        assertEquals(mapOf("GET" to 2L), next.own().counts)
        assertEquals(5L, next.devices("Me")[1].requests.total)
        month = "2027-01"
        val later = RequestStats { month }.also { it.load(file) }
        assertEquals(0L, later.devices("Me").sumOf { it.requests.total })
    }

    @Test fun manifestCarriesTheNumbers() {
        val counts = RequestCounts("2026-12", mapOf("GET" to 5, "PUT" to 1))
        assertEquals(counts, SyncManifest.fromJson(SyncManifest("a", "", mapOf("c" to "1"), requests = counts).toJson()).requests)
        assertNull(SyncManifest.fromJson("""{"Format":1,"Name":"old","Files":{}}""").requests)
        // Something odd from the cloud doesn't stop the sync.
        assertNull(SyncManifest.fromJson("""{"Format":1,"Files":{},"Requests":{"Month":5}}""").requests)
        assertNull(SyncManifest.fromJson("""{"Format":1,"Files":{},"Requests":[]}""").requests)
    }
}

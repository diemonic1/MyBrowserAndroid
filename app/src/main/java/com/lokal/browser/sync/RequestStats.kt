package com.lokal.browser.sync

import com.lokal.browser.l10n.L
import org.json.JSONObject
import java.time.YearMonth

/** How many requests to the storage a device has made in a month, by the methods of HTTP. [month] — "2026-12" by its own clock. */
data class RequestCounts(val month: String, val counts: Map<String, Long>) {
    val total: Long get() = counts.values.sum()

    fun toJson(): String = JsonText.of("Month" to JsonText.quote(month), "Counts" to JsonText.of(counts.map { it.key to "${it.value}" }))

    companion object {
        /** Null — an old version or something unreadable: that mustn't stop the sync. */
        fun read(text: String?): RequestCounts? = try {
            text?.let(JsonText::fields)?.let { f ->
                val month = JsonText.string(f["Month"])?.takeIf(MONTH::matches)
                month?.let { RequestCounts(it, JsonText.fields(f["Counts"] ?: "{}").mapNotNull { (k, v) -> JsonText.long(v)?.takeIf { it >= 0 }?.let { n -> k to n } }.toMap()) }
            }
        } catch (_: JsonError) { null }

        private val MONTH = Regex("\\d{4}-\\d{2}")
    }
}

data class DeviceRequests(val name: String, val requests: RequestCounts)

/**
 * Counts requests of the sync (SYNC.md, 4; PC Core/Sync/RequestStats.cs). Our numbers go to the others inside the manifest, so the counting
 * itself asks for nothing. On the first day of a month everything begins from zero. From any thread; tested in RequestStatsTest.
 */
class RequestStats(private val month: () -> String = { YearMonth.now().toString() }) {
    private var own = RequestCounts("", emptyMap())
    /** By the ids of devices; one that has gone stays until the end of the month: its requests were made. */
    private var others = emptyMap<String, DeviceRequests>()
    private var changed = false

    private fun turn() {
        val now = month()
        if (own.month == now) return
        own = RequestCounts(now, emptyMap())
        others = others.filterValues { it.requests.month >= now }
        changed = true
    }

    /** Every attempt, also one that fails. */
    @Synchronized fun count(method: String) {
        turn()
        own = own.copy(counts = own.counts + (method to (own.counts[method] ?: 0) + 1))
        changed = true
    }

    @Synchronized fun own(): RequestCounts { turn(); return own }

    @Synchronized fun received(device: String, name: String, requests: RequestCounts) {
        turn()
        val new = DeviceRequests(name, requests)
        if (requests.month < own.month || others[device] == new) return
        others = others + (device to new)
        changed = true
    }

    /** Of this month, this device first. */
    @Synchronized fun devices(ownName: String): List<DeviceRequests> {
        turn()
        return listOf(DeviceRequests(ownName, own)) + others.values.filter { it.requests.month == own.month }.sortedBy { it.name.lowercase() }
    }

    /** What to write to the disk; null — nothing has changed since the last time. */
    @Synchronized fun toSave(): JSONObject? {
        if (!changed) return null
        changed = false
        fun json(r: RequestCounts) = JSONObject(r.toJson())
        return json(own).put("Devices", JSONObject().also { o -> for ((id, d) in others) o.put(id, json(d.requests).put("Name", d.name)) })
    }

    /** What was counted before the file was read is added to it. */
    @Synchronized fun load(saved: JSONObject) {
        turn()
        RequestCounts.read(saved.toString())?.takeIf { it.month == own.month }?.let { was ->
            own = own.copy(counts = (was.counts.keys + own.counts.keys).associateWith { (was.counts[it] ?: 0) + (own.counts[it] ?: 0) })
        }
        val o = saved.optJSONObject("Devices") ?: return
        others = o.keys().asSequence().toList().mapNotNull { id ->
            val d = o.optJSONObject(id)
            RequestCounts.read(d?.toString())?.takeIf { it.month >= own.month }?.let { id to DeviceRequests(d!!.optString("Name"), it) }
        }.toMap() + others
    }

    companion object {
        const val FILE = "requests.json"
        val METHODS = listOf("GET", "PUT", "POST", "DELETE")
        val OTHER: String get() = L.t("sync.statistics.other_requests")

        /** In the order of showing; methods that aren't in [METHODS] go together. */
        fun byKind(all: List<RequestCounts>): List<Pair<String, Long>> =
            METHODS.map { m -> m to all.sumOf { it.counts[m] ?: 0 } } + (OTHER to all.sumOf { r -> r.counts.filterKeys { it !in METHODS }.values.sum() })
    }
}

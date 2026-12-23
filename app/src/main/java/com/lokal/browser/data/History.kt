package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** A visited page: the sync record `h/<id>` (SYNC.md, 5.2). */
data class HistoryEntry(
    val id: String,
    val url: String,
    val title: String,
    /** Milliseconds, UTC. */
    val time: Long,
    /** The PC app the page was opened in; null — a tab. */
    val siteId: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("u", url).put("t", title).put("d", time).putOpt("s", siteId)

    companion object {
        fun fromJson(id: String, o: JSONObject) =
            HistoryEntry(id, o.optString("u"), o.optString("t"), o.optLong("d"), o.stringOrNull("s"))

        private val random = SecureRandom()

        /** 16 hex digits, as on the PC. */
        fun newId(): String = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    }
}

object History {
    const val FILE = "history.json"
    const val MAX = 5000

    /** The last entries among which the same address isn't repeated, and for how long (PC BrowsingHistory.Record). */
    private const val RECENT = 5
    private const val RECENT_MS = 2 * 60_000L

    /**
     * A page was opened. The same address in a row, or one opened a moment ago (redirects there and back, sites that change
     * the address on the fly), isn't added again: its entry goes to the top.
     */
    fun record(items: List<HistoryEntry>, url: String, title: String, now: Long): List<HistoryEntry> {
        val i = if (items.firstOrNull()?.url == url) 0 else items.take(RECENT).indexOfFirst { it.url == url && now - it.time < RECENT_MS }
        if (i < 0) return (listOf(HistoryEntry(HistoryEntry.newId(), url, title, now)) + items).take(MAX)
        val old = items[i]
        return listOf(old.copy(time = now, title = title.ifEmpty { old.title })) + items.filterIndexed { n, _ -> n != i }
    }

    /** The title comes later than the address. */
    fun updateTitle(items: List<HistoryEntry>, url: String, title: String): List<HistoryEntry> {
        val i = items.take(RECENT).indexOfFirst { it.url == url }
        if (i < 0 || title.isEmpty() || items[i].title == title) return items
        return items.toMutableList().also { it[i] = it[i].copy(title = title) }
    }

    /** Newest first, no more than [MAX]. */
    fun trim(items: List<HistoryEntry>): List<HistoryEntry> =
        items.sortedWith(compareByDescending<HistoryEntry> { it.time }.thenBy { it.id }).take(MAX)

    fun toJson(items: List<HistoryEntry>): JSONObject =
        JSONObject().put("Items", JSONArray(items.map { it.toJson().put("id", it.id) }))

    fun fromJson(o: JSONObject): List<HistoryEntry> =
        trim(o.optJSONArray("Items").objects().filter { it.optString("id").isNotEmpty() }.map { HistoryEntry.fromJson(it.getString("id"), it) })
}

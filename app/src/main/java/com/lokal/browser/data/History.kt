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

    /** Newest first, no more than [MAX]. */
    fun trim(items: List<HistoryEntry>): List<HistoryEntry> =
        items.sortedWith(compareByDescending<HistoryEntry> { it.time }.thenBy { it.id }).take(MAX)

    fun toJson(items: List<HistoryEntry>): JSONObject =
        JSONObject().put("Items", JSONArray(items.map { it.toJson().put("id", it.id) }))

    fun fromJson(o: JSONObject): List<HistoryEntry> =
        trim(o.optJSONArray("Items").objects().filter { it.optString("id").isNotEmpty() }.map { HistoryEntry.fromJson(it.getString("id"), it) })
}

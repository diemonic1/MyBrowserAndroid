package com.lokal.browser.ext

import com.lokal.browser.sync.JsonText
import org.json.JSONObject

/**
 * `chrome.storage` of one extension in one profile. Values are kept as the texts the extension gave, so nothing is lost on the way. The areas
 * `local` and `sync` go to the profile's files (and are encrypted with them), `session` lives in memory. Pure.
 */
class ExtStorage(private val unlimited: Boolean = false, private val onChange: (area: String) -> Unit = {}) {
    private val areas = HashMap<String, Map<String, String>>()
    /** Scripts on pages don't see `session` unless the extension lets them. */
    var sessionForPages = false

    class Failure(message: String) : Exception(message)
    /** Null — there was or is no value. */
    class Change(val old: String?, val new: String?)

    fun load(area: String, items: Map<String, String>) { areas[area] = items }

    /** The same object until something changes. */
    fun all(area: String): Map<String, String> = when (area) {
        "local", "sync", "session" -> areas[area] ?: emptyMap()
        "managed" -> emptyMap()
        else -> throw Failure("No such storage area")
    }

    /** [keys] null — everything. */
    fun get(area: String, keys: List<String>?): Map<String, String> = all(area).let { m -> if (keys == null) m else keys.mapNotNull { k -> m[k]?.let { k to it } }.toMap() }

    fun set(area: String, items: Map<String, String>): Map<String, Change> {
        val old = writable(area)
        val new = old + items
        val limit = when (area) { "sync" -> SYNC; "session" -> SESSION; else -> if (unlimited) Long.MAX_VALUE else LOCAL }
        if (size(new) > limit) throw Failure("Resource::kQuotaBytes quota exceeded")
        if (area == "sync") {
            if (items.any { (k, v) -> size(k, v) > SYNC_ITEM }) throw Failure("Resource::kQuotaBytesPerItem quota exceeded")
            if (new.size > SYNC_ITEMS) throw Failure("Resource::kMaxItems quota exceeded")
        }
        return put(area, old, new)
    }

    fun remove(area: String, keys: List<String>): Map<String, Change> = writable(area).let { put(area, it, it - keys.toSet()) }
    fun clear(area: String): Map<String, Change> = put(area, writable(area), emptyMap())
    fun bytes(area: String, keys: List<String>?): Long = size(get(area, keys))

    private fun writable(area: String) = if (area == "managed") throw Failure("This is a read-only store.") else all(area)

    private fun put(area: String, old: Map<String, String>, new: Map<String, String>): Map<String, Change> {
        // Written the same — nothing has changed, and nobody is told.
        val changes = (old.keys + new.keys).filter { old[it] != new[it] && !JsonText.same(old[it], new[it]) }.associateWith { Change(old[it], new[it]) }
        areas[area] = new
        if (changes.isNotEmpty() && area != "session") onChange(area)
        return changes
    }

    /** The profile is closed: nothing stays in memory. */
    fun wipe() = areas.clear()

    companion object {
        private const val LOCAL = 10L * 1024 * 1024
        private const val SESSION = 10L * 1024 * 1024
        private const val SYNC = 102_400L
        private const val SYNC_ITEM = 8_192L
        private const val SYNC_ITEMS = 512

        private fun size(key: String, value: String) = (key.toByteArray().size + value.toByteArray().size).toLong()
        private fun size(items: Map<String, String>) = items.entries.sumOf { size(it.key, it.value) }

        /** What `storage.onChanged` tells: `{"key":{"oldValue":…,"newValue":…}}`. */
        fun changesJson(changes: Map<String, Change>) = JsonText.of(changes.map { (k, c) -> k to JsonText.of("oldValue" to c.old, "newValue" to c.new) })

        /** The file of an area: each value is a string with its text. */
        fun toJson(items: Map<String, String>): JSONObject = JSONObject().put("Items", JSONObject().also { o -> items.forEach { (k, v) -> o.put(k, v) } })
        fun fromJson(o: JSONObject): Map<String, String> = o.optJSONObject("Items")?.let { i -> i.keys().asSequence().mapNotNull { k -> (i.opt(k) as? String)?.let { k to it } }.toMap() }.orEmpty()

        /** From another device: LevelDB keeps a value as its JSON text. What isn't JSON is left out. */
        fun fromLevelDb(records: Map<String, ByteArray>): Map<String, String> =
            records.mapNotNull { (k, v) -> String(v, Charsets.UTF_8).let { t -> try { JsonText.parse(t); k to t } catch (_: java.io.IOException) { null } } }.toMap()
    }
}

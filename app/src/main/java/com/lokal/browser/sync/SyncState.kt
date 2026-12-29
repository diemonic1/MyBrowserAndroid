package com.lokal.browser.sync

import java.util.concurrent.TimeUnit

/**
 * One record of the shared data: a bookmark, a setting, a visited page (PC Core/Sync/SyncState.cs; SYNC.md, 4 and 6). The later change
 * wins. Values are texts of JSON. [local], [hasLocal] and [pending] concern only this phone and never leave it.
 */
class SyncItem(
    /** null — deleted. */
    var value: String? = null,
    /** When it was changed, ms UTC; 0 — it was on the device before the first sync. */
    var time: Long = 0,
    /** Which device changed it. */
    var device: String = "",
    var deleted: Boolean = false,
    /** How the record looks here, if [hasLocal]; null — it isn't here. */
    var local: String? = null,
    /** Here it isn't what the shared data say: not applied yet, unknown to this phone or shown in its own way. */
    var hasLocal: Boolean = false,
    /** Came from another device and isn't applied here. */
    var pending: Boolean = false,
) {
    val shared: String? get() = if (deleted) null else value

    /** What must be on the phone if the user has changed nothing; null — no such record. */
    val expected: String? get() = if (hasLocal) local else shared

    fun showHere(here: String?) {
        hasLocal = !JsonText.same(here, shared)
        local = if (hasLocal) here else null
    }

    fun settle() {
        hasLocal = false
        local = null
        pending = false
    }

    fun change(to: String?, now: Long, by: String) {
        value = to
        deleted = to == null
        time = maxOf(now, time + 1)
        device = by
        settle()
    }

    fun public() = SyncItem(value, time, device, deleted)

    fun write(own: Boolean): String = JsonText.of(
        "v" to value, "s" to "$time", "d" to JsonText.quote(device), "x" to yes(deleted),
        "l" to local.takeIf { own }, "hl" to yes(own && hasLocal), "p" to yes(own && pending),
    )

    private fun yes(b: Boolean) = if (b) "true" else null

    companion object {
        fun read(text: String): SyncItem {
            val f = JsonText.fields(text)
            fun value(name: String) = f[name]?.takeIf { it != "null" }
            fun flag(name: String) = f[name] == "true"
            return SyncItem(
                value("v"), if ("s" in f) JsonText.long(f["s"]) ?: throw JsonError("Broken time") else 0, JsonText.string(f["d"]).orEmpty(), flag("x"),
                value("l"), flag("hl"), flag("p"),
            )
        }

        /** A section as another device wrote it: what is local there, if it got into the file, means nothing here. */
        fun readShared(document: String): Map<String, SyncItem> = readAll(JsonText.fields(document)["items"]).mapValues { it.value.public() }

        fun readAll(items: String?): LinkedHashMap<String, SyncItem> {
            val found = LinkedHashMap<String, SyncItem>()
            for ((key, text) in JsonText.fields(items ?: "{}")) found[key] = read(text)
            return found
        }
    }
}

/** Shared data of one section (common, a profile, its history) and what has already been read from other devices. Not thread-safe. */
class SyncState(
    val items: LinkedHashMap<String, SyncItem> = LinkedHashMap(),
    /** Device → the version of its file already merged here. */
    val seen: LinkedHashMap<String, String> = LinkedHashMap(),
    /** This section has never been synced on this phone. */
    var isNew: Boolean = false,
    /** Which cloud all this is about ([SyncEngine]); not sent. */
    val place: String = "",
) {
    /**
     * Finds what has changed on the phone since the last time. [join] — the first sync with a cloud that already has data: what is here
     * counts as the oldest. [keep] adds to a changed value the fields of the old one that this phone doesn't know. Returns what the user has changed.
     */
    fun diff(
        local: Map<String, String>, now: Long, device: String, join: Boolean,
        keep: (key: String, old: String, new: String) -> String = { _, _, new -> new },
    ): List<String> {
        val edits = ArrayList<String>()
        for ((key, value) in local) {
            val it = items[key]
            when {
                it == null && CommonRecords.isUntouchedWeather(key, local) -> {}
                // The start page of the PC: every device brings its old settings once, they must not beat the others'. Nor must a default name a typed one.
                it == null -> { items[key] = SyncItem(value, if (join || isTablo(key)) 0 else if (CommonRecords.isUntouchedMain(key, local)) 1 else now, device); edits += key }
                JsonText.same(value, it.expected) -> {}
                !it.deleted && JsonText.same(value, it.value) -> it.settle()
                // A setting appeared after an update while its value had been waiting: not an edit.
                it.pending && it.hasLocal && it.local == null && key.startsWith("ui/") -> it.local = value
                tabloWaits(key, it) -> { it.local = value; it.pending = true }
                else -> {
                    val old = it.shared
                    it.change(if (old == null) value else keep(key, old, value), now, device)
                    it.showHere(value)
                    edits += key
                }
            }
        }
        for ((key, it) in items) {
            if (key in local) continue
            if (tabloWaits(key, it)) it.pending = true
            if (it.expected == null) continue
            when {
                it.deleted -> it.settle()
                // Icons of sites are a cache: gone from here doesn't mean gone everywhere.
                key.startsWith("f/tab-icons/") -> { it.hasLocal = true; it.local = null; it.pending = false }
                else -> { it.change(null, now, device); edits += key }
            }
        }
        return edits
    }

    /** Records that [diff] would take for deleted ones. */
    fun missing(local: Map<String, String>): List<String> =
        items.filter { (key, it) -> !it.deleted && it.expected != null && key !in local }.map { it.key }

    /** Adds records of another device: the newer ones are taken and wait to be applied. Returns those whose value has changed. */
    fun merge(other: Map<String, SyncItem>, now: Long): List<String> {
        val news = ArrayList<String>()
        val old = now - KEEP_DELETED_MS
        for ((key, r) in other) {
            val it = items[key]
            if (it == null) {
                if (r.deleted && r.time < old) continue
                items[key] = r.public().apply { if (!deleted) { hasLocal = true; pending = true } }
                if (!r.deleted) news += key
                continue
            }
            // Strings are compared by the codes of their characters, as on every device.
            if (r.time < it.time || (r.time == it.time && r.device <= it.device)) continue
            val here = it.expected
            if (!JsonText.same(it.shared, r.shared)) news += key
            it.value = r.value
            it.time = r.time
            it.device = r.device
            it.deleted = r.deleted
            it.showHere(here)
            it.pending = it.hasLocal
        }
        items.values.removeAll { it.deleted && !it.hasLocal && it.time < old }
        return news
    }

    /** The file for the cloud. */
    fun document(): String = JsonText.of("items" to JsonText.of(items.entries.sortedBy { it.key }.map { it.key to it.value.write(own = false) }))

    fun toJson(): String = JsonText.of(
        "items" to JsonText.of(items.map { it.key to it.value.write(own = true) }),
        "seen" to JsonText.of(seen.map { it.key to JsonText.quote(it.value) }),
        "place" to place.ifEmpty { null }?.let(JsonText::quote),
    )

    companion object {
        /** A device silent for longer may bring back what was deleted. */
        val KEEP_DELETED_MS = TimeUnit.DAYS.toMillis(180)

        private fun isTablo(key: String) = key.startsWith("f/tablo/")
        private fun tabloWaits(key: String, it: SyncItem) = isTablo(key) && it.hasLocal && it.local == null && !it.deleted

        fun fromJson(text: String): SyncState {
            val f = JsonText.fields(text)
            val seen = LinkedHashMap<String, String>()
            for ((device, version) in JsonText.fields(f["seen"] ?: "{}")) seen[device] = JsonText.string(version).orEmpty()
            return SyncState(SyncItem.readAll(f["items"]), seen, place = JsonText.string(f["place"]).orEmpty())
        }
    }
}

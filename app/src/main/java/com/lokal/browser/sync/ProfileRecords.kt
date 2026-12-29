package com.lokal.browser.sync

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.History
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.ProfileFiles

/**
 * Data of a profile as the sync sees them: records "key → value" (SYNC.md, 5.2). It never changes: what is applied makes another one, so
 * all the work goes on in the background.
 */
interface ProfileRecords {
    val files: ProfileFiles
    /** Everything but the history and the files. */
    fun capture(): Map<String, String>
    fun captureHistory(): Map<String, String>
    /** Changes from other devices, null — delete. Only keys the host [SyncHost.supports]. */
    fun apply(changes: Map<String, String?>): ProfileRecords
    fun applyHistory(changes: Map<String, String?>): ProfileRecords
    /** The first sync with a cloud that has data: what is the same there and here gets the id from the cloud, or it would double. The same object — nothing to change. */
    fun adoptIds(remote: Map<String, SyncItem>): ProfileRecords
}

/** What this phone has: bookmarks, history and the buttons of the main screen (the PC only keeps and passes those on). The rules are those of the PC's Core/Sync/SyncProfile.cs. */
data class PhoneRecords(override val files: ProfileFiles, val bookmarks: Bookmarks, val history: List<HistoryEntry>, val home: List<HomeButton> = emptyList()) : ProfileRecords {

    override fun capture(): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        fun walk(folder: String) {
            val inside = bookmarks.inFolder(folder)
            if (inside.isNotEmpty()) map["bmo/$folder"] = JsonText.list(inside.map { it.id })
            for (b in inside) {
                map["bm/${b.id}"] = JsonText.of("t" to JsonText.quote(b.title), "u" to b.url?.let(JsonText::quote), "f" to b.from?.let(JsonText::quote), "p" to JsonText.quote(folder))
                if (b.isFolder) walk(b.id)
            }
        }
        walk("")
        for (b in home) map[BUTTON + b.id] = JsonText.of("u" to JsonText.quote(b.url), "n" to JsonText.quote(b.name))
        if (home.isNotEmpty()) map[BUTTONS] = JsonText.list(home.map { it.id })
        return map
    }

    override fun captureHistory(): Map<String, String> = history.associateTo(LinkedHashMap(history.size * 2)) {
        "h/${it.id}" to JsonText.of("u" to JsonText.quote(it.url), "t" to JsonText.quote(it.title), "d" to "${it.time}", "s" to it.siteId?.let(JsonText::quote))
    }

    // What hasn't changed stays the same object: by it the host sees that the user hasn't been there first.
    override fun apply(changes: Map<String, String?>): PhoneRecords = copy(
        bookmarks = if (changes.keys.any { it.startsWith("bm/") || it.startsWith("bmo/") }) applyBookmarks(changes) else bookmarks,
        home = if (changes.keys.any { it.startsWith(BUTTON) || it == BUTTONS }) applyHome(changes) else home,
    )

    private fun applyHome(changes: Map<String, String?>): List<HomeButton> {
        val items = home.associateByTo(LinkedHashMap()) { it.id }
        for ((key, value) in changes) if (key.startsWith(BUTTON)) {
            val id = key.removePrefix(BUTTON)
            if (value == null) items.remove(id) else button(id, value)?.let { items[id] = it }
        }
        val order = if (BUTTONS in changes) ids(changes[BUTTONS]) else home.map { it.id }
        // As with bookmarks: those the order doesn't know go to the end, by their ids, so it comes out the same everywhere.
        return order.distinct().mapNotNull(items::remove) + items.values.sortedBy { it.id }
    }

    private fun applyBookmarks(changes: Map<String, String?>): Bookmarks {
        // From the tree as it is shown, as on the PC: a circle broken earlier must not come back.
        val shown = bookmarks.asShown()
        val items = LinkedHashMap(shown.items)
        val order = LinkedHashMap(shown.order)
        for ((key, value) in changes) when {
            key.startsWith("bmo/") -> order[key.drop(4)] = ids(value)
            !key.startsWith("bm/") -> {}
            value == null -> items.remove(key.drop(3))
            else -> bookmark(key.drop(3), value)?.let { items[it.id] = it }
        }
        return Bookmarks(items, order).asShown()
    }

    override fun applyHistory(changes: Map<String, String?>): PhoneRecords {
        val items = history.associateByTo(LinkedHashMap()) { it.id }
        for ((key, value) in changes) {
            val id = key.removePrefix("h/")
            if (value == null) items.remove(id) else entry(id, value)?.let { items[id] = it }
        }
        return copy(history = History.trim(items.values.toList()))
    }

    override fun adoptIds(remote: Map<String, SyncItem>): PhoneRecords {
        val theirs = remote.filter { (key, it) -> key.startsWith("bm/") && it.shared != null }.mapNotNull { (key, it) -> bookmark(key.drop(3), it.shared!!) }.associateBy { it.id }
        val byPlace = theirs.values.sortedBy { it.id }.groupByTo(HashMap()) { Triple(it.parent, it.title, it.url) }
        val taken = bookmarks.items.keys.toHashSet()
        val items = LinkedHashMap<String, Bookmark>()
        val order = LinkedHashMap<String, List<String>>()
        var changed = false
        // From the top: folders first, then what is in them is looked for under their new ids.
        fun walk(folder: String, newFolder: String) {
            order[newFolder] = bookmarks.inFolder(folder).map { b ->
                var id = b.id
                val same = if (id in theirs) null else byPlace[Triple(newFolder, b.title, b.url)]
                while (!same.isNullOrEmpty()) {
                    val candidate = same.removeAt(0).id
                    if (taken.add(candidate)) { id = candidate; changed = true; break }
                }
                items[id] = b.copy(id = id, parent = newFolder)
                if (b.isFolder) walk(b.id, id)
                id
            }
        }
        walk("", "")
        val home = adoptButtons(remote)
        return if (changed || home !== this.home) copy(bookmarks = if (changed) Bookmarks(items, order).asShown() else bookmarks, home = home) else this
    }

    private fun adoptButtons(remote: Map<String, SyncItem>): List<HomeButton> {
        val theirs = remote.filter { (key, it) -> key.startsWith(BUTTON) && it.shared != null }.mapNotNull { (key, it) -> button(key.removePrefix(BUTTON), it.shared!!) }.sortedBy { it.id }
        val taken = home.mapTo(HashSet()) { it.id }
        val new = home.map { b ->
            if (theirs.any { it.id == b.id }) return@map b
            val same = theirs.firstOrNull { it.url == b.url && it.name == b.name && it.id !in taken } ?: return@map b
            taken += same.id
            b.copy(id = same.id)
        }
        return if (new == home) home else new
    }

    companion object {
        /** A button of the main screen, and their order. */
        const val BUTTON = "hb/"
        const val BUTTONS = "hbo"
        private val KNOWN = mapOf("bm/" to setOf("t", "u", "f", "p"), "h/" to setOf("u", "t", "d", "s"), BUTTON to setOf("u", "n"), "profile/" to setOf("n", "b", "c"))

        /** The new value with the fields of the old one that this phone doesn't know: a later version of the protocol may have added them. */
        fun keepUnknown(key: String, old: String, new: String): String {
            val known = KNOWN[key.substringBefore('/') + "/"] ?: return new
            val more = fieldsOrNull(old)?.filterKeys { it !in known }.orEmpty()
            return if (more.isEmpty()) new else JsonText.of((JsonText.fields(new) + more).toList())
        }

        /** When the page of the record `h/…` was opened. */
        fun historyTime(value: String?): Long = value?.let(::fieldsOrNull)?.let { JsonText.long(it["d"]) } ?: 0

        fun ids(value: String?): List<String> = try {
            value?.let(JsonText::elements)?.mapNotNull(JsonText::string).orEmpty()
        } catch (_: JsonError) {
            emptyList()
        }

        /** null — not an object: a record of some other kind. */
        fun fieldsOrNull(value: String): Map<String, String>? = try { JsonText.fields(value) } catch (_: JsonError) { null }

        private fun bookmark(id: String, value: String): Bookmark? = fieldsOrNull(value)?.let {
            Bookmark(id, JsonText.string(it["t"]).orEmpty(), JsonText.string(it["u"]), JsonText.string(it["p"]).orEmpty(), JsonText.string(it["f"]))
        }

        private fun button(id: String, value: String): HomeButton? = fieldsOrNull(value)?.let {
            HomeButton(id, JsonText.string(it["u"]).orEmpty(), JsonText.string(it["n"]).orEmpty())
        }?.takeIf { it.id.isNotEmpty() && it.url.isNotEmpty() }

        private fun entry(id: String, value: String): HistoryEntry? = fieldsOrNull(value)?.let {
            HistoryEntry(id, JsonText.string(it["u"]).orEmpty(), JsonText.string(it["t"]).orEmpty(), JsonText.long(it["d"]) ?: 0, JsonText.string(it["s"]))
        }
    }
}

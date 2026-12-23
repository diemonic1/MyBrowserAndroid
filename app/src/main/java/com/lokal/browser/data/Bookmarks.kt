package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A bookmark or a folder (no [url]) in the form of the sync record `bm/<id>` (SYNC.md, 5.2). */
data class Bookmark(
    val id: String,
    val title: String,
    val url: String? = null,
    /** The folder's id; "" — the bookmarks bar. */
    val parent: String = "",
    /** Where it was imported from. */
    val from: String? = null,
) {
    val isFolder: Boolean get() = url == null

    fun toJson(): JSONObject = JSONObject().put("t", title).putOpt("u", url).putOpt("f", from).put("p", parent)

    companion object {
        /** As on the PC. */
        fun newId(): String = UUID.randomUUID().toString().replace("-", "")

        fun fromJson(id: String, o: JSONObject) =
            Bookmark(id, o.optString("t"), o.stringOrNull("u"), o.optString("p"), o.stringOrNull("f"))
    }
}

/**
 * Bookmarks of a profile as sync keeps them: the records (`bm/`) and the order inside each folder (`bmo/`) separately.
 * They change independently on different devices, so the tree is put together by the rules of SYNC.md, 5.2.
 */
class Bookmarks(val items: Map<String, Bookmark> = emptyMap(), val order: Map<String, List<String>> = emptyMap()) {

    /** Id → the folder it is shown in. A lost folder or a circle of folders puts the bookmark on the bar. */
    private val parents: Map<String, String> by lazy {
        val fixed = HashMap<String, String>()
        for (b in items.values) fixed[b.id] = b.parent
        // Step by step as `ApplyBookmarks` of the PC, by ascending id: only then the tree is the same on all devices. Whoever meets a lost
        // folder or a circle on the way up goes to the bar, even if the folder it is in is fine.
        for (id in items.keys.sorted()) {
            val seen = hashSetOf(id)
            var up = fixed.getValue(id)
            while (up.isNotEmpty()) {
                if (items[up]?.isFolder != true || !seen.add(up)) { fixed[id] = ""; break }
                up = fixed.getValue(up)
            }
        }
        fixed
    }

    private val children: Map<String, List<Bookmark>> by lazy {
        parents.entries.groupBy({ it.value }, { it.key }).mapValues { (folder, ids) ->
            val place = order[folder].orEmpty().withIndex().associate { (i, id) -> id to i }
            ids.sortedWith(compareBy({ place[it] ?: Int.MAX_VALUE }, { it })).map(items::getValue)
        }
    }

    /** What is in the folder ("" — the bar), in order. */
    fun inFolder(folder: String): List<Bookmark> = children[folder].orEmpty()

    fun folderOf(id: String): String = parents[id].orEmpty()

    /** A folder that exists, or the bar. */
    fun isFolder(id: String): Boolean = id.isEmpty() || items[id]?.isFolder == true

    /** From the bar down to [folder], without the bar itself. */
    fun path(folder: String): List<Bookmark> =
        generateSequence(items[folder]) { items[folderOf(it.id)] }.toList().asReversed()

    /** Everything under the folder, each folder before what is in it. */
    fun walk(folder: String = ""): Sequence<Bookmark> = sequence {
        for (b in inFolder(folder)) {
            yield(b)
            if (b.isFolder) yieldAll(walk(b.id))
        }
    }

    /** All folders with their depth, as a list on the screen; without [except] and what is in it. */
    fun folders(except: String? = null): List<Pair<Bookmark, Int>> = buildList {
        fun add(folder: String, depth: Int) {
            for (b in inFolder(folder)) if (b.isFolder && b.id != except) { add(b to depth); add(b.id, depth + 1) }
        }
        add("", 0)
    }

    private val byUrl: Map<String, Bookmark> by lazy {
        HashMap<String, Bookmark>().also { all -> for (b in walk()) if (b.url != null) all.putIfAbsent(key(b.url), b) }
    }

    /** The bookmark of this page. */
    fun find(url: String): Bookmark? = byUrl[key(url)]

    /** In the order of the tree. */
    fun search(query: String): List<Bookmark> = walk().toList().matching(query) { "${it.title} ${it.url.orEmpty()}" }

    /**
     * Adds a bookmark or changes the one with this id. A new one and one from another folder go to the end of [Bookmark.parent];
     * a folder can't be put inside itself: it stays where it was.
     */
    fun put(b: Bookmark): Bookmarks {
        val from = if (b.id in items) folderOf(b.id) else null
        val allowed = isFolder(b.parent) && path(b.parent).none { it.id == b.id }
        val to = if (allowed) b.parent else from.orEmpty()
        val new = settled() + (b.id to b.copy(parent = to))
        if (from == to) return Bookmarks(new, order)
        val places = order.toMutableMap()
        if (from != null) places[from] = inFolder(from).map { it.id } - b.id
        places[to] = inFolder(to).map { it.id } + b.id
        return Bookmarks(new, places.filled())
    }

    /** Removes a folder with all that is in it. */
    fun remove(id: String): Bookmarks {
        if (id !in items) return this
        val gone = walk(id).mapTo(hashSetOf(id)) { it.id }
        val folder = folderOf(id)
        return Bookmarks(settled() - gone, (order - gone).mapValues { (k, ids) -> if (k == folder) ids - id else ids }.filled())
    }

    /** The user moved the rows of a folder; those not in [ids] follow. */
    fun reorder(folder: String, ids: List<String>): Bookmarks {
        val now = inFolder(folder).map { it.id }
        return Bookmarks(settled(), (order + (folder to (ids.filter(now.toSet()::contains) + (now - ids.toSet())))).filled())
    }

    /** Everything is written where it is shown: otherwise an edit elsewhere could bring a broken circle back. */
    private fun settled(): Map<String, Bookmark> =
        items.mapValues { (id, b) -> folderOf(id).let { if (it == b.parent) b else b.copy(parent = it) } }

    /** The records and the orders written as they are shown. */
    fun asShown(): Bookmarks = Bookmarks(settled(), children.mapValues { (_, list) -> list.map { it.id } })

    private fun Map<String, List<String>>.filled() = filterValues { it.isNotEmpty() }

    fun toJson(): JSONObject = JSONObject()
        .put("Items", JSONObject().also { o -> items.values.forEach { o.put(it.id, it.toJson()) } })
        .put("Order", JSONObject().also { o -> order.filterValues { it.isNotEmpty() }.forEach { (k, v) -> o.put(k, JSONArray(v)) } })

    companion object {
        const val FILE = "bookmarks.json"

        /** Addresses of the same page (PC `BookmarkStore.Key`). */
        fun key(url: String): String = url.substringBefore('#').trimEnd('/').lowercase()

        fun fromJson(o: JSONObject): Bookmarks {
            val items = o.optJSONObject("Items")
            val order = o.optJSONObject("Order")
            return Bookmarks(
                items?.keys()?.asSequence().orEmpty().mapNotNull { id -> items!!.optJSONObject(id)?.let { Bookmark.fromJson(id, it) } }.associateBy { it.id },
                order?.keys()?.asSequence().orEmpty().associateWith { order!!.optJSONArray(it).strings() },
            )
        }
    }
}

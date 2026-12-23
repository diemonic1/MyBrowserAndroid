package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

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
        for (id in items.keys) fixed[id] = items.getValue(id).parent.takeIf { items[it]?.isFolder == true }.orEmpty()
        // By ascending id, so that every device breaks a circle in the same place.
        for (id in items.keys.sorted()) {
            val seen = hashSetOf(id)
            var up = fixed.getValue(id)
            while (up.isNotEmpty() && seen.add(up)) up = fixed.getValue(up)
            if (up == id) fixed[id] = ""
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

    fun toJson(): JSONObject = JSONObject()
        .put("Items", JSONObject().also { o -> items.values.forEach { o.put(it.id, it.toJson()) } })
        .put("Order", JSONObject().also { o -> order.filterValues { it.isNotEmpty() }.forEach { (k, v) -> o.put(k, JSONArray(v)) } })

    companion object {
        const val FILE = "bookmarks.json"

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

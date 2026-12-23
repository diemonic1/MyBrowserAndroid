package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** An open tab. [id] lives only on this phone (its snapshot, its WebView); sync gets `Url` and `Title` (SYNC.md, 5.4). */
data class TabState(val id: String, val url: String, val title: String)

/** Open tabs of a profile, oldest first. [activeId] — the tab last looked at. */
data class Tabs(val items: List<TabState> = emptyList(), val activeId: String? = null) {
    fun toJson(): JSONObject = JSONObject()
        .put("Items", JSONArray(items.map { JSONObject().put("Id", it.id).put("Url", it.url).put("Title", it.title) }))
        .putOpt("Active", activeId)

    /** The file `t-<profile>`: only web pages. */
    fun forSync(): JSONArray = JSONArray(
        items.filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
            .map { JSONObject().put("Url", it.url).put("Title", it.title) },
    )

    companion object {
        const val FILE = "tabs.json"

        fun fromJson(o: JSONObject): Tabs {
            val items = o.optJSONArray("Items").objects()
                .filter { it.optString("Id").isNotEmpty() }
                .map { TabState(it.getString("Id"), it.optString("Url"), it.optString("Title")) }
                .distinctBy { it.id }
            return Tabs(items, o.stringOrNull("Active")?.takeIf { a -> items.any { it.id == a } })
        }
    }
}

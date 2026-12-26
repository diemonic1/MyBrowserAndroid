package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** An open tab. [id] stays while it is open, also after a restart; other devices see it with the address and the title (SYNC.md, 5.4). */
data class TabState(val id: String, val url: String, val title: String, val desktop: Boolean = false,
    /** The saved page it shows, without the internet. */ val saved: String? = null,
    /** The tab whose link opened it: "Back" closes this one and returns there. */ val opener: String? = null)

/** Open tabs of a profile, oldest first. [activeId] — the tab last looked at. */
data class Tabs(val items: List<TabState> = emptyList(), val activeId: String? = null) {
    /** The new tab is the last and the current one. */
    fun plus(tab: TabState) = Tabs(items + tab, tab.id)

    /** Closing the current tab leaves no current one: the main screen is shown. */
    fun without(id: String) = Tabs(items.filterNot { it.id == id }, activeId.takeIf { it != id })

    /** Puts a closed tab back to its place; it has to have a new id, or an old request to close it (SYNC.md, 5.4) would do it again. */
    fun restore(tab: TabState, index: Int) =
        if (items.any { it.id == tab.id }) this else copy(items = items.toMutableList().also { it.add(index.coerceIn(0, items.size), tab) })

    /** The tab to return to from [id]; null — it was not opened from another one, or that one is closed. */
    fun openerOf(id: String): String? = items.firstOrNull { it.id == id }?.opener?.takeIf { o -> o != id && items.any { it.id == o } }

    /** Tabs brought back have new ids ([ids]: old to new); the ones opened from them still know where to return. */
    fun renamedOpeners(ids: Map<String, String>) = copy(items = items.map { t -> ids[t.opener]?.let { t.copy(opener = it) } ?: t })

    fun select(id: String) = if (items.any { it.id == id }) copy(activeId = id) else this

    fun update(id: String, url: String, title: String): Tabs {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0 || (items[i].url == url && items[i].title == title)) return this
        return copy(items = items.toMutableList().also { it[i] = it[i].copy(url = url, title = title) })
    }

    fun desktop(id: String, value: Boolean) = copy(items = items.map { if (it.id == id) it.copy(desktop = value) else it })

    fun saved(id: String, page: String?) = copy(items = items.map { if (it.id == id) it.copy(saved = page) else it })

    fun toJson(): JSONObject = JSONObject()
        .put("Items", JSONArray(items.map { JSONObject().put("Id", it.id).put("Url", it.url).put("Title", it.title).putOpt("Desktop", true.takeIf { _ -> it.desktop }).putOpt("Saved", it.saved).putOpt("Opener", it.opener) }))
        .putOpt("Active", activeId)

    companion object {
        const val FILE = "tabs.json"

        fun fromJson(o: JSONObject): Tabs {
            val items = o.optJSONArray("Items").objects()
                .filter { it.optString("Id").isNotEmpty() }
                .map { TabState(it.getString("Id"), it.optString("Url"), it.optString("Title"), it.optBoolean("Desktop"), it.stringOrNull("Saved"), it.stringOrNull("Opener")) }
                .distinctBy { it.id }
            return Tabs(items, o.stringOrNull("Active")?.takeIf { a -> items.any { it.id == a } })
        }
    }
}

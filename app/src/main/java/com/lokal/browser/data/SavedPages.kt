package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** A page kept on the phone. [app] — with its scripts, as it came from the site (a game); otherwise a picture of what was on the screen. */
data class SavedPage(val id: String, val url: String, val title: String, val at: Long, val size: Long, val app: Boolean, /** Of its files, base64. */ val key: String)

/** Saved pages of a profile, newest first. Only this phone's. The files — `web/SavedCopy`. */
data class SavedPages(val items: List<SavedPage> = emptyList()) {
    val size: Long get() = items.sumOf { it.size }

    fun of(id: String?) = items.firstOrNull { it.id == id }
    fun find(url: String) = items.firstOrNull { isSame(it.url, url) }

    /** In place of the old copy of the same page. */
    fun with(page: SavedPage) = SavedPages(listOf(page) + items.filterNot { isSame(it.url, page.url) })
    fun without(id: String) = SavedPages(items.filterNot { it.id == id })

    fun toJson(): JSONObject = JSONObject().put("Items", JSONArray(items.map {
        JSONObject().put("Id", it.id).put("Url", it.url).put("Title", it.title).put("At", it.at).put("Size", it.size).put("App", it.app).put("Key", it.key)
    }))

    companion object {
        const val FILE = "saved-pages.json"

        fun isSame(one: String, other: String) = one.substringBefore('#') == other.substringBefore('#')

        fun fromJson(o: JSONObject) = SavedPages(o.optJSONArray("Items").objects().filter { ProfileInfo.isValidId(it.optString("Id")) }.map {
            SavedPage(it.getString("Id"), it.optString("Url"), it.optString("Title"), it.optLong("At"), it.optLong("Size"), it.optBoolean("App"), it.optString("Key"))
        })
    }
}

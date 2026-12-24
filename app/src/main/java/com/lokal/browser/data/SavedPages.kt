package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** A page kept on the phone. [app] — with its scripts, as it came from the site (a game); otherwise a picture of what was on the screen. */
data class SavedPage(val id: String, val url: String, val title: String, val at: Long, val size: Long, val app: Boolean, /** Of its files, base64. */ val key: String,
    /** The address that was asked for, if the site sent us from it to [url]. */ val from: String = "")

/**
 * Saved pages of a profile, newest first. Only this phone's. The files — `web/SavedCopy`. Two lists: those the user saved ([FILE]),
 * and those kept by themselves while pages are opened ([RECENT]).
 */
data class SavedPages(val items: List<SavedPage> = emptyList()) {
    val size: Long get() = items.sumOf { it.size }

    fun of(id: String?) = items.firstOrNull { it.id == id }
    fun find(url: String) = items.firstOrNull { isSame(it.url, url) } ?: items.firstOrNull { it.from.isNotEmpty() && isSame(it.from, url) }

    /** In place of the old copy of the same page. */
    fun with(page: SavedPage) = SavedPages(listOf(page) + items.filterNot { isSame(it.url, page.url) })
    fun without(id: String) = SavedPages(items.filterNot { it.id == id })

    fun withoutUrls(urls: Set<String>) = urls.map(::keyOf).toSet().let { gone -> SavedPages(items.filterNot { keyOf(it.url) in gone }) }

    /** The newest ones that take no more than [size] together and were kept after [since]. */
    fun within(size: Long, since: Long): SavedPages {
        var sum = 0L
        return SavedPages(items.filter { it.at >= since }.takeWhile { sum += it.size; sum <= size })
    }

    fun toJson(): JSONObject = JSONObject().put("Items", JSONArray(items.map {
        JSONObject().put("Id", it.id).put("Url", it.url).put("Title", it.title).put("At", it.at).put("Size", it.size).put("App", it.app).put("Key", it.key).putOpt("From", it.from.ifEmpty { null })
    }))

    companion object {
        const val FILE = "saved-pages.json"

        const val RECENT = "recent-pages.json"
        const val RECENT_SIZE = 300L * 1024 * 1024
        const val RECENT_MS = 30L * 24 * 3600 * 1000

        /** `#…` is a place on the page, but `#/…` and `#!…` — another page of a site that lives at one address. */
        private fun keyOf(url: String) = if ("#/" in url || "#!" in url) url else url.substringBefore('#')
        fun isSame(one: String, other: String) = keyOf(one) == keyOf(other)

        fun fromJson(o: JSONObject) = SavedPages(o.optJSONArray("Items").objects().filter { ProfileInfo.isValidId(it.optString("Id")) }.map {
            SavedPage(it.getString("Id"), it.optString("Url"), it.optString("Title"), it.optLong("At"), it.optLong("Size"), it.optBoolean("App"), it.optString("Key"), it.optString("From"))
        })
    }
}

package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** A site's button on the main screen: the phones' list, neither the PC's apps nor bookmarks (docs/SPEC.md, 3). Synced: the PC keeps and passes it on. */
data class HomeButton(val id: String, val url: String, val name: String)

object Home {
    const val FILE = "home.json"

    fun toJson(items: List<HomeButton>): JSONObject =
        JSONObject().put("Items", JSONArray(items.map { JSONObject().put("Id", it.id).put("Url", it.url).put("Name", it.name) }))

    fun fromJson(o: JSONObject): List<HomeButton> = o.optJSONArray("Items").objects()
        .filter { it.optString("Id").isNotEmpty() && it.optString("Url").isNotEmpty() }
        .map { HomeButton(it.getString("Id"), it.getString("Url"), it.optString("Name")) }.distinctBy { it.id }
}

fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    if (from == to || from !in indices || to !in indices) this else toMutableList().also { it.add(to, it.removeAt(from)) }

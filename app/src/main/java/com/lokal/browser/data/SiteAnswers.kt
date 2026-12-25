package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject

/** What a site may ask for; the names are kept in the file. */
enum class SiteAccess { Camera, Microphone, Location, ProtectedVideo }

/** The user's answers to sites, `https://site` → what is allowed (true) and refused (false). Only this phone's. */
data class SiteAnswers(val items: Map<String, Map<SiteAccess, Boolean>> = emptyMap()) {
    /** Null — ask. One refusal is enough to refuse all that is asked at once. */
    fun answer(site: String, wanted: Set<SiteAccess>): Boolean? {
        val known = items[site].orEmpty()
        return when {
            wanted.any { known[it] == false } -> false
            wanted.all { known[it] == true } -> true
            else -> null
        }
    }

    fun with(site: String, wanted: Set<SiteAccess>, allow: Boolean): SiteAnswers =
        SiteAnswers(items + (site to items[site].orEmpty() + wanted.associateWith { allow }))

    fun without(site: String): SiteAnswers = SiteAnswers(items - site)

    fun toJson(): JSONObject = JSONObject().put("Items", JSONArray(items.map { (site, answers) ->
        JSONObject().put("Site", site).put("Answers", JSONObject().also { o -> answers.forEach { (what, allow) -> o.put(what.name, allow) } })
    }))

    companion object {
        const val FILE = "site-access.json"

        fun fromJson(o: JSONObject) = SiteAnswers(o.optJSONArray("Items").objects().filter { it.optString("Site").isNotEmpty() }.associate { item ->
            val answers = item.optJSONObject("Answers") ?: JSONObject()
            item.getString("Site") to SiteAccess.entries.mapNotNull { what -> (answers.opt(what.name) as? Boolean)?.let { what to it } }.toMap()
        })
    }
}

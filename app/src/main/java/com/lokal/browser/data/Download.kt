package com.lokal.browser.data

import com.lokal.browser.l10n.L
import org.json.JSONArray
import org.json.JSONObject

/** A line of the downloads list. */
data class Download(
    val id: String,
    val name: String,
    /** For `data:` and `blob:` — only the scheme: the content lived in the page. */
    val url: String,
    /** The page it was started from; for asking the site again. */
    val page: String,
    val mime: String,
    val state: State,
    /** Milliseconds, UTC. */
    val time: Long,
    val size: Long? = null,
    /** Why it failed, in words. */
    val error: String? = null,
    /** Address of the file for other apps (`content://`); also of an unfinished one. */
    val file: String? = null,
) {
    enum class State { Waiting, Running, Done, Failed, Cancelled }

    val active: Boolean get() = state == State.Waiting || state == State.Running
    val canRetry: Boolean get() = (state == State.Failed || state == State.Cancelled) && url.startsWith("http", true)

    fun toJson(): JSONObject = JSONObject().put("Id", id).put("Name", name).put("Url", url).put("Page", page).put("Mime", mime)
        .put("State", state.name).put("Time", time).putOpt("Size", size).putOpt("Error", error).putOpt("File", file)

    companion object {
        const val FILE = "downloads.json"
        const val MAX = 500
        val INTERRUPTED: String get() = L.t("downloads.interrupted.browser_closed")

        fun listToJson(items: List<Download>): JSONObject = JSONObject().put("Items", JSONArray(items.take(MAX).map { it.toJson() }))

        fun listFromJson(o: JSONObject): List<Download> = o.optJSONArray("Items").objects().filter { it.optString("Id").isNotEmpty() }.map {
            Download(
                it.getString("Id"), it.optString("Name"), it.optString("Url"), it.optString("Page"), it.optString("Mime"),
                State.entries.firstOrNull { s -> s.name == it.optString("State") } ?: State.Failed,
                it.optLong("Time"), if (it.has("Size")) it.optLong("Size") else null, it.stringOrNull("Error"), it.stringOrNull("File"),
            )
        }.distinctBy { it.id }

        /** Nothing goes on after the app was closed. */
        fun afterRestart(items: List<Download>): List<Download> =
            items.map { if (it.active) it.copy(state = State.Failed, error = INTERRUPTED, file = null) else it }
    }
}

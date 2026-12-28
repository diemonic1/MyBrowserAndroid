package com.lokal.browser.profiles

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Folders `Profile <n>` in which the WebView keeps its profiles, one of data and one of the cache. It writes down which profile has which number
 * only some ten seconds after creating it: an app killed earlier leaves a folder nobody knows of, and the next new profile gets the same number
 * and everything in it (docs/agents/INCOGNITO.md). So an incognito session remembers its folder and it can be removed without the WebView.
 */
class WebFolders(private val data: File, cache: File) {
    constructor(app: android.content.Context) : this(File(app.dataDir, "app_webview"), File(app.cacheDir, "WebView"))

    private val places = listOf(data, cache)

    fun all(): Set<String> = places.flatMapTo(HashSet()) { it.list().orEmpty().filter(NAME::matches) }

    fun exists(name: String) = places.any { File(it, name).exists() }

    /** The WebView knows whose it is; can't be read — as if it did. */
    fun isListed(name: String): Boolean {
        val list = File(data, "pref_store")
        return try { list.exists() && list.readText().contains("\"$name\"") } catch (_: IOException) { true }
    }

    /** The number of the last new profile, as it is written down; null — it is unknown. */
    private fun counter(): Int? {
        val list = File(data, "pref_store")
        return try {
            val text = if (list.exists()) list.readText() else return 0
            // There are other things in it too; of profiles nothing until the first one.
            val known = JSONObject(text).optJSONObject("profile") ?: return if ("Profile " in text) null else 0
            known.getInt("counter")
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    /**
     * At the start, before anything else is created: profiles of [fresh] (id to folder) that the WebView has forgotten get their numbers back, and with them
     * what they have. The numbers go one by one, so [create] is called only when the next one is that of the folder; otherwise the folder is put aside
     * and stays there: the profile begins anew, but nobody else gets what is its own. The answer — those that needn't be watched any more.
     */
    fun restore(fresh: Map<String, String>, create: (id: String) -> Unit): Set<String> {
        val (lost, settled) = fresh.entries.partition { (_, folder) -> NAME.matches(folder) && !isListed(folder) && exists(folder) }
        val done = settled.mapTo(HashSet()) { it.key }
        if (lost.isEmpty()) return done
        var last = counter() ?: return done
        for ((id, folder) in lost.sortedBy { (_, folder) -> folder.substringAfter(' ').toIntOrNull() ?: Int.MAX_VALUE }) {
            if (folder == "Profile ${last + 1}") { create(id); last++ }
            else {
                for (place in places) File(place, folder).let { if (it.exists()) it.renameTo(File(place, "$ASIDE$id-${System.nanoTime()}")) }
                done += id
            }
        }
        return done
    }

    /** At the start, before any new profile gets the number. Only a folder that belongs to nobody goes; it is out of the way at once, [sweep] deletes it. False — it is still there. */
    fun remove(name: String): Boolean {
        if (!NAME.matches(name) || isListed(name)) return true
        for (place in places) {
            val folder = File(place, name)
            if (folder.exists() && !folder.renameTo(File(place, GONE + name + "-" + System.nanoTime()))) return false
        }
        return true
    }

    /** Takes a while. [deleted] — profiles that are no more: what was put aside of them goes too. */
    fun sweep(deleted: Set<String> = emptySet()) {
        val names = deleted.map { "$ASIDE$it-" } + GONE
        for (place in places) place.listFiles { f -> names.any(f.name::startsWith) }.orEmpty().forEach { it.deleteRecursively() }
    }

    private companion object {
        val NAME = Regex("Profile [0-9]+")
        const val GONE = "mb-gone-"
        const val ASIDE = "mb-lost-"
    }
}

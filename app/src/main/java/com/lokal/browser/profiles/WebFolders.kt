package com.lokal.browser.profiles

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

    /** At the start, before any new profile gets the number. Only a folder that belongs to nobody goes; it is out of the way at once, [sweep] deletes it. False — it is still there. */
    fun remove(name: String): Boolean {
        if (!NAME.matches(name) || isListed(name)) return true
        for (place in places) {
            val folder = File(place, name)
            if (folder.exists() && !folder.renameTo(File(place, GONE + name + "-" + System.nanoTime()))) return false
        }
        return true
    }

    /** Takes a while. */
    fun sweep() {
        for (place in places) place.listFiles { f -> f.name.startsWith(GONE) }.orEmpty().forEach { it.deleteRecursively() }
    }

    private companion object {
        val NAME = Regex("Profile [0-9]+")
        const val GONE = "mb-gone-"
    }
}

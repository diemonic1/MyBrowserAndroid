package com.lokal.browser.data

import org.json.JSONObject

enum class SearchEngine { Google, Yandex }

/**
 * Settings of the app, the same for all profiles. Names and values are those of the PC's `UiSettings`, because sync
 * carries them as `ui/<name>` (SYNC.md, 5.1); what is marked as this phone's own is never synced.
 */
data class Settings(
    val searchEngine: SearchEngine = SearchEngine.Google,
    val imageSearchEngine: SearchEngine = SearchEngine.Yandex,
    /** Bookmarks among the suggestions while an address is typed. */
    val suggestBookmarks: Boolean = true,
    /** Consent to error reports; null — not asked yet. */
    val errorReports: Boolean? = null,
    /** Columns of the main screen's buttons, 2–4; this phone's own. */
    val homeColumns: Int = 4,
    /** The file of the chosen background; null — the standard one. This phone's own. */
    val homeBackground: String? = null,
    /** Making this browser the default one was already offered; this phone's own. */
    val defaultBrowserOffered: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("SearchEngine", searchEngine.name).put("ImageSearchEngine", imageSearchEngine.name).put("SuggestBookmarks", suggestBookmarks).putOpt("ErrorReports", errorReports)
        .put("HomeColumns", homeColumns).putOpt("HomeBackground", homeBackground)
        .put("DefaultBrowserOffered", defaultBrowserOffered)

    companion object {
        const val FILE = "settings.json"
        val COLUMNS = 2..4
        /** Written only when there is a value, so their absence is a value too. */
        val OPTIONAL = setOf("ErrorReports", "HomeBackground")

        fun fromJson(o: JSONObject): Settings {
            val d = Settings()
            return Settings(
                engine(o, "SearchEngine") ?: d.searchEngine,
                engine(o, "ImageSearchEngine") ?: d.imageSearchEngine,
                o.optBoolean("SuggestBookmarks", d.suggestBookmarks),
                o.opt("ErrorReports") as? Boolean,
                o.optInt("HomeColumns", d.homeColumns).coerceIn(COLUMNS),
                o.stringOrNull("HomeBackground")?.takeIf { FolderFiles.isSafePath(it) },
                o.optBoolean("DefaultBrowserOffered"),
            )
        }

        private fun engine(o: JSONObject, key: String) = SearchEngine.entries.firstOrNull { it.name == o.stringOrNull(key) }
    }
}

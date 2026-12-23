package com.lokal.browser.data

import org.json.JSONObject

enum class SearchEngine { Google, Yandex }

/**
 * Settings of the app, the same for all profiles. Names and values are those of the PC's `UiSettings`, because sync
 * carries them as `ui/<name>` (SYNC.md, 5.1); [errorReports] is this phone's own and is never synced.
 */
data class Settings(
    val searchEngine: SearchEngine = SearchEngine.Google,
    val imageSearchEngine: SearchEngine = SearchEngine.Yandex,
    /** Consent to error reports; null — not asked yet. */
    val errorReports: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("SearchEngine", searchEngine.name).put("ImageSearchEngine", imageSearchEngine.name).putOpt("ErrorReports", errorReports)

    companion object {
        const val FILE = "settings.json"

        fun fromJson(o: JSONObject): Settings {
            val d = Settings()
            return Settings(
                engine(o, "SearchEngine") ?: d.searchEngine,
                engine(o, "ImageSearchEngine") ?: d.imageSearchEngine,
                o.opt("ErrorReports") as? Boolean,
            )
        }

        private fun engine(o: JSONObject, key: String) = SearchEngine.entries.firstOrNull { it.name == o.stringOrNull(key) }
    }
}

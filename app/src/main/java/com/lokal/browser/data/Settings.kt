package com.lokal.browser.data

import org.json.JSONObject

enum class SearchEngine { Google, Yandex }

/** What a tap on the weather opens; Other — the user's own address. */
enum class WeatherSite { Yandex, Gismeteo, WeatherCom, Other }

/** A city whose weather is shown; [region] tells it from others of the same name. */
data class City(val name: String, val region: String, val latitude: Double, val longitude: Double) {
    fun toJson(): JSONObject = JSONObject().put("Name", name).put("Region", region).put("Latitude", latitude).put("Longitude", longitude)

    companion object {
        fun fromJson(o: JSONObject): City? {
            val city = City(o.stringOrNull("Name") ?: return null, o.optString("Region"), o.optDouble("Latitude"), o.optDouble("Longitude"))
            return city.takeIf { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
        }
    }
}

/**
 * Settings of the app, the same for all profiles. Names and values are those of the PC's `UiSettings`, because sync
 * carries them as `ui/<name>` (SYNC.md, 5.1). The PC has no `Weather…`: it keeps them and passes them on. What is marked as this phone's own
 * is never synced.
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
    /** The weather under the clock of the main screen (docs/agents/WEATHER.md); all of it is synced between phones. */
    val weatherOn: Boolean = false,
    val weatherCity: City? = null,
    val weatherFahrenheit: Boolean = false,
    val weatherColored: Boolean = true,
    /** Its size on the main screen, percent. */
    val weatherSize: Int = 100,
    val weatherSite: WeatherSite = WeatherSite.Yandex,
    /** As typed, for [WeatherSite.Other]. */
    val weatherSiteUrl: String = "",
    /** Opened pages are kept to be read without the internet; this phone's own. */
    val keepPages: Boolean = true,
    /** The code of a language file (l10n/L); null — as in the system. This phone's own. */
    val language: String? = null,
    /** The period last chosen when clearing the history; this phone's own. */
    val clearHistoryPeriod: HistoryPeriod = HistoryPeriod.Hour,
    /** Look for a new version of the app at its start (updates/Updates.kt); this phone's own. */
    val checkUpdates: Boolean = true,
    /** The power saving mode (web/Eco.kt); this phone's own. */
    val ecoMode: Boolean = false,
    /** Light pages are shown dark; works without [ecoMode] too. This phone's own. */
    val darkPages: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("SearchEngine", searchEngine.name).put("ImageSearchEngine", imageSearchEngine.name).put("SuggestBookmarks", suggestBookmarks).putOpt("ErrorReports", errorReports)
        .put("HomeColumns", homeColumns).putOpt("HomeBackground", homeBackground)
        .put("WeatherOn", weatherOn).putOpt("WeatherCity", weatherCity?.toJson()).put("WeatherFahrenheit", weatherFahrenheit).put("WeatherColored", weatherColored).put("WeatherSize", weatherSize)
        .put("WeatherSite", weatherSite.name).put("WeatherSiteUrl", weatherSiteUrl)
        .put("KeepPages", keepPages).putOpt("Language", language).put("ClearHistoryPeriod", clearHistoryPeriod.name).put("CheckUpdates", checkUpdates)
        .put("EcoMode", ecoMode).put("DarkPages", darkPages)

    companion object {
        const val FILE = "settings.json"

        /** Of a phone where the app has never been, by the language it begins in ([L.base]). They are written down at once, so another language later changes nothing. */
        fun first(language: String) = if (language == "ru") Settings() else Settings(weatherSite = WeatherSite.WeatherCom)

        val COLUMNS = 2..4
        val WEATHER_SIZES = 50..150
        /** Written only when there is a value, so their absence is a value too. */
        val OPTIONAL = setOf("ErrorReports", "HomeBackground", "WeatherCity", "Language")

        fun fromJson(o: JSONObject): Settings {
            val d = Settings()
            return Settings(
                engine(o, "SearchEngine") ?: d.searchEngine,
                engine(o, "ImageSearchEngine") ?: d.imageSearchEngine,
                o.optBoolean("SuggestBookmarks", d.suggestBookmarks),
                o.opt("ErrorReports") as? Boolean,
                o.optInt("HomeColumns", d.homeColumns).coerceIn(COLUMNS),
                o.stringOrNull("HomeBackground")?.takeIf { FolderFiles.isSafePath(it) },
                o.optBoolean("WeatherOn"),
                o.optJSONObject("WeatherCity")?.let(City::fromJson),
                o.optBoolean("WeatherFahrenheit"),
                o.optBoolean("WeatherColored", d.weatherColored),
                o.optInt("WeatherSize", d.weatherSize).coerceIn(WEATHER_SIZES),
                WeatherSite.entries.firstOrNull { it.name == o.stringOrNull("WeatherSite") } ?: d.weatherSite,
                o.optString("WeatherSiteUrl"),
                o.optBoolean("KeepPages", d.keepPages),
                o.stringOrNull("Language"),
                HistoryPeriod.entries.firstOrNull { it.name == o.stringOrNull("ClearHistoryPeriod") } ?: d.clearHistoryPeriod,
                o.optBoolean("CheckUpdates", d.checkUpdates),
                o.optBoolean("EcoMode"),
                o.optBoolean("DarkPages"),
            )
        }

        private fun engine(o: JSONObject, key: String) = SearchEngine.entries.firstOrNull { it.name == o.stringOrNull(key) }
    }
}

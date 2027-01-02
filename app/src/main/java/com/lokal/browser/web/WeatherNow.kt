package com.lokal.browser.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.data.AppData
import com.lokal.browser.data.City
import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.WeatherSite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

/** The weather in the chosen city (docs/agents/WEATHER.md): asked only while somebody looks at it. Main thread. */
object WeatherNow {
    /** What was received and for which city; the last one is kept in `weather.json`, so a cold start shows it at once. */
    private class Known(val city: City, val weather: Weather)

    private val store by lazy { JsonStore(AppData.common, "weather.json") }
    private var known by mutableStateOf<Known?>(null)
    /** The last attempt for the present city failed. */
    var failed by mutableStateOf(false)
        private set
    private var isRead = false

    /** Null — not known or too old to be believed. */
    fun of(city: City?): Weather? = known?.takeIf { it.city == city && WeatherRhythm.isFit(it.weather.at, System.currentTimeMillis()) }?.weather

    /** Keeps the weather of [city] fresh until cancelled. */
    suspend fun keep(city: City) {
        if (!isRead) {
            isRead = true
            val o = withContext(Dispatchers.IO) { store.read() }
            val weather = o.optJSONObject("Weather")?.let(Weather::fromJson)
            val of = o.optJSONObject("City")?.let(City::fromJson)
            if (known == null && weather != null && of != null) known = Known(of, weather)
        }
        failed = false
        while (true) {
            val wait = WeatherRhythm.wait(known?.takeIf { it.city == city }?.weather?.at, System.currentTimeMillis(), Eco.isOn)
            if (wait > 0) delay(wait)
            try {
                val new = withContext(Dispatchers.IO) { OpenMeteo.weather(city, System.currentTimeMillis()) }
                known = Known(city, new)
                failed = false
                withContext(Dispatchers.IO) { store.write(org.json.JSONObject().put("City", city.toJson()).put("Weather", new.toJson())) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // No network, or the service is down: not an error of the app.
                failed = true
                delay(WeatherRhythm.RETRY)
            }
        }
    }
}

/** The page with the forecast that a tap on the weather opens. Pure. */
fun weatherPage(site: WeatherSite, own: String, city: City?): String {
    val typed = if (site == WeatherSite.Other) siteAddress(own)?.takeIf(::isWebUrl) else null
    return when {
        typed != null -> typed
        // The user's own link; the site has no way to open a city by its coordinates.
        site == WeatherSite.Gismeteo -> "https://www.gismeteo.ru/weather-sankt-peterburg-4079/"
        site == WeatherSite.WeatherCom -> "https://weather.com/" + if (city == null) "" else String.format(Locale.ROOT, "weather/today/l/%.2f,%.2f", city.latitude, city.longitude)
        // Also when nothing sensible is typed.
        city == null -> "https://yandex.ru/pogoda/"
        else -> String.format(Locale.ROOT, "https://yandex.ru/pogoda/?lat=%.2f&lon=%.2f", city.latitude, city.longitude)
    }
}

/** When to ask again and what is too old. Pure. */
object WeatherRhythm {
    const val FRESH = 30 * 60_000L
    /** In the power saving mode; less than [FIT], or the weather would disappear in between. */
    const val FRESH_ECO = 2 * 60 * 60_000L
    const val RETRY = 60_000L
    private const val FIT = 3 * 60 * 60_000L

    /** Until the next request, ms; [at] — when the last weather was received. A clock put back doesn't stop the requests. */
    fun wait(at: Long?, now: Long, eco: Boolean = false): Long = if (at == null || at > now) 0 else (at + (if (eco) FRESH_ECO else FRESH) - now).coerceAtLeast(0)
    fun isFit(at: Long, now: Long): Boolean = now - at in 0..FIT
}

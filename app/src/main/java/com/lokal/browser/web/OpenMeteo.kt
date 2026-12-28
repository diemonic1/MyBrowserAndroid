package com.lokal.browser.web

import com.lokal.browser.data.City
import com.lokal.browser.data.stringOrNull
import com.lokal.browser.l10n.L
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/** What the sky looks like; an icon for each (ui/WeatherIcon.kt). */
enum class Sky { Clear, PartlyCloudy, Cloudy, Fog, Drizzle, Rain, Snow, Thunder }

/** The weather at one moment: [celsius], the WMO [code], [at] — when it was received, ms. */
data class Weather(val celsius: Double, val code: Int, val isDay: Boolean, val at: Long) {
    val sky: Sky get() = when (code) {
        0, 1 -> Sky.Clear
        2 -> Sky.PartlyCloudy
        45, 48 -> Sky.Fog
        in 51..57 -> Sky.Drizzle
        in 61..67, in 80..82 -> Sky.Rain
        in 71..77, 85, 86 -> Sky.Snow
        in 95..99 -> Sky.Thunder
        else -> Sky.Cloudy
    }

    val text: String get() = when (code) {
        0 -> L.t("weather.sky.clear")
        1 -> L.t("weather.sky.mostly_clear")
        2 -> L.t("weather.sky.partly_cloudy")
        3 -> L.t("weather.sky.overcast")
        45 -> L.t("weather.sky.fog")
        48 -> L.t("weather.sky.rime_fog")
        51, 53, 55 -> L.t("weather.sky.drizzle")
        56, 57 -> L.t("weather.sky.freezing_drizzle")
        61 -> L.t("weather.sky.light_rain")
        63 -> L.t("weather.sky.rain")
        65 -> L.t("weather.sky.heavy_rain")
        66, 67 -> L.t("weather.sky.freezing_rain")
        71 -> L.t("weather.sky.light_snow")
        73 -> L.t("weather.sky.snow")
        75 -> L.t("weather.sky.heavy_snow")
        77 -> L.t("weather.sky.snow_grains")
        80, 81 -> L.t("weather.sky.showers")
        82 -> L.t("weather.sky.heavy_showers")
        85, 86 -> L.t("weather.sky.snowfall")
        95, 97 -> L.t("weather.sky.thunderstorm")
        96, 99 -> L.t("weather.sky.thunderstorm_hail")
        else -> L.t("weather.sky.cloudy")
    }

    fun degrees(fahrenheit: Boolean): String {
        val n = (if (fahrenheit) celsius * 9 / 5 + 32 else celsius).roundToInt()
        return (if (n > 0) "+$n" else if (n < 0) "\u2212${-n}" else "0") + if (fahrenheit) " °F" else " °C"
    }

    fun toJson(): JSONObject = JSONObject().put("Celsius", celsius).put("Code", code).put("IsDay", isDay).put("At", at)

    companion object {
        fun fromJson(o: JSONObject): Weather? {
            val celsius = o.optDouble("Celsius")
            return if (celsius.isNaN()) null else Weather(celsius, o.optInt("Code", 3), o.optBoolean("IsDay", true), o.optLong("At"))
        }
    }
}

/** Open-Meteo.com: free, without a key, for non-commercial use (docs/agents/WEATHER.md). Not on the main thread; throws [IOException]. */
object OpenMeteo {
    const val SITE = "https://open-meteo.com/"

    fun weather(city: City, now: Long): Weather = parseWeather(get(weatherUrl(city)), now)
    fun cities(name: String): List<City> = parseCities(get("https://geocoding-api.open-meteo.com/v1/search?count=8&language=${L.base}&name=" + URLEncoder.encode(name.trim(), "UTF-8")))

    /** About a kilometre is enough. */
    fun weatherUrl(city: City): String =
        String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code,is_day", city.latitude, city.longitude)

    fun parseWeather(json: String, now: Long): Weather = try {
        val o = JSONObject(json).getJSONObject("current")
        Weather(o.getDouble("temperature_2m"), o.getInt("weather_code"), o.optInt("is_day", 1) != 0, now)
    } catch (e: JSONException) {
        throw IOException("Unexpected answer", e)
    }

    /** Nothing found — no list in the answer at all. */
    fun parseCities(json: String): List<City> = try {
        val list = JSONObject(json).optJSONArray("results")
        (0 until (list?.length() ?: 0)).mapNotNull { i ->
            val o = list!!.getJSONObject(i)
            val name = o.stringOrNull("name") ?: return@mapNotNull null
            val region = listOfNotNull(o.stringOrNull("country"), o.stringOrNull("admin1")).filter { it != name }.joinToString(", ")
            City(name, region, o.getDouble("latitude"), o.getDouble("longitude"))
        }.distinct()
    } catch (e: JSONException) {
        throw IOException("Unexpected answer", e)
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "MyBrowser")
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val part = ByteArray(8192)
                while (true) {
                    val n = input.read(part)
                    if (n < 0) break
                    out.write(part, 0, n)
                    if (out.size() > 200_000) throw IOException("Too long an answer")
                }
            }
            return out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }
}

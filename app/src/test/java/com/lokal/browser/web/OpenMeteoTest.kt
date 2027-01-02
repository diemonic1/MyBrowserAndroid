package com.lokal.browser.web

import com.lokal.browser.data.City
import com.lokal.browser.data.WeatherSite
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OpenMeteoTest {
    private fun at(celsius: Double, code: Int = 3) = Weather(celsius, code, true, 0)

    @Test fun degrees() {
        assertEquals("+4 °C", at(3.5).degrees(false))
        assertEquals("\u22124 °C", at(-4.2).degrees(false))
        // Never "−0" or "+0".
        assertEquals("0 °C", at(-0.4).degrees(false))
        assertEquals("+38 °F", at(3.5).degrees(true))
        assertEquals("\u22124 °F", at(-20.0).degrees(true))
    }

    @Test fun answer() {
        val w = OpenMeteo.parseWeather("""{"current":{"time":"2026-12-24T17:15","interval":900,"temperature_2m":3.5,"weather_code":3,"is_day":0}}""", 7)
        assertEquals(Weather(3.5, 3, false, 7), w)
        assertEquals(w, Weather.fromJson(JSONObject(w.toJson().toString())))
        for (bad in listOf("", "<html>", "{}", """{"current":{"temperature_2m":null,"weather_code":1}}""")) assertThrows(IOException::class.java) { OpenMeteo.parseWeather(bad, 0) }
    }

    @Test fun everyCodeHasItsSky() {
        val expected = mapOf(
            Sky.Clear to listOf(0, 1), Sky.PartlyCloudy to listOf(2), Sky.Cloudy to listOf(3), Sky.Fog to listOf(45, 48), Sky.Drizzle to listOf(51, 53, 55, 56, 57),
            Sky.Rain to listOf(61, 63, 65, 66, 67, 80, 81, 82), Sky.Snow to listOf(71, 73, 75, 77, 85, 86), Sky.Thunder to listOf(95, 96, 97, 99),
        )
        for ((sky, codes) in expected) for (code in codes) {
            assertEquals("$code", sky, at(0.0, code).sky)
            assertTrue("$code", at(0.0, code).text != "Облачно")
        }
    }

    @Test fun cities() {
        val list = OpenMeteo.parseCities("""{"results":[{"name":"Kazan","latitude":55.78874,"longitude":49.12214,"country":"Russia","admin1":"Tatarstan"},{"name":"Moscow","latitude":55.75,"longitude":37.62,"country":"Russia","admin1":"Moscow"}]}""")
        assertEquals(listOf("Russia, Tatarstan", "Russia"), list.map { it.region })
        assertEquals(emptyList<City>(), OpenMeteo.parseCities("""{"generationtime_ms":0.08}"""))
        assertTrue(OpenMeteo.weatherUrl(list[0]).contains("latitude=55.79&longitude=49.12&"))
    }

    @Test fun whatATapOpens() {
        val city = City("Kazan", "Russia", 55.78874, 49.12214)
        assertEquals("https://yandex.ru/pogoda/?lat=55.79&lon=49.12", weatherPage(WeatherSite.Yandex, "a.ru", city))
        assertEquals("https://www.gismeteo.ru/weather-sankt-peterburg-4079/", weatherPage(WeatherSite.Gismeteo, "", city))
        assertEquals("https://weather.com/weather/today/l/55.79,49.12", weatherPage(WeatherSite.WeatherCom, "", city))
        assertEquals("https://weather.com/", weatherPage(WeatherSite.WeatherCom, "", null))
        assertTrue(weatherPage(WeatherSite.Other, "https://rp5.ru/x?a=1", city) == "https://rp5.ru/x?a=1")
        assertTrue(weatherPage(WeatherSite.Other, " rp5.ru ", city).startsWith("https://rp5.ru"))
        for (bad in listOf("", "погода", "javascript:alert(1)", "file:///a")) assertEquals("https://yandex.ru/pogoda/", weatherPage(WeatherSite.Other, bad, null))
    }

    @Test fun rhythm() {
        val now = 100_000_000L
        assertEquals(0, WeatherRhythm.wait(null, now))
        assertEquals(WeatherRhythm.FRESH - 1000, WeatherRhythm.wait(now - 1000, now))
        assertEquals(0, WeatherRhythm.wait(now - WeatherRhythm.FRESH * 2, now))
        assertEquals(WeatherRhythm.FRESH_ECO - WeatherRhythm.FRESH * 2, WeatherRhythm.wait(now - WeatherRhythm.FRESH * 2, now, eco = true))
        assertTrue("shown until the next one", WeatherRhythm.isFit(now - WeatherRhythm.FRESH_ECO, now))
        // The phone's clock was put back.
        assertEquals(0, WeatherRhythm.wait(now + 5000, now))
        assertTrue(WeatherRhythm.isFit(now - 3_600_000, now))
        assertFalse(WeatherRhythm.isFit(now - 4 * 3_600_000, now))
    }
}

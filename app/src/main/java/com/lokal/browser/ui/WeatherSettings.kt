package com.lokal.browser.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lokal.browser.data.AppData
import com.lokal.browser.data.City
import com.lokal.browser.data.Settings
import com.lokal.browser.data.WeatherSite
import com.lokal.browser.l10n.L
import com.lokal.browser.web.OpenMeteo
import com.lokal.browser.web.WeatherNow
import com.lokal.browser.web.isWebUrl
import com.lokal.browser.web.siteAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/** The weather of [city] is asked while this is on the screen; [again] — another value asks at once. */
@Composable
internal fun KeepWeather(city: City?, again: Int = 0) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(city, lifecycle, again) {
        if (city != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { WeatherNow.keep(city) }
    }
}

/** What was found for the typed text; [cities] null — the search failed. */
private class CitiesFound(val cities: List<City>?)

@Composable
fun WeatherSettings() = SettingsPage(L.t("weather.title")) {
    val settings = AppData.settings
    val city = settings.weatherCity
    SwitchRow(L.t("weather.show"), settings.weatherOn) { on -> AppData.change { it.copy(weatherOn = on) } }

    SectionLabel(L.t("weather.city"), Modifier.padding(top = 12.dp))
    CitySearch { chosen -> AppData.change { it.copy(weatherCity = chosen) } }
    // Written down only when the finger lets go.
    var size by remember(settings.weatherSize) { mutableIntStateOf(settings.weatherSize) }
    if (city == null) Hint(L.t("weather.city_hint")) else CityWeather(city, size)

    SectionLabel(L.t("weather.temperature"), Modifier.padding(top = 12.dp))
    ChoiceRow(L.t("weather.celsius"), !settings.weatherFahrenheit) { AppData.change { it.copy(weatherFahrenheit = false) } }
    ChoiceRow(L.t("weather.fahrenheit"), settings.weatherFahrenheit) { AppData.change { it.copy(weatherFahrenheit = true) } }
    SectionLabel(L.t("weather.icon"), Modifier.padding(top = 12.dp))
    ChoiceRow(L.t("weather.icon_colored"), settings.weatherColored) { AppData.change { it.copy(weatherColored = true) } }
    ChoiceRow(L.t("weather.icon_plain"), !settings.weatherColored) { AppData.change { it.copy(weatherColored = false) } }

    SectionLabel(L.t("weather.size", "percent" to size), Modifier.padding(top = 12.dp))
    Slider(
        size.toFloat(), { size = (it / 5).roundToInt() * 5 }, Modifier.padding(horizontal = 16.dp).label(L.t("weather.size_label")),
        valueRange = Settings.WEATHER_SIZES.first.toFloat()..Settings.WEATHER_SIZES.last.toFloat(),
        onValueChangeFinished = { AppData.change { it.copy(weatherSize = size) } },
        colors = SliderDefaults.colors(thumbColor = Lk.accent, activeTrackColor = Lk.accent, inactiveTrackColor = Lk.border2),
    )

    SectionLabel(L.t("weather.tap_opens"), Modifier.padding(top = 12.dp))
    for ((site, name) in listOf(WeatherSite.Yandex to L.t("weather.site.yandex"), WeatherSite.Gismeteo to L.t("weather.site.gismeteo"), WeatherSite.WeatherCom to L.t("weather.site.weather_com"), WeatherSite.Other to L.t("weather.site.other")))
        ChoiceRow(name, settings.weatherSite == site) { AppData.change { it.copy(weatherSite = site) } }
    if (settings.weatherSite == WeatherSite.Other) {
        var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(settings.weatherSiteUrl)) }
        // Another one has come from another device; what is typed here is written down at once and never differs.
        LaunchedEffect(settings.weatherSiteUrl) { AppData.settings.weatherSiteUrl.let { if (typed.text != it) typed = TextFieldValue(it, TextRange(it.length)) } }
        val focus = LocalFocusManager.current
        LkTextField(
            typed, { new -> typed = new; if (new.text != settings.weatherSiteUrl) AppData.change { it.copy(weatherSiteUrl = new.text) } },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), L.t("weather.site.address"), KeyboardType.Uri,
        ) { focus.clearFocus() }
        if (siteAddress(typed.text)?.let(::isWebUrl) != true) Hint(L.t("weather.site.no_address_hint"))
    }

    SectionLabel(L.t("weather.source"), Modifier.padding(top = 12.dp))
    SourceLink(L.t("weather.source.data"), OpenMeteo.SITE)
    SourceLink(L.t("weather.source.license"), "https://creativecommons.org/licenses/by/4.0/")
    SourceLink(L.t("weather.source.cities"), "https://www.geonames.org/")
    Hint(L.t("weather.source.hint"))
}

@Composable
private fun SourceLink(text: String, url: String) = Text(
    text, style = Lk.sansStyle(14.sp, color = Lk.accent),
    modifier = Modifier.fillMaxWidth().clickable { openInNewTab(url) }.padding(horizontal = 16.dp, vertical = 9.dp),
)

@Composable
private fun CitySearch(onChoose: (City) -> Unit) {
    val focus = LocalFocusManager.current
    var typed by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var found by remember { mutableStateOf<CitiesFound?>(null) }
    val name = typed.text.trim()
    LaunchedEffect(name) {
        // One letter finds nothing.
        if (name.length < 2) { found = null; return@LaunchedEffect }
        delay(400)
        found = try { CitiesFound(withContext(Dispatchers.IO) { OpenMeteo.cities(name) }) } catch (_: IOException) { CitiesFound(null) }
    }
    Column(Modifier.animateContentSize(Motion.move())) {
        LkTextField(typed, { typed = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), L.t("weather.find_city"), action = ImeAction.Search) { focus.clearFocus() }
        val answer = found ?: return@Column
        val cities = answer.cities
        when {
            cities == null -> Hint(L.t("weather.cities_no_connection"))
            cities.isEmpty() -> Hint(L.t("weather.cities_not_found"))
            else -> for (c in cities) Column(
                Modifier.fillMaxWidth().clickable {
                    typed = TextFieldValue()
                    found = null
                    focus.clearFocus()
                    onChoose(c)
                }.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(c.name, style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.region, style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The chosen city and what the weather is there: is it the right one. */
@Composable
private fun CityWeather(city: City, size: Int) {
    var again by remember { mutableIntStateOf(0) }
    KeepWeather(city, again)
    val settings = AppData.settings
    val weather = WeatherNow.of(city)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(Lk.card).padding(16.dp)) {
        Text(city.name, style = Lk.sansStyle(17.sp, FontWeight.SemiBold, Lk.white))
        if (city.region.isNotEmpty()) Text(city.region, style = Lk.sansStyle(13.sp, color = Lk.muted))
        when {
            weather != null -> {
                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text(weather.degrees(settings.weatherFahrenheit), style = Lk.sansStyle(28.sp * (size / 100f), color = Lk.white))
                    WeatherIcon(weather.sky, weather.isDay, settings.weatherColored, Lk.white, 38.dp * (size / 100f))
                }
                Text(weather.text, style = Lk.sansStyle(15.sp), modifier = Modifier.padding(top = 6.dp))
                Text(L.t("weather.received_at", "time" to (L.time().format(Instant.ofEpochMilli(weather.at).atZone(ZoneId.systemDefault())))), style = Lk.sansStyle(13.sp, color = Lk.muted))
            }
            WeatherNow.failed -> {
                Text(L.t("weather.not_received"), style = Lk.sansStyle(14.sp, color = Lk.muted), modifier = Modifier.padding(vertical = 10.dp))
                Box { PillButton(L.t("common.retry")) { again++ } }
            }
            else -> Text(L.t("weather.loading"), style = Lk.sansStyle(14.sp, color = Lk.muted), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

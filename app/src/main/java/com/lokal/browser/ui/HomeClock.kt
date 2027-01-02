package com.lokal.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lokal.browser.R
import com.lokal.browser.data.AppData
import com.lokal.browser.l10n.L
import com.lokal.browser.web.Weather
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.util.Locale

/** What the clock of the main screen says and in which colour. Pure. */
object ClockFace {
    /** The demo version (src/demo) shows the same time in every picture. */
    internal var now: () -> LocalDateTime = LocalDateTime::now

    /** The digits of the clock have no letters for PM, and on the phone's own screen there is none either. */
    fun time(at: LocalDateTime): String = L.time(bare = true).withLocale(Locale.ROOT).format(at)
    fun date(at: LocalDateTime): String = L.date("dates.home_clock").format(at)
    /** Until the next minute, ms. */
    fun untilNext(at: LocalDateTime): Long = 60_000L - at.second * 1000L - at.nano / 1_000_000

    /** Dark digits over a picture as light as [light], 0–1, under a haze of [hazeLight] and [haze] opacity. */
    fun isDark(light: Float, hazeLight: Float, haze: Float): Boolean = light * (1 - haze) + hazeLight * haze > 0.5f
}

// The start page of the PC version: Special Sans Digits, the same file; it has only the digits and the colon. The date there is in Roboto Light.
private val Digits = FontFamily(Font(R.font.clock_digits))
private val DarkInk = Color(0xFF1C1E21)

/** The time, the date under it and the [weather]; [size] — of the digits, whatever the phone's text size is. [alpha] is read while drawing. */
@Composable
internal fun HomeClock(dark: Boolean, size: Dp, top: Dp, weather: Weather?, onWeatherPlace: (Rect) -> Unit, alpha: () -> Float) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableStateOf(ClockFace.now()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = ClockFace.now()
                delay(ClockFace.untilNext(now) + 20)
            }
        }
    }
    val density = LocalDensity.current
    val ink = if (dark) DarkInk else Color.White
    val shadow = if (dark) null else Shadow(Color(0x66000000), Offset(0f, 3f), 10f)
    fun style(font: FontFamily, height: Dp, weight: FontWeight) = with(density) {
        TextStyle(color = ink, fontFamily = font, fontWeight = weight, fontSize = height.toSp(), lineHeight = (height * 1.1f).toSp(), shadow = shadow, platformStyle = PlatformTextStyle(includeFontPadding = false))
    }
    Column(Modifier.fillMaxWidth().offset(y = top).graphicsLayer { this.alpha = alpha() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(ClockFace.time(now), style = style(Digits, size, FontWeight.Normal), maxLines = 1, softWrap = false)
        Text(ClockFace.date(now), style = style(FontFamily.SansSerif, (size * 0.19f).coerceAtLeast(16.dp), FontWeight.Light), maxLines = 1, softWrap = false)
        if (weather != null) {
            val height = (size * 0.24f).coerceAtLeast(19.dp) * (AppData.settings.weatherSize / 100f)
            Row(Modifier.padding(top = size * 0.1f).appear(1f).onGloballyPositioned { onWeatherPlace(it.boundsInRoot()) }, Arrangement.spacedBy(height * 0.4f), Alignment.CenterVertically) {
                Text(weather.degrees(AppData.settings.weatherFahrenheit), style = style(FontFamily.SansSerif, height, FontWeight.Light), maxLines = 1, softWrap = false)
                WeatherIcon(weather.sky, weather.isDay, AppData.settings.weatherColored, ink, height * 1.35f, Modifier.label(weather.text))
            }
        }
    }
}

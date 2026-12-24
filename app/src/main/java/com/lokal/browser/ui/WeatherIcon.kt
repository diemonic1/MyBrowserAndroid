package com.lokal.browser.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import com.lokal.browser.web.Sky
import kotlin.math.cos
import kotlin.math.sin

/** The sky as an icon: in its own colours, or a line drawing in [ink]. */
@Composable
internal fun WeatherIcon(sky: Sky, isDay: Boolean, colored: Boolean, ink: Color, size: Dp, modifier: Modifier = Modifier) {
    if (!colored) return Icon(lineIcon(sky, isDay), null, modifier.size(size), tint = ink)
    // Drawn on a field of 24×24.
    Canvas(modifier.size(size)) { scale(this.size.width / 24, Offset.Zero) { drawSky(sky, isDay) } }
}

private fun lineIcon(sky: Sky, isDay: Boolean): ImageVector = when (sky) {
    Sky.Clear -> if (isDay) Lucide.Sun else Lucide.Moon
    Sky.PartlyCloudy -> if (isDay) Lucide.CloudSun else Lucide.CloudMoon
    Sky.Cloudy -> Lucide.Cloud
    Sky.Fog -> Lucide.CloudFog
    Sky.Drizzle -> Lucide.CloudDrizzle
    Sky.Rain -> Lucide.CloudRain
    Sky.Snow -> Lucide.CloudSnow
    Sky.Thunder -> Lucide.CloudLightning
}

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

// The outlines of Lucide's cloud and moon, filled.
private val CloudShape by lazy { path("M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z") }
private val MoonShape by lazy { path("M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401") }
private val BoltShape by lazy { path("M13.2 12.5L8.8 18h3l-1.3 5 5-6.3h-3.1l1.9-4.2Z") }

private val SunColor = Color(0xFFFFB81C)
private val MoonColor = Color(0xFFF3CE6B)
private val RainColor = Color(0xFF3FA2F7)
private val SnowColor = Color(0xFF8CCBFA)
// Seen both over a white picture and over a black one.
private val LightCloud = Brush.verticalGradient(listOf(Color(0xFFE6EDF5), Color(0xFFA9BACD)), 5f, 19f)
private val DarkCloud = Brush.verticalGradient(listOf(Color(0xFFB4C1D0), Color(0xFF7D8DA1)), 5f, 19f)

private fun DrawScope.drawSky(sky: Sky, isDay: Boolean) {
    when (sky) {
        Sky.Clear -> light(isDay, 12f, 12f, 1f)
        Sky.PartlyCloudy -> { light(isDay, 15.5f, 8.5f, 0.72f); cloud(LightCloud, 0f, 5.2f, 0.82f) }
        Sky.Cloudy -> { cloud(DarkCloud, 8.5f, 1f, 0.62f); cloud(LightCloud, 0f, 3f, 0.88f) }
        Sky.Fog -> {
            cloud(LightCloud, 1.5f, -2.5f, 0.86f)
            for ((y, x) in listOf(17.5f to 4f, 21f to 7f)) stroke(Color(0xFFA9BACD), x, y, 24f - x, y)
        }
        Sky.Drizzle -> { cloud(LightCloud, 1.5f, -2.5f, 0.86f); for (x in listOf(8f, 12.5f, 17f)) stroke(RainColor, x, 17.5f, x - 0.6f, 19.3f) }
        Sky.Rain -> { cloud(DarkCloud, 1.5f, -2.5f, 0.86f); for ((i, x) in listOf(8f, 12.5f, 17f).withIndex()) stroke(RainColor, x, 17f, x - 1.4f, if (i == 1) 22.5f else 21f) }
        Sky.Snow -> { cloud(LightCloud, 1.5f, -2.5f, 0.86f); for ((x, y) in listOf(7.5f to 17.8f, 12f to 19f, 16.5f to 17.8f, 9.5f to 22f, 14.5f to 22f)) drawCircle(SnowColor, 1.15f, Offset(x, y)) }
        Sky.Thunder -> { cloud(DarkCloud, 1.5f, -2.5f, 0.86f); drawPath(BoltShape, SunColor) }
    }
}

private fun DrawScope.light(isDay: Boolean, x: Float, y: Float, size: Float) = withTransform({ translate(x - 12f * size, y - 12f * size); scale(size, size, Offset.Zero) }) {
    if (!isDay) return@withTransform drawPath(MoonShape, MoonColor)
    drawCircle(SunColor, 5f, Offset(12f, 12f))
    for (i in 0 until 8) {
        val (dx, dy) = cos(i * Math.PI / 4).toFloat() to sin(i * Math.PI / 4).toFloat()
        stroke(SunColor, 12 + dx * 7.8f, 12 + dy * 7.8f, 12 + dx * 10.3f, 12 + dy * 10.3f)
    }
}

private fun DrawScope.cloud(color: Brush, x: Float, y: Float, size: Float) = withTransform({ translate(x, y); scale(size, size, Offset.Zero) }) { drawPath(CloudShape, color) }

private fun DrawScope.stroke(color: Color, x: Float, y: Float, toX: Float, toY: Float) = drawLine(color, Offset(x, y), Offset(toX, toY), 1.8f, StrokeCap.Round)

package com.lokal.browser.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.lokal.browser.R

/** The dark theme, from VideoPlayer_Android ui/Theme.kt. */
object Lk {
    val bg = Color(0xFF161616)
    val surface = Color(0xFF161616)
    val elevated = Color(0xFF181818)
    val card = Color(0xFF202020)
    val border = Color(0xFF2A2A2A)
    val border2 = Color(0xFF333333)
    val text = Color(0xFFE8E8E8)
    val muted = Color(0xFF888888)
    val subtle = Color(0xFF555555)
    val white = Color.White
    val red = Color(0xFFFF5757)

    /** Soft pink: the default accent of the PC version and of Video Player. */
    val accent = Color(0xFFFFD6F0)

    /** Text/icons drawn on an accent fill. */
    val onAccent = Color(0xFF161616)

    @OptIn(ExperimentalTextApi::class)
    private fun sans(weight: Int) = Font(R.font.dm_sans, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

    val Sans = FontFamily(sans(400), sans(500), sans(600), sans(700))
    val Mono = FontFamily(Font(R.font.dm_mono_regular, FontWeight.Normal), Font(R.font.dm_mono_medium, FontWeight.Medium))

    fun sansStyle(size: TextUnit, weight: FontWeight = FontWeight.Normal, color: Color = text) =
        TextStyle(fontFamily = Sans, fontSize = size, fontWeight = weight, color = color)

    /** DM Mono: headers, numbers and times (PC "font-display"). */
    fun monoStyle(size: TextUnit, color: Color = muted, spacing: TextUnit = 0.sp, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = Mono, fontSize = size, color = color, letterSpacing = spacing, fontWeight = weight)

    /** "tracking-widest" uppercase labels. */
    fun label(size: TextUnit = 11.sp, color: Color = muted) = monoStyle(size, color, 0.1.em)
}

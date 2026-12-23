package com.lokal.browser.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.scale
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The colour of a site's capsule on the main screen, by its icon. */
object IconColors {
    /** For grey icons and sites without one. */
    const val NEUTRAL = 0xFF4A4D52.toInt()
    private const val SIDE = 32
    private const val HUES = 24
    /** White text on it is easy to read: 4.5 to 1. */
    private const val LIGHTEST = 0.18f
    private const val DARKEST = 0.05f

    /** By the picture itself: a new icon is another one. */
    private val known = WeakHashMap<ImageBitmap, Look>()

    /** The capsule's colour and that of the circle under the icon. */
    class Look(val capsule: Color, val circle: Color)

    private val Light = Color(0xFFE9E8EC)
    private val Dark = Color(0xFF26282B)
    val None = Look(Color(NEUTRAL), Light)

    /** Counted once for every icon. Main thread. */
    fun of(icon: ImageBitmap?): Look = if (icon == null) None else known.getOrPut(icon) {
        val small = icon.asAndroidBitmap().scale(SIDE, SIDE)
        val pixels = IntArray(SIDE * SIDE)
        small.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
        Look(Color(calm(pixels)), if (isWhite(pixels)) Dark else Light)
    }

    /** A white sign on nothing: on a light circle it can't be seen. Pure. */
    fun isWhite(pixels: IntArray): Boolean {
        val seen = pixels.filter { it ushr 24 > 127 }
        return seen.isNotEmpty() && seen.size < pixels.size * 0.85f && seen.count { luminance(it) > 0.6f } > seen.size * 0.8f
    }

    /** The main colour of the picture made calm enough for white text; [NEUTRAL], if it has none. Pure, tested in IconColorsTest. */
    fun calm(pixels: IntArray): Int {
        val weights = FloatArray(HUES)
        val sums = Array(HUES) { FloatArray(3) }
        var seen = 0f
        for (p in pixels) {
            val alpha = (p ushr 24) / 255f
            if (alpha < 0.5f) continue
            seen += alpha
            val (r, g, b) = rgb(p)
            val top = max(r, max(g, b))
            val spread = top - min(r, min(g, b))
            // Greys, nearly black and nearly white say nothing.
            if (spread < 0.15f) continue
            val weight = alpha * spread
            val bin = (hue(r, g, b, top, spread) * HUES).toInt() % HUES
            weights[bin] += weight
            sums[bin].let { it[0] += r * weight; it[1] += g * weight; it[2] += b * weight }
        }
        // A colour may lie across the border of two bins.
        fun around(i: Int) = weights[i] + (weights[(i + 1) % HUES] + weights[(i + HUES - 1) % HUES]) / 2
        val best = weights.indices.maxBy(::around)
        if (seen == 0f || weights.sum() / seen < 0.04f || weights[best] == 0f) return NEUTRAL
        val c = sums[best].map { it / weights[best] }
        val top = c.max()
        val low = c.min()
        val hue = hue(c[0], c[1], c[2], top, top - low)
        val light = (top + low) / 2
        val saturation = ((top - low) / (1 - abs(2 * light - 1)).coerceAtLeast(0.01f)).coerceIn(0.3f, 0.62f)
        // How light a colour looks depends on its hue: yellow has to be made much darker than blue.
        var l = light.coerceIn(0.2f, 0.6f)
        while (l > 0.05f && luminance(fromHsl(hue, saturation, l)) > LIGHTEST) l -= 0.01f
        while (l < 0.6f && luminance(fromHsl(hue, saturation, l)) < DARKEST) l += 0.01f
        return fromHsl(hue, saturation, l)
    }

    /** As in WCAG, 0–1. */
    fun luminance(color: Int): Float {
        fun linear(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        val (r, g, b) = rgb(color)
        return 0.2126f * linear(r) + 0.7152f * linear(g) + 0.0722f * linear(b)
    }

    private fun rgb(p: Int) = floatArrayOf((p shr 16 and 255) / 255f, (p shr 8 and 255) / 255f, (p and 255) / 255f)

    /** 0–1 round the circle, red is 0. */
    private fun hue(r: Float, g: Float, b: Float, top: Float, spread: Float): Float {
        if (spread == 0f) return 0f
        val sixth = when (top) { r -> (g - b) / spread; g -> 2 + (b - r) / spread; else -> 4 + (r - g) / spread }
        return ((sixth + 6) % 6) / 6
    }

    private fun fromHsl(h: Float, s: Float, l: Float): Int {
        val c = (1 - abs(2 * l - 1)) * s
        fun part(shift: Float): Int {
            val at = (h * 6 + shift) % 6
            return ((l - c / 2 + c * (abs(at - 3) - 1).coerceIn(0f, 1f)) * 255 + 0.5f).toInt()
        }
        return (255 shl 24) or (part(0f) shl 16) or (part(4f) shl 8) or part(2f)
    }
}

package com.lokal.browser.data

/**
 * The colour of a profile. Not chosen — it is counted from the id: looks random, but is the same on all devices and isn't kept anywhere.
 * The palette, the count and the examples are a part of the protocol (SYNC.md, 5.1; `profileColor` of sync-vectors.json; PC Core/ProfileColor.cs).
 */
object ProfileColor {
    /** The order matters: it decides which colour a profile gets. */
    val PALETTE = listOf(
        "#FF4060", "#C43300", "#EE7430", "#946320", "#C29200", "#8AA80F",
        "#0A8F35", "#22AD96", "#107C96", "#1FA2FF", "#2F5FD0", "#CC1A73",
    )
    private val COLOR = Regex("#[0-9A-Fa-f]{6}")

    /** FNV-1a, 32 bits, of UTF-8. */
    fun hashOf(id: String): UInt = id.toByteArray().fold(2166136261u) { h, b -> (h xor b.toUByte().toUInt()) * 16777619u }

    fun default(id: String): String = PALETTE[(hashOf(id) % PALETTE.size.toUInt()).toInt()]

    /** What to show the profile with. */
    fun of(p: ProfileInfo): String = normal(p.color) ?: default(p.id)

    /** `#RRGGBB` in capital letters; null — not a colour. */
    fun normal(text: String?): String? = text?.takeIf(COLOR::matches)?.uppercase()

    fun rgb(color: String): Int = color.drop(1).toInt(16)

    /** A white letter can't be seen on a light colour. */
    fun needsDarkLetter(color: String): Boolean = rgb(color).let { 299 * (it shr 16) + 587 * (it shr 8 and 255) + 114 * (it and 255) } > 160_000
}

/** A colour as the palette on the screen has it. [hue] — 0..360, the rest — 0..1. */
data class Hsv(val hue: Float, val saturation: Float, val value: Float) {
    fun toColor(): String {
        fun part(n: Int): Int {
            val k = (n + hue / 60) % 6
            return Math.round(255 * value * (1 - saturation * minOf(k, 4 - k).coerceIn(0f, 1f)))
        }
        return "#%02X%02X%02X".format(java.util.Locale.ROOT, part(5), part(3), part(1))
    }

    companion object {
        fun of(color: String): Hsv {
            val rgb = ProfileColor.rgb(color)
            val r = (rgb shr 16) / 255f
            val g = (rgb shr 8 and 255) / 255f
            val b = (rgb and 255) / 255f
            val max = maxOf(r, g, b)
            val d = max - minOf(r, g, b)
            val hue = when {
                d == 0f -> 0f
                max == r -> ((g - b) / d + 6) % 6
                max == g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            }
            return Hsv(hue * 60, if (max == 0f) 0f else d / max, max)
        }
    }
}

package com.lokal.browser.web

import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * A piece of a phrase — one text node of the page. [bare] — the text lies right in the paragraph (not in a link or bold),
 * [keep] — code and the like: the translator sees it for the sense, but on the page it doesn't change.
 */
data class TextPart(val text: String, val bare: Boolean, val keep: Boolean)

/**
 * Google Translate without a key (PC Core/Translation/PageTranslator.cs). Unofficial: Google may limit or close it. A phrase
 * goes whole, with marks around its pieces (`<a i=0>…</a>`), so links stay on their own words. Everything but [translate] is pure.
 */
object Translator {
    private const val ADDRESS = "https://translate.googleapis.com/translate_a/t?client=gtx&format=html"
    private const val TIMEOUT_MS = 15_000

    /** The server refused: asking again at once is no use. */
    class Refused(code: Int) : IOException("Translator answered $code")

    /** Not on the main thread. For every phrase — as many pieces as it had. [from] "" — the translator finds out itself. */
    fun translate(phrases: List<List<TextPart>>, from: String, to: String, userAgent: String): List<List<String>> {
        if (phrases.isEmpty()) return emptyList()
        val body = phrases.joinToString("&") { "q=" + encode(encodeParts(it)) }.toByteArray()
        val url = "$ADDRESS&sl=${encode(code(from))}&tl=${encode(code(to))}"
        var attempt = 0
        while (true) {
            try {
                val html = parse(post(url, body, userAgent))
                if (html.size != phrases.size) throw IOException("The translator returned another number of phrases")
                return phrases.mapIndexed { i, p -> decodeParts(p, html[i]) }
            } catch (e: Refused) {
                throw e
            } catch (e: IOException) {
                if (++attempt > 2) throw e
                Thread.sleep(400L * attempt)
            }
        }
    }

    private fun post(url: String, body: ByteArray, userAgent: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            // Android's own names the phone's model.
            c.setRequestProperty("User-Agent", userAgent)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            if (code in 400..499) throw Refused(code)
            if (code != 200) throw IOException("Translator answered $code")
            return c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    private fun code(lang: String) = when (lang) { "" -> "auto"; "zh" -> "zh-CN"; "he" -> "iw"; else -> lang }

    /** A list of strings, and when the language was to be found out — of pairs [translation, language]. */
    fun parse(json: String): List<String> = try {
        val list = JSONArray(json)
        (0 until list.length()).map { i -> list.optJSONArray(i)?.optString(0) ?: list.optString(i) }
    } catch (e: JSONException) {
        throw IOException("The translator's answer is not understood", e)
    }

    // ───────────────────────────── marks ─────────────────────────────

    private val TAG = Regex("<a i=\"?(\\d+)\"?>|</a>|<br ?/?>|<[^>]*>")

    fun encodeParts(parts: List<TextPart>): String =
        if (parts.size == 1) escape(parts[0].text.trim())
        else parts.withIndex().joinToString("") { (i, p) -> "<a i=$i>${escape(p.text)}</a>" }

    /** A line break matters only where the page shows it (the script removes the others) — as a `br` tag. */
    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>")

    private class Placed(val node: Int, val text: String, val source: Int)

    /**
     * Lays the translation out over the pieces. The translator changes the order of words («John's <a>red car</a>» →
     * «<a>Красная машина</a> Джона»), but the nodes of the page stand still, so plain text goes into the node on the right side of the link.
     */
    fun decodeParts(parts: List<TextPart>, html: String): List<String> {
        val pieces = pieces(html)
        val result = Array(parts.size) { "" }
        val last = parts.size - 1
        if (parts.size == 1) {
            val source = parts[0].text
            val text = pieces.joinToString("") { it.second }.trim()
            return listOf(lead(source) + text + if (source.isNotBlank()) trail(source) else "")
        }
        fun known(i: Int) = i in parts.indices
        val fixedOrder = pieces.map { it.first }.filter { known(it) && !parts[it].bare }
        val monotonic = fixedOrder.zipWithNext().all { (a, b) -> a <= b }
        var placed = emptyList<Placed>()
        var at = -1 // the last piece that stands still (a link, bold)
        for ((k, piece) in pieces.withIndex()) {
            val index = piece.first
            val text = piece.second.trim(' ')
            if (text.isEmpty()) continue
            var node: Int
            if (known(index) && (!monotonic || !parts[index].bare)) node = index
            else {
                val next = if (!monotonic) parts.size else pieces.drop(k + 1).map { it.first }.firstOrNull { known(it) && !parts[it].bare } ?: parts.size
                node = if (index > at && index < next) index else -1
                if (node < 0) for (j in at + 1 until next) if (parts[j].bare) node = j
                if (node < 0) node = if (at >= 0) at else minOf(next, last)
            }
            if (known(index) && !parts[index].bare) at = index
            placed = placed + Placed(node, text, index)
        }
        if (!monotonic) placed = placed.sortedBy { it.node }
        for ((k, p) in placed.withIndex()) {
            val before = placed.getOrNull(k - 1)
            if (before != null && spaced(parts, before, p)) {
                // The space goes into plain text, not into a link: the underline doesn't stick out.
                val between = (before.node + 1 until p.node).firstOrNull { parts[it].bare } ?: -1
                if (between >= 0 && result[between].isEmpty()) result[between] = " "
                else if (p.node == before.node || parts[p.node].bare && !parts[before.node].bare || parts[before.node].keep) result[p.node] += " "
                else result[before.node] += " "
            }
            result[p.node] += p.text
        }
        for (i in parts.indices) if (parts[i].keep) result[i] = parts[i].text
        if (!parts[0].keep) result[0] = lead(parts[0].text) + result[0].trimStart(' ')
        if (!parts[last].keep) result[last] = result[last].trimEnd(' ') + trail(parts[last].text)
        return result.toList()
    }

    /** The translator always puts a space by the marks, even before a comma. */
    private fun spaced(parts: List<TextPart>, a: Placed, b: Placed): Boolean {
        if (a.text.last() in "\n([«“„" || b.text.first() in "\n,.;:!?)]»”…%") return false
        // The pieces were written together («1<sup>st</sup>») — so they stay.
        if (a.source >= 0 && b.source == a.source + 1 && b.source < parts.size) return trail(parts[a.source].text).isNotEmpty() || lead(parts[b.source].text).isNotEmpty()
        return true
    }

    private fun pieces(html: String): List<Pair<Int, String>> {
        val list = ArrayList<Pair<Int, String>>()
        val text = StringBuilder()
        var index = -1
        var pos = 0
        fun flush() {
            if (text.isNotEmpty()) list += index to unescape(text.toString()).replace("\n ", "\n").replace(" \n", "\n")
            text.clear()
        }
        for (m in TAG.findAll(html)) {
            text.append(html, pos, m.range.first)
            pos = m.range.last + 1
            val number = m.groupValues[1]
            when {
                number.isNotEmpty() -> { flush(); index = number.toIntOrNull() ?: -1 }
                m.value == "</a>" -> { flush(); index = -1 }
                m.value.startsWith("<br") -> text.append('\n')
            }
        }
        text.append(html, pos, html.length)
        flush()
        return list
    }

    private val ENTITY = Regex("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(\\w{2,8}));")
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "laquo" to "«", "raquo" to "»",
        "mdash" to "—", "ndash" to "–", "hellip" to "…", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "bdquo" to "„",
        "copy" to "©", "reg" to "®", "trade" to "™", "euro" to "€", "times" to "×", "middot" to "·", "bull" to "•", "deg" to "°", "shy" to "\u00AD",
    )

    fun unescape(s: String): String = ENTITY.replace(s) { m ->
        val (dec, hex, name) = m.destructured
        val point = if (dec.isNotEmpty()) dec.toInt() else if (hex.isNotEmpty()) hex.toInt(16) else return@replace NAMED[name] ?: m.value
        if (Character.isValidCodePoint(point) && point != 0) String(Character.toChars(point)) else m.value
    }

    private fun lead(s: String) = s.takeWhile { it.isWhitespace() }
    private fun trail(s: String) = s.takeLastWhile { it.isWhitespace() }
}

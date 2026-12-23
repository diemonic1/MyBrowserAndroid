package com.lokal.browser.sync

import java.io.IOException
import java.math.BigDecimal

class JsonError(message: String) : IOException(message)

/**
 * JSON as text. Values written by another device have to be passed on exactly as they came (SYNC.md, 6), with fields and numbers this
 * phone knows nothing about, so they are not turned into objects: a file is only cut into the texts of its values.
 */
object JsonText {
    /** Name → the text of the value. */
    fun fields(text: String): LinkedHashMap<String, String> {
        val c = Cursor(text)
        val found = LinkedHashMap<String, String>()
        c.each('{', '}') { found[c.name()] = c.value() }
        c.end()
        return found
    }

    /** Texts of an array's values. */
    fun elements(text: String): List<String> {
        val c = Cursor(text)
        val found = ArrayList<String>()
        c.each('[', ']') { found += c.value() }
        c.end()
        return found
    }

    /** null — not a string. */
    fun string(text: String?): String? = if (text?.trimStart()?.startsWith('"') == true) Cursor(text).run { space(); string() } else null

    fun long(text: String?): Long? = text?.toLongOrNull() ?: text?.toBigDecimalOrNull()?.let {
        // toLong of something like 1e999999999 would take forever.
        if (it.precision() - it.scale() in -20..19) it.toLong() else null
    }

    /** The same JSON value, however it is written; null — no value. */
    fun same(a: String?, b: String?): Boolean = a == b || (a != null && b != null && parse(a) == parse(b))

    /** The value as Kotlin objects: Map, List, String, BigDecimal, Boolean, or null. */
    fun parse(text: String): Any? = Cursor(text).run { read().also { end() } }

    fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for ((i, ch) in s.withIndex()) when {
            ch == '"' || ch == '\\' -> append('\\').append(ch)
            ch < ' ' || ch == '\u2028' || ch == '\u2029' -> append("\\u%04x".format(ch.code))
            // Half of a character (a title cut in the middle of an emoji): the PC refuses to read a file with it.
            ch.isHighSurrogate() && s.getOrNull(i + 1)?.isLowSurrogate() != true -> append('\uFFFD')
            ch.isLowSurrogate() && s.getOrNull(i - 1)?.isHighSurrogate() != true -> append('\uFFFD')
            else -> append(ch)
        }
        append('"')
    }

    fun list(items: Iterable<String>): String = items.joinToString(",", "[", "]", transform = ::quote)

    /** [fields] are names and texts of values; those without a value are left out. */
    fun of(vararg fields: Pair<String, String?>): String = of(fields.asList())

    fun of(fields: Iterable<Pair<String, String?>>): String = buildString {
        append('{')
        for ((name, value) in fields) {
            if (value == null) continue
            if (length > 1) append(',')
            append(quote(name)).append(':').append(value)
        }
        append('}')
    }

    private const val MAX_DEPTH = 64

    private class Cursor(private val s: String) {
        private var i = 0
        private var depth = 0

        private fun fail(): Nothing = throw JsonError("Broken JSON at $i")
        fun space() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++ }
        private fun peek(): Char { space(); return if (i < s.length) s[i] else fail() }
        private fun take(ch: Char) { if (peek() != ch) fail(); i++ }
        fun end() { space(); if (i != s.length) fail() }

        inline fun each(open: Char, close: Char, item: () -> Unit) {
            take(open)
            if (++depth > MAX_DEPTH) fail()
            if (peek() == close) i++ else while (true) {
                item()
                if (peek() == ',') { i++; continue }
                take(close)
                break
            }
            depth--
        }

        fun name(): String { peek(); return string().also { take(':') } }

        fun string(): String {
            if (i >= s.length || s[i] != '"') fail()
            val from = ++i
            while (i < s.length && s[i] != '"' && s[i] != '\\') { if (s[i] < ' ') fail(); i++ }
            if (i < s.length && s[i] == '"') return s.substring(from, i++)
            val out = StringBuilder(s.substring(from, minOf(i, s.length)))
            while (i < s.length) {
                val ch = s[i++]
                when {
                    ch == '"' -> return out.toString()
                    ch < ' ' -> fail()
                    ch != '\\' -> out.append(ch)
                    else -> when (val e = if (i < s.length) s[i++] else fail()) {
                        '"', '\\', '/' -> out.append(e)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (i + 4 > s.length) fail()
                            var code = 0
                            repeat(4) { val d = Character.digit(s[i++], 16); if (d < 0) fail(); code = code * 16 + d }
                            out.append(code.toChar())
                        }
                        else -> fail()
                    }
                }
            }
            fail()
        }

        /** The text of the value; what is inside is checked but not read. */
        fun value(): String {
            peek()
            val from = i
            skip()
            return s.substring(from, i)
        }

        private fun skip() {
            when (peek()) {
                '{' -> each('{', '}') { peek(); skipString(); take(':'); skip() }
                '[' -> each('[', ']') { skip() }
                '"' -> skipString()
                else -> word()
            }
        }

        private fun skipString() {
            // A string without escapes, almost all of them, is passed without making a copy.
            var at = i + 1
            if (s[i] != '"') fail()
            while (at < s.length && s[at] != '"' && s[at] != '\\' && s[at] >= ' ') at++
            if (at < s.length && s[at] == '"') i = at + 1 else string()
        }

        fun read(): Any? = when (peek()) {
            '{' -> HashMap<String, Any?>().also { m -> each('{', '}') { val n = name(); m[n] = read() } }
            '[' -> ArrayList<Any?>().also { l -> each('[', ']') { l += read() } }
            '"' -> string()
            else -> word()
        }

        private fun word(): Any? {
            val from = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '-' || s[i] == '+' || s[i] == '.')) i++
            return when (val w = s.substring(from, i)) {
                "true" -> true
                "false" -> false
                "null" -> null
                else -> {
                    if (!NUMBER.matches(w)) fail()
                    val n = try { BigDecimal(w) } catch (_: ArithmeticException) { fail() } catch (_: NumberFormatException) { fail() }
                    // 1, 1.0 and 1e0 are one number.
                    if (n.signum() == 0) BigDecimal.ZERO else n.stripTrailingZeros()
                }
            }
        }
    }

    private val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
}

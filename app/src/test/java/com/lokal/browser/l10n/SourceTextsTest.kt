package com.lokal.browser.l10n

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The code and `ru.json` agree (docs/LOCALIZATION.md). About other languages it says nothing: they may lag behind. */
class SourceTextsTest {
    private val sources = File("src/main/java").walk().filter { it.extension == "kt" && it.parentFile?.name != "l10n" }.associateWith { it.readText() }
    private val file = File(Russian.FOLDER, "ru.json").readText()
    private val russian = JSONObject(file)
    private val texts = russian.keys().asSequence().toSet().filter { !it.startsWith("@") }

    /** Russian that stays in the code: which strings of which file, and why. */
    private val allowed = mapOf(
        // What people type to find a service.
        "web/Services.kt" to Regex("(?!.*\\p{Lu})[\\p{IsCyrillic}a-z0-9 ,]+"),
        // The keyboard: a word typed in another layout.
        "web/Suggest.kt" to Regex(Regex.escape("ёйцукенгшщзхъфывапролджэячсмитьбю.ёхъжэбю,")),
        // Letters only Belarusian and Ukrainian have.
        "web/PageLanguage.kt" to Regex("ўЎ|іїєґІЇЄҐ"),
        // The word the main profile is created with: a part of the sync protocol, on the screen — profiles.default_name.
        "data/MainName.kt" to Regex("Основной"),
    )

    @Test fun everyKeyInTheCodeHasAText() {
        val missing = used().filter { (key, _) -> key !in texts }
        assertTrue("Missing in ru.json: $missing", missing.isEmpty())
    }

    @Test fun everyTextIsUsed() {
        val used = used().map { it.first }.toSet()
        val prefixes = sources.values.flatMap { Regex("// l10n-keys: ([\\w.*, ]+)").findAll(it).toList() }.flatMap { it.groupValues[1].split(',') }.map { it.trim().removeSuffix("*") }
        val extra = texts.filter { key -> key !in used && prefixes.none { it.isNotEmpty() && key.startsWith(it) } }
        assertTrue("Extra in ru.json: $extra", extra.isEmpty())
    }

    @Test fun keysAreLiteral() {
        val computed = sources.filter { (_, t) -> "// l10n-keys:" !in t }.flatMap { (f, t) -> Regex("\\bL\\.(t|date)\\((?!\\s*\"[^\"$]*\")").findAll(t).map { "${f.name}: ${t.substring(it.range.first).take(40)}" } }
        assertTrue("A key must be a string (or a // l10n-keys: comment is needed): $computed", computed.isEmpty())
    }

    @Test fun keysAndPluralsAreInOrder() {
        for (key in texts) {
            assertTrue("Key $key: area.name in lowercase letters", Regex("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+").matches(key))
            val value = russian.get(key)
            if (value is JSONObject) assertEquals("Forms of $key", setOf("one", "few", "many", "other"), value.keys().asSequence().toSet()) else assertTrue("$key is not a text", value is String)
        }
        assertEquals("One line per key", russian.length() + 2, file.trimEnd().lines().size)
        assertTrue("BOM", !file.startsWith("\uFEFF"))
    }

    @Test fun noTextsInTheCode() {
        val left = sources.flatMap { (f, t) ->
            val allow = allowed.entries.firstOrNull { f.invariantSeparatorsPath.endsWith("/" + it.key) }?.value
            literals(t).filter { CYRILLIC.containsMatchIn(it) && allow?.matches(it) != true }.map { "${f.name}: «$it»" }
        }
        assertTrue("Text in code, move it to ru.json: $left", left.isEmpty())
    }

    /** CLAUDE.md, "Language: English only": other languages live only in the translation files. Strings of the program are checked above, samples in tests may be in any language. */
    @Test fun commentsAndNamesAreInEnglish() {
        val stringOrComment = Regex("(//[^\\n]*|/\\*.*?\\*/)|\"\"\".*?\"\"\"|\"(?:\\\\.|\\$\\{(?:[^{}\"\\n]|\"[^\"\\n]*\")*\\}|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'", RegexOption.DOT_MATCHES_ALL)
        val files = File("src").walk().filter { it.extension in setOf("kt", "js") } + File("../tools").walk().filter { it.extension in setOf("sh", "py", "js", "mjs") } + File("..").listFiles()!!.filter { it.extension in setOf("ps1", "kts") }
        val left = files.flatMap { f ->
            val text = f.readText()
            val rest = if (f.extension in setOf("kt", "js", "mjs", "kts")) stringOrComment.replace(text) { m -> if (m.groupValues[1].isNotEmpty()) m.value else "\n".repeat(m.value.count { it == '\n' }) } else text
            rest.lines().withIndex().filter { CYRILLIC.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}: ${it.value.trim()}" }
        }.toList()
        assertTrue("Only English in comments, names and scripts:\n" + left.joinToString("\n"), left.isEmpty())
    }

    @Test fun literalsAreFound() {
        val q = "\"\"\""
        assertEquals(listOf("а", "б  в", "г", "д\\\"", "е"), literals("/* \"x\" /* \"x\" */ */ f(\"а\") // \"x\"\n'\"' + \"б \${if (x) { \"г\" } else 1} в\" + \"д\\\"\" + ${q}е$q"))
    }

    private fun used() = sources.flatMap { (f, t) -> Regex("\\bL\\.(?:t|date)\\(\\s*\"([^\"$]*)\"").findAll(t).map { it.groupValues[1] to f.name } }

    /** String literals of Kotlin without what is in `${}`; those inside it come after. */
    private fun literals(t: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        fun code(inside: Boolean) {
            var depth = 0
            while (i < t.length) {
                when {
                    t.startsWith("//", i) -> { i = t.indexOf('\n', i).let { if (it < 0) t.length else it }; continue }
                    t.startsWith("/*", i) -> {
                        var comments = 0
                        do {
                            if (t.startsWith("/*", i)) { comments++; i += 2 } else if (t.startsWith("*/", i)) { comments--; i += 2 } else i++
                        } while (comments > 0 && i < t.length)
                        continue
                    }
                    t[i] == '\'' -> { i = t.indexOf('\'', i + if (t[i + 1] == '\\') 3 else 2) + 1; continue }
                    t[i] == '"' -> {
                        val quote = if (t.startsWith("\"\"\"", i)) "\"\"\"" else "\""
                        i += quote.length
                        val at = out.size
                        out += ""
                        val text = StringBuilder()
                        while (i < t.length && !t.startsWith(quote, i)) {
                            if (t.startsWith("\${", i)) { i += 2; code(true) }
                            else if (quote.length == 1 && t[i] == '\\') { text.append(t, i, i + 2); i += 2 }
                            else text.append(t[i++])
                        }
                        i += quote.length
                        while (quote.length == 3 && i < t.length && t[i] == '"') { text.append('"'); i++ }
                        out[at] = text.toString()
                        continue
                    }
                    inside && t[i] == '{' -> depth++
                    inside && t[i] == '}' -> if (depth-- == 0) { i++; return }
                }
                i++
            }
        }
        code(false)
        return out
    }

    private companion object {
        val CYRILLIC = Regex("\\p{IsCyrillic}")
    }
}

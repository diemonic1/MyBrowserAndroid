package com.lokal.browser.l10n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Where the language files are. */
interface TextSource {
    /** Codes of all the languages there are. */
    fun codes(): List<String>
    /** Throws [IOException]. */
    fun read(code: String): String
}

/**
 * All texts the user sees: `L.t("tabs.closed_count", "count" to n)`. They live in `assets/locales/<code>.json`, rules — docs/LOCALIZATION.md.
 *
 * A text is looked for in the chosen language, then in English, then in Russian (the source, always whole), then the key itself is shown.
 * The language in use is a Compose state: a screen that has shown a text is drawn anew when the language changes. So texts are asked for
 * where they are shown, never kept in a `val` of an object, an enum or a file. Lookups are safe from any thread.
 */
object L {
    private const val DEFAULT = "en"
    private const val SOURCE = "ru"

    private var source: TextSource? = null
    private var system: () -> List<String> = { emptyList() }
    private var clock24: () -> Boolean = { true }
    private var problem: (String) -> Unit = {}
    private var chosen: String? = null
    private var texts by mutableStateOf(Texts(null, emptyList(), {}))
    private var phone24 by mutableStateOf(true)

    /** Another language is in use now; the main thread. For what Compose doesn't draw. */
    var onChange: () -> Unit = {}

    /** Before anything else, [choose] after it. [system] — languages of the phone, in the order of preference; [clock24] — its setting of the time. */
    @Synchronized
    fun start(source: TextSource, system: () -> List<String>, clock24: () -> Boolean = { true }, problem: (String) -> Unit) {
        this.source = source
        this.system = system
        this.clock24 = clock24
        phone24 = clock24()
        this.problem = problem
        names = null
        texts = Texts(null, emptyList(), problem)
    }

    /** Null, or a code that has no file, — as in the system. */
    @Synchronized
    fun choose(code: String?) {
        chosen = code
        load()
    }

    /** Languages of the phone or its setting of the time may have changed; of the latter it doesn't tell. The main thread. */
    @Synchronized
    fun systemChanged() {
        phone24 = clock24()
        load()
    }

    private fun load() {
        val files = source ?: return
        val codes = files.codes().toMutableList()
        val was = texts.language
        while (true) {
            val code = codes.firstOrNull { it == chosen } ?: LanguageMatch.pick(system(), codes) ?: codes.firstOrNull { it == DEFAULT } ?: codes.firstOrNull { it == SOURCE } ?: return
            if (code == was) { if (texts.isChosen != (code == chosen)) texts = texts.with(code == chosen); return }
            val file = read(files, code)
            // Broken: as if there were none.
            if (file == null) { codes -= code; continue }
            texts = Texts(file, listOf(DEFAULT, SOURCE).filter { it != code && it in codes }.map { lazy { read(files, it) } }, problem, code == chosen)
            if (was.isNotEmpty()) onChange()
            return
        }
    }

    private fun read(files: TextSource, code: String): TextFile? = try {
        TextFile.parse(code, files.read(code), problem)
    } catch (e: IOException) {
        problem("$code: $e")
        null
    }

    // ───────────────────────────── texts ─────────────────────────────

    /** The text of [key]; [args] go into its `{names}`. If it has plural forms, `count` chooses one. */
    fun t(key: String, vararg args: Pair<String, Any?>): String = texts.of(key, args)

    /** A date by the pattern that is the text of [key]: the time in it and the order of a numeric date are as the phone has them. */
    fun date(key: String): DateTimeFormatter = texts.date(key, is24, system().firstOrNull().orEmpty())

    /** 14:05 or 2:05 PM; [bare] — without PM. */
    fun time(seconds: Boolean = false, bare: Boolean = false): DateTimeFormatter {
        val pattern = if (seconds) "HH:mm:ss" else "HH:mm"
        return DateTimeFormatter.ofPattern(if (is24) pattern else DatePatterns.twelve(pattern, bare), locale)
    }

    /** In Russian always; in the rest — as the phone is set. */
    private val is24: Boolean get() = base == SOURCE || phone24

    /** «3,4» */
    fun number(value: Double, digits: Int): String = "%.${digits}f".format(locale, value)

    /** The code of the language in use, that is of its file. */
    val language: String get() = texts.language
    /** The same without a country and script: «pt», «zh». */
    val base: String get() = LanguageMatch.base(language)
    /** For services of the web: «pt», «zh-CN». */
    val web: String get() = LanguageMatch.web(language)
    val locale: Locale get() = texts.locale
    /** With a country: «ru-RU». */
    val regional: String get() = LanguageMatch.regional(language, system())

    // ───────────────────────────── the choice ─────────────────────────────

    /** False — as in the system, also when the chosen language has no file. */
    val isChosen: Boolean get() = texts.isChosen

    data class Language(val code: String, val name: String)

    /** The language in use, by its own name. */
    val current: Language get() = Language(language, texts.name)

    @Volatile private var names: List<Language>? = null

    /** Everything there is a file for. Reads them all, so not on the main thread. */
    fun languages(): List<Language> = names ?: source?.let { files ->
        files.codes().mapNotNull { code -> read(files, code)?.let { Language(code, it.name) } }.sortedBy { it.name.lowercase() }
    }.orEmpty().also { names = it }
}

/** The language in use with those that stand behind it. Doesn't change. */
private class Texts(private val first: TextFile?, private val others: List<Lazy<TextFile?>>, private val problem: (String) -> Unit, val isChosen: Boolean = false) {
    fun with(isChosen: Boolean) = Texts(first, others, problem, isChosen)

    val language: String = first?.code.orEmpty()
    val name: String = first?.name.orEmpty()
    val locale: Locale = Locale.forLanguageTag(language)
    private val dates = ConcurrentHashMap<Triple<String, Boolean, String>, DateTimeFormatter>()
    private val reported = ConcurrentHashMap.newKeySet<String>()

    private fun files(): Sequence<TextFile> = sequenceOf(first).plus(others.asSequence().map { it.value }).filterNotNull()

    fun of(key: String, args: Array<out Pair<String, Any?>>): String {
        for (file in files()) {
            val found = file.texts[key] ?: continue
            // By the rules of the language the text is really in.
            return fill(if (found is Map<*, *>) form(found, file.code, args) else found as String, args)
        }
        report("No text $key")
        return key
    }

    private fun form(forms: Map<*, *>, code: String, args: Array<out Pair<String, Any?>>): String {
        val count = args.firstOrNull { it.first == "count" }?.second
        val category = if (count is Int || count is Long) Plurals.category(code, (count as Number).toLong()) else "other"
        return (forms[category] ?: forms["other"] ?: forms.values.first()) as String
    }

    /** In one pass: braces inside a value stay as they are. */
    private fun fill(text: String, args: Array<out Pair<String, Any?>>): String {
        if (args.isEmpty() || '{' !in text) return text
        return HOLE.replace(text) { m -> args.firstOrNull { it.first == m.groupValues[1] }?.second?.toString() ?: m.value }
    }

    fun date(key: String, is24: Boolean, region: String): DateTimeFormatter = dates.getOrPut(Triple(key, is24, region)) {
        for (file in files()) {
            var pattern = file.texts[key] as? String ?: continue
            if (LanguageMatch.base(file.code) == "en" && region.isNotEmpty()) pattern = DatePatterns.regional(pattern, Locale.forLanguageTag(region))
            if (!is24) pattern = DatePatterns.twelve(pattern)
            try { return@getOrPut DateTimeFormatter.ofPattern(pattern, locale) } catch (_: IllegalArgumentException) { report("${file.code}: $key is not a pattern of a date") }
        }
        report("No date $key")
        DateTimeFormatter.ISO_LOCAL_DATE
    }

    private fun report(what: String) { if (reported.add(what)) problem(what) }

    private companion object {
        val HOLE = Regex("\\{(\\w+)\\}")
    }
}

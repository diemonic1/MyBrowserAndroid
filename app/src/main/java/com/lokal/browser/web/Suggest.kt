package com.lokal.browser.web

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.l10n.L
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** A line under the address being typed. [url] null — a search for [text]; [icon] — where a service's own icon is. */
data class Suggestion(val kind: Kind, val text: String, val url: String? = null, val icon: String? = null) {
    enum class Kind { Bookmark, Service, History, Search }
}

/** Suggestions (PC MainWindow.Suggest.cs): own bookmarks and history at once, the search engine's after a pause. */
object Suggest {
    private const val MAX_OWN = 5
    private const val MAX_WEB = 8

    /** Bookmarks first, then pages from the history that aren't among them; newer history first when equally good. */
    fun own(typed: String, bookmarks: Collection<Bookmark>, history: List<HistoryEntry>): List<Suggestion> {
        val variants = listOf(typed.lowercase(), KeyboardLayout.toRussian(typed), KeyboardLayout.toEnglish(typed)).distinct()
            .map { v -> v.split(' ').filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
        if (variants.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        fun <T> best(items: Collection<T>, kind: Suggestion.Kind, title: (T) -> String, url: (T) -> String?) = items
            .mapNotNull { item ->
                val u = url(item) ?: return@mapNotNull null
                variants.maxOf { score(title(item), u, it) }.takeIf { it > 0 }?.let { item to it }
            }
            .sortedByDescending { it.second }
            .filter { seen.add(key(url(it.first)!!)) }.take(MAX_OWN)
            .map { Suggestion(kind, title(it.first).ifBlank { shortAddress(url(it.first)!!) }, url(it.first)) }
        return best(bookmarks, Suggestion.Kind.Bookmark, { it.title }, { it.url }) +
            best(history, Suggestion.Kind.History, { it.title }, { it.url })
    }

    /** In the order of the screen, the first is the nearest to the finger. One address is there once: a bookmark, then a service, then a page from the history. */
    fun join(own: List<Suggestion>, services: List<Suggestion>, fromEngine: List<Suggestion>): List<Suggestion> {
        val (marks, history) = own.partition { it.kind == Suggestion.Kind.Bookmark }
        return (marks + services + history + fromEngine).distinctBy { it.url?.let(::key) ?: "? ${it.text}" }
    }

    /** Every word must be in the title or in the address; the beginning of a word is worth more. */
    fun score(title: String, url: String, words: List<String>): Int {
        val t = title.lowercase()
        val u = bare(url)
        var score = 0
        for (w in words) {
            val at = t.indexOf(w)
            score += when {
                at == 0 -> 30
                at > 0 && !t[at - 1].isLetterOrDigit() -> 22
                at > 0 -> 10
                u.startsWith(w) -> 18
                w in u -> 5
                else -> return 0
            }
        }
        return if (t.startsWith(words.joinToString(" "))) score + 20 else score
    }

    private fun bare(url: String) = url.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")

    private fun key(url: String) = bare(url).substringBefore('#').trimEnd('/')

    /** The search engine is asked only about a search: an address is nobody's business. */
    fun isForEngine(typed: String): Boolean = typed.trim().let { it.length >= 2 && "://" !in it && siteAddress(it) == null }

    /** Asks the engine; not on the main thread. */
    fun fetch(engine: SearchEngine, typed: String, userAgent: String): List<Suggestion> {
        val url = (if (engine == SearchEngine.Yandex) "https://suggest.yandex.ru/suggest-ff.cgi?uil=${L.web}&part="
        else "https://suggestqueries.google.com/complete/search?client=firefox&hl=${L.web}&ie=utf-8&oe=utf-8&q=") + encode(typed.trim())
        return parse(get(url, userAgent, 4000))
    }

    internal fun get(url: String, userAgent: String, timeout: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeout
            c.readTimeout = timeout
            // Android's own names the phone's model.
            c.setRequestProperty("User-Agent", userAgent)
            return c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    /** Both engines answer `["typed", ["suggestion", …]]`. */
    fun parse(json: String): List<Suggestion> {
        val list = JSONArray(json).optJSONArray(1) ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.opt(it) as? String }.filter { it.isNotEmpty() }.take(MAX_WEB)
            .map { Suggestion(Suggestion.Kind.Search, it) }
    }
}

/** Text typed in the wrong layout: «ghbdtn» → the Russian for "hello" (PC Core/KeyboardLayout.cs). The result is in lower case. */
object KeyboardLayout {
    private const val EN = "`qwertyuiop[]asdfghjkl;'zxcvbnm,./~{}:\"<>?"
    private const val RU = "ёйцукенгшщзхъфывапролджэячсмитьбю.ёхъжэбю,"
    private val enToRu = map(EN, RU)
    private val ruToEn = map(RU, EN)

    private fun map(from: String, to: String) = HashMap<Char, Char>().also { m -> from.forEachIndexed { i, c -> m.putIfAbsent(c, to[i]) } }

    fun toRussian(text: String) = convert(text, enToRu)
    fun toEnglish(text: String) = convert(text, ruToEn)

    private fun convert(text: String, map: Map<Char, Char>) = text.lowercase().map { map[it] ?: it }.joinToString("")
}

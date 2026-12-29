package com.lokal.browser.errors

/** Removes from an error's text everything that may be about the person (from Core/ErrorReports.cs, plus Android paths). */
object ErrorText {
    private const val MAX = 500
    private const val I = "(?<![\\p{L}\\d_-])"

    private val rules = listOf(
        // Addresses.
        Regex("$I[a-z][a-z0-9+.-]*://[^\\s\"'«»<>]+|$I(?:data|blob|mailto|about|javascript|intent|tel|file|content):[^\\s\"'«»<>]+", RegexOption.IGNORE_CASE) to "<address>",
        // Names in quotes, of any language of the app.
        Regex("«[^»]*»|\"[^\"\\r\\n]*\"|'[^'\\r\\n]*'|“[^”]*”|„[^“”]*[“”]|‚[^‘’]*[‘’]|「[^」]*」|『[^』]*』") to "<…>",
        // A path without quotes may have spaces: it goes with the rest of the line.
        Regex("$I[a-z]:[\\\\/][^\\r\\n]*|\\\\\\\\[^\\r\\n]*", RegexOption.IGNORE_CASE) to "<path>",
        Regex("(?<![\\p{L}\\d_/<.-])/[^\\s/]+/[^\\r\\n]*") to "<path>",
        Regex("[^\\s@<>()]+@[^\\s@<>()]+") to "<email>",
        Regex("$I(?:\\d{1,3}\\.){3}\\d{1,3}(?![\\p{L}\\d])") to "<ip>",
        // IPv6: at least three groups, so that times (12:30) stay.
        Regex("$I(?:[0-9a-f]{0,4}:){3,7}[0-9a-f]{0,4}(?![\\p{L}\\d:])", RegexOption.IGNORE_CASE) to "<ip>",
        // The name of a site or a file; native libraries are needed to make sense of the error.
        Regex("$I(?:[\\p{L}\\d_-]+\\.){1,60}(?!so(?![\\p{L}\\d]))\\p{Ll}{2,}(?::\\d+)?(?:/[^\\s]*)?(?![\\p{L}\\d.])") to "<name>",
    )

    /** [names] — words to remove as they are (the phone's name). */
    fun clean(text: String?, names: List<String> = emptyList()): String {
        if (text.isNullOrEmpty()) return ""
        var s = text.take(4000)
        for (name in names) if (name.length > 2) s = s.replace(name, "<name>", ignoreCase = true)
        for ((find, put) in rules) s = find.replace(s, Regex.escapeReplacement(put))
        return if (s.length > MAX) s.take(MAX) + "…" else s
    }
}

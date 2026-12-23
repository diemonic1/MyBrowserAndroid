package com.lokal.browser.ext

/**
 * An address pattern of a manifest (`matches`, `host_permissions`): `scheme://host/path`, `<all_urls>`. [regex] is written so that Kotlin and
 * JavaScript read it the same way: the engine's start scripts check it on the page itself. Pure.
 */
class MatchPattern private constructor(val text: String, private val scheme: String, private val host: String, private val port: String?, path: String) {
    val regex: String = buildString {
        append('^').append(if (scheme == "*") "https?" else scheme).append("://")
        // No "@" may get here: what stands before it is a name of a user, not a site.
        when {
            // Pages of extensions are nobody else's, whatever the pattern says.
            host == "*" -> append("(?![^/?#@]*\\.invalid[:/?#])[^/?#@]+")
            host.startsWith("*.") -> append("([^/:?#@]+\\.)?").append(quote(host.drop(2)))
            else -> append(quote(host))
        }
        if (host != "*") append(if (port == null) "(:[0-9]+)?" else if (port == "80" && scheme == "http" || port == "443" && scheme == "https") "(:$port)?" else ":$port")
        else if (port != null) append(":$port")
        append(wildcards(path)).append('$')
    }
    private val compiled = Regex(regex)

    /** Every site: Chrome says so in its warnings. */
    val isEverywhere: Boolean get() = host == "*"

    /** Any address of a site and its subdomains: only the host matters. Ad blockers name thousands of sites this way, and an expression for each would slow down every page. */
    val site: String? = host.drop(2).takeIf { scheme == "*" && host.startsWith("*.") && port == null && path == "/*" }

    /** The very host is named, without `*`: only so an extension may reach the local network. */
    fun names(host: String): Boolean = this.host.trim('[', ']').equals(host.trim('[', ']'), true)

    /** [url] — as `location.href` gives it. */
    fun matches(url: String): Boolean = compiled.containsMatchIn(clean(url))

    /** Where the engine has to look at all: it knows only sites, not paths. Null — everywhere. */
    fun origins(): List<String>? {
        if (host == "*" || port == null && scheme == "*" && host.startsWith("[")) return null
        val hosts = if (host.startsWith("*.")) listOf(host, host.drop(2)) else listOf(host)
        val schemes = if (scheme == "*") listOf("http", "https") else listOf(scheme)
        return schemes.flatMap { s -> hosts.map { "$s://$it" + if (port == null) "" else ":$port" } }
    }

    companion object {
        private val PATTERN = Regex("(\\*|https?)://(\\*|(?:\\*\\.)?[^/*:\\[\\]@?#\\s]+|\\[[0-9a-fA-F:.]+])(?::(\\*|\\d{1,5}))?(/.*)")

        /** Null — broken, or about something a phone has no pages of (`file:`, `ftp:`). */
        fun parse(text: String): MatchPattern? {
            if (text == "<all_urls>") return MatchPattern(text, "*", "*", null, "/*")
            val m = PATTERN.matchEntire(text) ?: return null
            val (scheme, host, port, path) = m.destructured
            if (host.lowercase().let { it == "*.invalid" || it.endsWith(".invalid") }) return null
            return MatchPattern(text, scheme, host.lowercase(), port.takeIf { it.isNotEmpty() && it != "*" }, path)
        }

        /** The part after `#` is not looked at. */
        fun clean(url: String) = url.substringBefore('#')

        fun quote(s: String) = buildString { for (c in s) { if (!c.isLetterOrDigit() && c != '_' && c != '-') append('\\'); append(c) } }
        fun wildcards(s: String) = s.split('*').joinToString(".*", transform = ::quote)

        /** `include_globs`: `*` — anything, `?` — one character. */
        fun glob(s: String) = "^" + s.split('*').joinToString(".*") { it.split('?').joinToString(".", transform = ::quote) } + "$"
    }
}

/** Which pages a group of scripts goes to. */
class PageRule(
    val matches: List<MatchPattern>, private val excludes: List<MatchPattern> = emptyList(),
    private val globs: List<String> = emptyList(), private val excludeGlobs: List<String> = emptyList(),
    val allFrames: Boolean = false, private val blank: Boolean = false,
) {
    private val includeRegex = globs.map { Regex(MatchPattern.glob(it)) }
    private val excludeRegex = excludeGlobs.map { Regex(MatchPattern.glob(it)) }

    /** [parent] — the address of the page around an empty frame (`about:blank`), if it could be read. */
    fun fits(url: String, isMain: Boolean, parent: String?): Boolean {
        if (!isMain && !allFrames) return false
        val address = MatchPattern.clean(if (isEmptyFrame(url)) parent?.takeIf { blank } ?: return false else url)
        return matches.any { it.matches(address) } && excludes.none { it.matches(address) } &&
            (globs.isEmpty() || includeRegex.any { it.containsMatchIn(address) }) && excludeRegex.none { it.containsMatchIn(address) }
    }

    /** The same rule for the script on the page. */
    fun toJson(): String = "{\"m\":${list(matches.filter { it.site == null }.map { it.regex })},\"x\":${list(excludes.filter { it.site == null }.map { it.regex })}," +
        "\"mh\":${list(matches.mapNotNull { it.site })},\"xh\":${list(excludes.mapNotNull { it.site })},\"g\":${list(globs.map(MatchPattern::glob))}," +
        "\"y\":${list(excludeGlobs.map(MatchPattern::glob))},\"all\":$allFrames,\"blank\":$blank}"

    private fun list(items: List<String>) = com.lokal.browser.sync.JsonText.list(items)

    /** Null — everywhere. */
    fun origins(): Set<String>? = matches.map { it.origins() ?: return null }.flatten().toSet()

    companion object { fun isEmptyFrame(url: String) = url.startsWith("about:") || url.startsWith("blob:") || url.startsWith("data:") }
}

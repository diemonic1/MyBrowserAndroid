package com.lokal.browser.ext

/** Kinds of requests as `declarativeNetRequest` names them; one bit for each. */
object NetType {
    const val MAIN = 1
    const val FRAME = 2
    const val STYLE = 4
    const val SCRIPT = 8
    const val IMAGE = 16
    const val FONT = 32
    const val XHR = 128
    const val PING = 256
    const val MEDIA = 1024
    const val OTHER = 8192

    private val NAMES = listOf(
        "main_frame", "sub_frame", "stylesheet", "script", "image", "font", "object", "xmlhttprequest", "ping", "csp_report", "media", "websocket", "webtransport", "other", "webbundle",
    )
    val ALL = (1 shl NAMES.size) - 1

    fun mask(names: Iterable<*>): Int = names.fold(0) { m, n -> NAMES.indexOf(n).let { if (it < 0) m else m or (1 shl it) } }

    /**
     * WebView doesn't say what a request is for, and `Sec-Fetch-Dest` isn't seen (docs/agents/WEBVIEW.md), so it is worked out from the headers and
     * the address. Not certain — several bits: a rule fits if any of them does.
     */
    fun guess(url: String, method: String, isMain: Boolean, initiatorIsOther: Boolean, header: (String) -> String?): Int {
        if (isMain) return MAIN
        val accept = header("Accept").orEmpty()
        if (accept.startsWith("text/html")) return FRAME
        if (accept.startsWith("text/css")) return STYLE
        if (accept.startsWith("image/")) return IMAGE
        // Never "maybe a ping": lists forbid every ping to another site (EasyPrivacy), and the video of YouTube comes as answers to POST.
        // Only `<a ping>` names itself; `sendBeacon` can't be told from `fetch` and is stopped by its address.
        if (method != "GET") return if (header("Content-Type").orEmpty().startsWith("text/ping") || header("Ping-To") != null) PING else XHR
        when (url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()) {
            "js", "mjs" -> return SCRIPT
            "woff2", "woff", "ttf", "otf", "eot" -> return FONT
            "mp4", "webm", "mp3", "m4a", "ogg", "wav", "flac", "aac", "mov" -> return MEDIA
            "css" -> return STYLE
            "png", "gif", "jpg", "jpeg", "webp", "avif", "svg", "ico" -> return IMAGE or XHR
            "json", "xml", "m3u8", "mpd", "ts", "m4s", "vtt" -> return XHR
        }
        if (header("Range") != null) return MEDIA
        if (accept.isNotEmpty() && accept != "*/*") return XHR
        // From another site `fetch` always names itself, an ordinary script doesn't.
        if (initiatorIsOther) return if (header("Origin") != null) XHR or SCRIPT else SCRIPT or MEDIA or OTHER
        return SCRIPT or XHR or OTHER
    }
}

/** Where a site ends and another begins: `a.example.co.uk` → `example.co.uk`. A short list instead of the whole Public Suffix List. Pure. */
object SiteDomain {
    private val SECOND = setOf("com", "co", "net", "org", "gov", "gob", "gouv", "edu", "ac", "mil", "nom", "sch", "govt")
    private val SOME = mapOf(
        "jp" to setOf("ne", "or", "go", "gr", "ad", "ed", "lg"), "kr" to setOf("or", "go", "ne", "re", "pe"), "th" to setOf("or", "go", "in", "mi"), "id" to setOf("go", "or", "web", "my"),
        "uk" to setOf("me", "ltd", "plc", "nhs", "police"), "in" to setOf("firm", "gen", "ind", "nic", "res"), "za" to setOf("web", "law"), "nz" to setOf("geek", "maori", "kiwi", "iwi", "school"),
        "br" to setOf("blog", "adv", "eco", "tv", "jus", "leg"), "tr" to setOf("gen", "web", "bel", "k12", "av", "bbs"), "pl" to setOf("waw", "info", "biz"), "ru" to setOf("msk", "spb", "nov", "pp"),
        "ua" to setOf("in", "kiev", "kyiv", "lviv", "kharkov", "kh", "od", "dp", "pp"), "at" to setOf("or", "gv"), "hu" to setOf("info"), "il" to setOf("muni", "k12"), "au" to setOf("id", "asn"),
    )
    private val HOSTING = setOf(
        "github.io", "gitlab.io", "blogspot.com", "pages.dev", "workers.dev", "netlify.app", "vercel.app", "web.app", "firebaseapp.com", "herokuapp.com", "appspot.com", "cloudfront.net", "azurewebsites.net",
        "azureedge.net", "wordpress.com", "myshopify.com", "tumblr.com", "narod.ru", "ucoz.ru", "neocities.org", "glitch.me", "fly.dev", "onrender.com", "surge.sh", "translate.goog", "fastly.net", "b-cdn.net",
    ).minus(setOf("wordpress.com", "tumblr.com"))

    fun of(host: String): String {
        if (host.isEmpty() || host.last().isDigit() || ':' in host) return host
        val last = host.lastIndexOf('.')
        if (last <= 0) return host
        val second = host.lastIndexOf('.', last - 1)
        if (second < 0) return host
        val zone = host.substring(last + 1)
        val name = host.substring(second + 1, last)
        val isPart = zone.length == 2 && (name in SECOND || name in SOME[zone].orEmpty()) || host.substring(second + 1) in HOSTING
        return if (!isPart) host.substring(second + 1) else host.substring(host.lastIndexOf('.', second - 1) + 1)
    }
}

/**
 * A request as the rules look at it. [initiator] and [top] — hosts of the frame that asks and of the tab's page; null — nobody (an address
 * typed by the user). [tab] — -1: a service worker. Everything the indexes need is counted here once. Pure.
 */
class NetRequest(url: String, val types: Int, val method: String, val initiator: String?, val top: String?, val tab: Int) {
    val url: String = url.substringBefore('#').let { if (it.length > MAX_URL) it.substring(0, MAX_URL) else it }
    val bytes = ByteArray(this.url.length) { i -> this.url[i].let { if (it.code < 128) it.code.toByte() else '?'.code.toByte() } }
    val lower = ByteArray(bytes.size) { i -> bytes[i].let { if (it in 65..90) (it + 32).toByte() else it } }

    /** Where the host is in the address. */
    val hostStart: Int
    val hostEnd: Int
    init {
        val at = this.url.indexOf("://")
        var from = if (at < 0) 0 else at + 3
        var to = from
        while (to < lower.size && lower[to] != SLASH && lower[to] != QUESTION) to++
        for (i in from until to) if (lower[i] == '@'.code.toByte()) from = i + 1
        if (from >= to || lower[from] != '['.code.toByte()) for (i in from until to) if (lower[i] == ':'.code.toByte()) { to = i; break }
        hostStart = from
        hostEnd = to
    }
    val host: String = String(lower, hostStart, hostEnd - hostStart, Charsets.ISO_8859_1)

    val requestDomains = RuleHash.suffixes(host)
    val initiatorDomains = initiator?.let(RuleHash::suffixes)
    val topDomains = top?.let(RuleHash::suffixes)
    val isThirdParty = initiator == null || SiteDomain.of(initiator) != SiteDomain.of(host)

    /** What rules for this address may be filed under in an index. */
    val keys: IntArray = run {
        val out = IntArray(lower.size * 2 + requestDomains.size + (initiatorDomains?.size ?: 0) + 1)
        var n = 0
        out[n++] = RuleHash.ANY
        for (d in requestDomains) out[n++] = RuleHash.domainKey(d, RuleHash.REQUEST)
        initiatorDomains?.forEach { out[n++] = RuleHash.domainKey(it, RuleHash.INITIATOR) }
        var i = 0
        while (i < lower.size) {
            if (!RuleHash.isWord(lower[i])) { i++; continue }
            val from = i
            while (i < lower.size && RuleHash.isWord(lower[i])) i++
            if (i - from >= 2) out[n++] = RuleHash.word(lower, from, i)
        }
        for (at in 0..lower.size - RuleHash.GRAM) out[n++] = RuleHash.gram(lower, at)
        out.copyOf(n)
    }

    companion object {
        /** Addresses longer than this are looked at only up to here. */
        const val MAX_URL = 4096
        private const val SLASH = '/'.code.toByte()
        private const val QUESTION = '?'.code.toByte()
    }
}

/** The same numbers when an index is built and when it is read. */
object RuleHash {
    const val GRAM = 4
    const val ANY = 1
    const val REQUEST = 0x5bd1e995
    const val INITIATOR = 0x2545f491

    fun isWord(b: Byte) = b in 97..122 || b in 48..57 || b == '%'.code.toByte()

    private fun mix(x: Int): Int {
        var h = x
        h = (h xor (h ushr 16)) * -0x7a143595
        h = (h xor (h ushr 13)) * -0x3d4d51cb
        h = h xor (h ushr 16)
        return if (h == 0 || h == ANY) 2 else h
    }

    fun word(s: ByteArray, from: Int, to: Int): Int {
        var h = -0x7ee3623b
        for (i in from until to) h = (h xor s[i].toInt()) * 16777619
        return mix(h)
    }

    fun gram(s: ByteArray, at: Int): Int = mix((s[at].toInt() and 255) or (s[at + 1].toInt() and 255 shl 8) or (s[at + 2].toInt() and 255 shl 16) or (s[at + 3].toInt() and 255 shl 24))

    fun domainKey(domain: Long, salt: Int): Int = mix((domain xor (domain ushr 32)).toInt() xor salt)

    /** From the end, so that one pass gives the hashes of `a.b.c`, `b.c` and `c`. */
    fun domain(name: String): Long = name.foldRight(START) { c, h -> (h xor c.code.toLong()) * PRIME }

    fun suffixes(host: String): LongArray {
        // An IP address has no parts that would mean anything.
        if (host.isEmpty() || host.last().isDigit() || host.last() == ']') return longArrayOf(domain(host))
        val all = LongArray(host.count { it == '.' } + 1)
        var n = 0
        var h = START
        for (i in host.indices.reversed()) {
            if (host[i] == '.') all[n++] = h
            h = (h xor host[i].code.toLong()) * PRIME
        }
        all[n++] = h
        return all.copyOf(n)
    }

    private const val START = -0x340d631b7bdddcdbL
    private const val PRIME = 0x100000001b3L
}

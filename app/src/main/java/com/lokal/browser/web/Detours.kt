package com.lokal.browser.web

/**
 * Counters that a site sends the whole page through: they note the visit and send further. Networks and VPNs with ad blocking don't let them
 * answer, and the user is left with an error instead of the site. Where to go is written in the address itself. Pure.
 */
object Detours {
    private val APPMETRICA = Regex("""^https?://[0-9a-z-]+\.redirect\.appmetrica\.yandex\.[a-z]+/([a-z0-9-]+(?:\.[a-z0-9-]+)+)(/[^?#]*)?(?:\?([^#]*))?(?:#.*)?$""", RegexOption.IGNORE_CASE)
    private val COUNTING = setOf("appmetrica_tracking_id", "ym_tracking_id", "referrer")

    /** The site behind the counter; null — an ordinary address. */
    fun past(url: String): String? {
        val (host, path, query) = (APPMETRICA.find(url) ?: return null).destructured
        // Addresses only for the app: in a browser there is "No such page" (checked 2026-12-24).
        if (host.equals("plus.yandex.ru", true) && path.startsWith("/app/")) return "https://plus.yandex.ru/"
        val rest = query.split('&').filter { it.isNotEmpty() && it.substringBefore('=').lowercase() !in COUNTING }
        return "https://$host${path.ifEmpty { "/" }}" + if (rest.isEmpty()) "" else rest.joinToString("&", "?")
    }
}

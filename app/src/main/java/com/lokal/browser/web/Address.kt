package com.lokal.browser.web

import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.SearchEngine
import java.net.IDN
import java.net.URI
import java.net.URLEncoder

/** An address as the panel shows it (PC MainWindow.xaml.cs `Short`): only the site, without https:// and www. */
fun shortAddress(url: String): String {
    val rest = Regex("^(https?)://([^/?#]*)", RegexOption.IGNORE_CASE).find(url) ?: return url
    val scheme = rest.groupValues[1].lowercase()
    val authority = runCatching { URI("$scheme://${rest.groupValues[2].substringAfterLast('@')}") }.getOrNull() ?: return url
    val ascii = authority.host ?: return url
    var host = runCatching { IDN.toUnicode(ascii) }.getOrDefault(ascii)
    if (host.startsWith("www.", ignoreCase = true)) host = host.substring(4)
    val default = if (scheme == "https") 443 else 80
    return if (authority.port == -1 || authority.port == default) host else "$host:${authority.port}"
}

fun isWebUrl(url: String?): Boolean = url != null && (url.startsWith("https://", true) || url.startsWith("http://", true))

/** The host without www.; "" — not a web address. */
fun hostOf(url: String): String =
    Regex("^https?://(?:[^/?#@]*@)?(\\[[^]]*]|[^/?#:]*)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase()?.removePrefix("www.").orEmpty()

/** The main domain of a site, `mail.site.co.uk` → `site.co.uk` (PC `MainWindow.SiteKey`); null — not a site. */
fun siteKey(url: String): String? {
    val host = Regex("^https?://(?:[^/?#@]*@)?([^/?#:\\[]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase() ?: return null
    val parts = host.split('.')
    if (parts.size <= 2 || parts.last().all(Char::isDigit)) return host
    val three = parts.last().length == 2 && parts[parts.size - 2] in setOf("co", "com", "org", "net", "gov", "edu", "ac", "msk", "spb")
    return parts.takeLast(if (three) 3 else 2).joinToString(".")
}

/** The number of a Notion page: its addresses differ, the page is the same (PC `UrlUtil.NotionPageId`); null — not one. */
fun notionPageId(url: String): String? {
    val host = hostOf(url)
    if (listOf("notion.so", "notion.com", "notion.site").none { host == it || host.endsWith(".$it") }) return null
    // ?p=… — another page is open over this one.
    if ("?p=" in url || "&p=" in url) return null
    val last = url.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/').replace("-", "")
    return last.takeLast(32).lowercase().takeIf { id -> id.length == 32 && id.all { it in '0'..'9' || it in 'a'..'f' } }
}

/** Both addresses lead to one page (PC `BookmarkStore.SamePage`). */
fun isSamePage(a: String, b: String): Boolean = Bookmarks.key(a) == Bookmarks.key(b) || notionPageId(a)?.let { it == notionPageId(b) } == true

/** Until a page has a title, WebView gives its address without `http://` instead. */
fun isRealTitle(title: String, url: String): Boolean = title.isNotBlank() && title != url && title != url.substringAfter("://")

/** What the address field got: a site's address as it is, anything else is searched for (PC `UrlUtil.NormalizeAddress`). */
fun addressOrSearch(text: String, engine: SearchEngine): String = siteAddress(text) ?: searchUrl(engine, text)

/** The input as a site's address; null — it doesn't look like one. */
fun siteAddress(input: String): String? {
    val text = input.trim()
    val m = SITE.matchEntire(text) ?: return null
    val (scheme, host, port) = m.destructured
    if (port.isNotEmpty() && port.toInt() > 65535) return null
    val local = host.equals("localhost", true) || host.startsWith("[")
    val ip = IPV4.matches(host)
    if (scheme.isNotEmpty()) return text
    if (!local && !ip) {
        val labels = host.removeSuffix(".").split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() } || !labels.last().let { it.length > 1 && it.any(Char::isLetter) }) return null
    }
    // Routers and local servers rarely have a certificate.
    return (if (local || ip) "http://" else "https://") + text
}

private val SITE = Regex("(?i)(https?://)?((?:[\\p{L}\\d_-]|\\.(?!\\.))+|\\[[0-9a-f:.]+])(?::(\\d{1,5}))?(?:[/?#]\\S*)?")
private val IPV4 = Regex("(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?!$)|$)){4}")

fun searchUrl(engine: SearchEngine, text: String): String =
    (if (engine == SearchEngine.Yandex) "https://yandex.ru/search/?text=" else "https://www.google.com/search?q=") + encode(text.trim())

internal fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

/** `https://site:port` — whose answers and permissions these are; null — not a site. */
fun siteOf(url: String): String? =
    Regex("^(https?)://(?:[^/?#@]*@)?([^/?#@]+)", RegexOption.IGNORE_CASE).find(url)?.let { m ->
        val scheme = m.groupValues[1].lowercase()
        val host = m.groupValues[2].lowercase()
        "$scheme://" + host.removeSuffix(if (scheme == "https") ":443" else ":80")
    }

/** What [target] learns about the page a link to it was on — as browsers do by default. */
fun refererFor(page: String, target: String): String? {
    val from = siteOf(page) ?: return null
    if (from.startsWith("https:") && !target.startsWith("https:", true)) return null
    if (from != siteOf(target)) return "$from/"
    return page.substringBefore('#').replace(Regex("^(https?://)[^/?#@]*@", RegexOption.IGNORE_CASE), "$1")
}

/** Search by a picture that has an address (PC MainWindow.ImageSearch.cs). */
fun imageSearchUrl(engine: SearchEngine, image: String): String =
    (if (engine == SearchEngine.Yandex) "https://yandex.ru/images/search?rpt=imageview&url=" else "https://lens.google.com/uploadbyurl?url=") + encode(image)

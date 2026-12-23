package com.lokal.browser.web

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

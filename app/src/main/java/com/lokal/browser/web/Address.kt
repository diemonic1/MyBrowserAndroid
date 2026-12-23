package com.lokal.browser.web

import java.net.IDN
import java.net.URI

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

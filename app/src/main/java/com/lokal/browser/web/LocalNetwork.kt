package com.lokal.browser.web

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Addresses of the local network: never asked in the background (PC `UrlUtil.IsLocalNetwork`, SYNC.md, 5.2). */
object LocalNetwork {
    private val SUFFIXES = listOf(".local", ".localhost", ".lan", ".home", ".internal", ".intranet", ".corp", ".arpa", ".test")
    private val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")

    /** By the name alone; an ordinary name may still lead into the local network — [isLocal] after DNS. */
    fun isLocalName(host: String): Boolean {
        val h = host.trim('[', ']').trimEnd('.').lowercase()
        // Only a literal address gets here: no request to DNS.
        if (IPV4.matches(h) || ':' in h) return runCatching { isLocal(InetAddress.getByName(h)) }.getOrDefault(true)
        return '.' !in h || SUFFIXES.any(h::endsWith)
    }

    /** 198.18.0.0/15 and fc00::/18 are left out on purpose: proxy programs give them for any site. */
    fun isLocal(ip: InetAddress): Boolean {
        if (ip.isLoopbackAddress || ip.isAnyLocalAddress || ip.isLinkLocalAddress) return true
        val b = ip.address.map { it.toInt() and 0xFF }
        return when (ip) {
            is Inet6Address -> b[0] == 0xFD
            is Inet4Address -> b[0] == 0 || b[0] == 10 || (b[0] == 172 && b[1] in 16..31) || (b[0] == 192 && b[1] == 168) || (b[0] == 100 && b[1] in 64..127)
            else -> true
        }
    }
}

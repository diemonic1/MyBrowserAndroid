package com.lokal.browser.ext

import com.lokal.browser.ext.ExtPackage.Companion.limited
import com.lokal.browser.sync.JsonText
import com.lokal.browser.web.LocalNetwork
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.util.Base64

/**
 * `fetch` of an extension's own pages to the sites of its `host_permissions`: CORS doesn't bind it there, and WebView knows of no such pages.
 * Every address, redirects included, must be among the permitted ones; the local network only if the manifest names the very host.
 * Not on the main thread; tested in ExtFetchTest.
 */
class ExtFetch(
    private val manifest: ExtManifest, private val agent: String, private val cookies: (String) -> String?,
    private val resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).asList() },
) {
    class Request(val url: String, val method: String, val headers: List<Pair<String, String>>, val body: ByteArray?, val withCookies: Boolean, val redirect: String)

    /** The answer as JSON for the page. */
    fun run(r: Request): String {
        var url = r.url
        var method = r.method
        var body = r.body
        var headers = r.headers.filter { (name, _) -> name.lowercase().let { it !in FORBIDDEN && !it.startsWith("sec-") && !it.startsWith("proxy-") } }
        repeat(MAX_REDIRECTS) { step ->
            check(url)
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 20_000
                c.readTimeout = 60_000
                c.useCaches = false
                c.requestMethod = method
                c.setRequestProperty("User-Agent", agent)
                c.setRequestProperty("Accept", "*/*")
                for ((name, value) in headers) c.setRequestProperty(name, value)
                if (r.withCookies) cookies(url)?.let { c.setRequestProperty("Cookie", it) }
                body?.let { data -> c.doOutput = true; c.setFixedLengthStreamingMode(data.size); c.outputStream.use { it.write(data) } }
                val code = c.responseCode
                val next = c.getHeaderField("Location").takeIf { code in REDIRECTS }
                if (next == null || r.redirect == "manual") {
                    val data = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.limited(MAX_BODY) } ?: ByteArray(0)
                    // Cookies are not for the extension's eyes.
                    val got = c.headerFields.entries.filter { (name, _) -> name != null && name.lowercase() !in HIDDEN }
                        .flatMap { (name, values) -> values.map { "[${JsonText.quote(name)},${JsonText.quote(it)}]" } }
                    return JsonText.of(
                        "status" to "$code", "text" to JsonText.quote(c.responseMessage.orEmpty()), "url" to JsonText.quote(url), "redirected" to "${step > 0}",
                        "headers" to got.joinToString(",", "[", "]"), "body" to "\"${Base64.getEncoder().encodeToString(data)}\"",
                    )
                }
                if (r.redirect == "error") throw IOException("Redirected")
                val to = try { URI(url).resolve(next.replace(" ", "%20")).toString() } catch (_: IllegalArgumentException) { throw IOException("Bad redirect") }
                if (code == 303 || (code in 301..302 && method == "POST")) { method = "GET"; body = null }
                if (ExtManifest.originOf(to) != ExtManifest.originOf(url)) headers = headers.filter { it.first.lowercase() != "authorization" }
                url = to
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun check(url: String) {
        if (!manifest.mayReach(url)) throw IOException("No permission for this address")
        val host = try { URI(url).host } catch (_: URISyntaxException) { null } ?: throw IOException("Bad address")
        if (manifest.hosts.any { it.names(host) }) return
        if (LocalNetwork.isLocalName(host) || resolve(host.trim('[', ']')).any(LocalNetwork::isLocal)) throw IOException("The local network is closed for extensions")
    }

    companion object {
        private const val MAX_REDIRECTS = 10
        private const val MAX_BODY = 50 * 1024 * 1024
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val FORBIDDEN = setOf(
            "host", "content-length", "cookie", "cookie2", "connection", "origin", "referer", "te", "trailer", "transfer-encoding", "upgrade", "via",
            "accept-encoding", "expect", "keep-alive", "user-agent",
        )
        private val HIDDEN = setOf("set-cookie", "set-cookie2", "content-encoding", "content-length", "transfer-encoding")
    }
}

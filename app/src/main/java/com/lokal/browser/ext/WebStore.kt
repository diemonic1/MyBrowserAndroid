package com.lokal.browser.ext

import com.lokal.browser.downloads.FileSink
import com.lokal.browser.downloads.HttpDownload
import com.lokal.browser.downloads.HttpError
import com.lokal.browser.downloads.SinkError
import com.lokal.browser.l10n.L
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory

/** The Chrome Web Store: only its server of updates is asked, the same way as in the PC version (ExtensionLibrary.cs). Not on the main thread. */
object WebStore {
    private const val SERVER = "https://clients2.google.com/service/update2/crx"
    private const val MAX_PACKAGE = 300L * 1024 * 1024

    fun pageOf(id: String) = "https://chromewebstore.google.com/detail/$id"

    /** From a link to the store or the id itself; null — neither. */
    fun idIn(text: String): String? {
        val t = text.trim()
        if (ExtensionId.isValid(t)) return t
        val m = Regex("https://(?:chromewebstore\\.google\\.com/detail|chrome\\.google\\.com/webstore/detail)/([^?#]+)").find(t) ?: return null
        return m.groupValues[1].split('/').firstOrNull(ExtensionId::isValid)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** [engine] — the version of the WebView: the server chooses a package that suits it. */
    fun download(id: String, engine: String, agent: String, to: File, onProgress: (got: Long, size: Long?) -> Unit) {
        val url = "$SERVER?response=redirect&prodversion=$engine&acceptformat=crx3&x=" + enc("id=$id&installsource=ondemand&uc")
        val none = object : HttpDownload.Cookies { override fun get(url: String): String? = null; override fun set(url: String, cookie: String) {} }
        try {
            HttpDownload(url, agent, { null }, none, { Thread.currentThread().isInterrupted }).run({ head ->
                if (!head.url.startsWith("https://")) throw ExtensionError(L.t("extensions.error.store_not_secure"))
                object : FileSink {
                    private var got = 0L
                    override fun reset() { got = 0; to.writeBytes(ByteArray(0)) }
                    override fun write(bytes: ByteArray, count: Int) {
                        got += count
                        if (got > MAX_PACKAGE) throw SinkError(ExtensionError(L.t("extensions.error.too_big")))
                        try { java.io.FileOutputStream(to, true).use { it.write(bytes, 0, count) } } catch (e: IOException) { throw SinkError(e) }
                    }
                }.also { it.reset() }
            }, onProgress)
        } catch (e: IOException) {
            throw if (e is ExtensionError) e else (e.cause as? ExtensionError)
                ?: ExtensionError(if (e is HttpError && e.code in setOf(204, 404)) L.t("extensions.error.not_in_store") else errorText(e))
        }
        if (to.length() == 0L) throw ExtensionError(L.t("extensions.error.store_gave_nothing"))
    }

    /** As of any download, but what speaks of the file speaks of the extension. */
    private fun errorText(e: IOException): String = when {
        e is HttpError && e.code in HttpDownload.FORBIDDEN -> L.t("extensions.error.forbidden", "code" to e.code)
        e is SinkError && !HttpDownload.isNoRoom(e) -> L.t("extensions.error.not_written")
        else -> HttpDownload.errorText(e)
    }

    /** Which of the extensions ([installed]: id → version) have a newer version in the store. */
    fun newer(installed: Map<String, String>, engine: String, agent: String): Set<String> = installed.entries.chunked(25).flatMapTo(HashSet()) { part ->
        val url = "$SERVER?response=updatecheck&prodversion=$engine&acceptformat=crx3&" + part.joinToString("&") { (id, v) -> "x=" + enc("id=$id&v=$v&uc") }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", agent)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            with(ExtPackage) { parseUpdates(c.inputStream.use { it.limited(1 shl 20) }) }.filter { (id, v) -> compare(v, installed[id] ?: return@filter false) > 0 }.keys
        } finally {
            c.disconnect()
        }
    }

    /** Id → the version in the store. */
    fun parseUpdates(xml: ByteArray): Map<String, String> {
        // The answer has no DOCTYPE; with one it could name files of ours.
        if (String(xml).contains("<!DOCTYPE", true)) return emptyMap()
        val apps = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.inputStream()).getElementsByTagName("app")
        return (0 until apps.length).mapNotNull { i ->
            val app = apps.item(i) as Element
            val check = app.getElementsByTagName("updatecheck").item(0) as? Element ?: return@mapNotNull null
            if (check.getAttribute("status") == "ok") app.getAttribute("appid") to check.getAttribute("version") else null
        }.toMap()
    }

    fun compare(a: String, b: String): Int {
        val x = a.split('.').map { it.toLongOrNull() ?: 0 }
        val y = b.split('.').map { it.toLongOrNull() ?: 0 }
        return (0 until maxOf(x.size, y.size)).map { (x.getOrElse(it) { 0 }).compareTo(y.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } ?: 0
    }
}

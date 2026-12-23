package com.lokal.browser.web

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL

/** Gets a site's icon from the site itself (PC IconFetch.cs). Only the site's root is asked, never a full address. */
object IconFetch {
    private const val GOOD = 96
    const val MAX_SIDE = 128

    /** [root] — `https://site/`. */
    fun best(root: String): Bitmap? {
        var best: Bitmap? = null
        fun look(url: String): Boolean {
            val icon = one(url)
            if (icon != null && icon.width > (best?.width ?: 0)) best = icon
            return (best?.width ?: 0) >= GOOD
        }
        for (path in listOf("apple-touch-icon.png", "favicon.ico")) if (look(root + path)) return best
        // Modern sites answer the usual addresses with a page and name the real icons in their root page.
        val page = get(root, 400_000, cut = true) ?: return best
        for (url in declared(String(page.bytes), page.url)) if (look(url)) break
        return best
    }

    fun one(url: String): Bitmap? = get(url, 1_000_000)?.let { decode(it.bytes) }

    /** The largest side is at most [MAX_SIDE]; null — not a picture (or SVG). */
    fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth < 8 || size.outHeight < 8) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (minOf(size.outWidth, size.outHeight) / (inSampleSize * 2) >= MAX_SIDE) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let(::shrink)
    }

    fun shrink(icon: Bitmap): Bitmap {
        val side = maxOf(icon.width, icon.height)
        if (side <= MAX_SIDE) return icon
        return Bitmap.createScaledBitmap(icon, (icon.width * MAX_SIDE / side).coerceAtLeast(1), (icon.height * MAX_SIDE / side).coerceAtLeast(1), true)
    }

    fun png(icon: Bitmap): ByteArray = ByteArrayOutputStream().also { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val REL = Regex("\\brel\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
    private val HREF = Regex("\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
    private val SIZES = Regex("\\bsizes\\s*=\\s*[\"']?(\\d{1,4})x", RegexOption.IGNORE_CASE)

    /** Icons named by the page, the biggest first. */
    fun declared(html: String, base: String): List<String> = LINK.findAll(html).mapNotNull { tag ->
        fun value(r: Regex) = r.find(tag.value)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
        val rel = value(REL)?.lowercase() ?: return@mapNotNull null
        if ("icon" !in rel || "mask" in rel) return@mapNotNull null
        val href = value(HREF)?.replace("&amp;", "&")?.trim() ?: return@mapNotNull null
        val url = runCatching { URI(base).resolve(href).toString() }.getOrNull()?.takeIf(::isWebUrl) ?: return@mapNotNull null
        if (url.substringBefore('?').endsWith(".svg", true)) return@mapNotNull null
        val size = SIZES.find(tag.value)?.groupValues?.get(1)?.toInt() ?: 0
        url to if ("apple" in rel) maxOf(size, 180) else size
    }.sortedByDescending { it.second }.map { it.first }.distinct().take(6).toList()

    private class Answer(val url: String, val bytes: ByteArray)

    /** Goes after redirects itself: each may lead into the local network. [cut] — take the beginning of a long answer. */
    private fun get(address: String, limit: Int, cut: Boolean = false): Answer? {
        var url = address
        repeat(6) {
            if (!isPublic(url)) return null
            val c = try { URL(url).openConnection() as HttpURLConnection } catch (_: IOException) { return null }
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 6000
                c.readTimeout = 6000
                c.setRequestProperty("User-Agent", BrowserIdentity.userAgent)
                val code = c.responseCode
                if (code in 300..399) {
                    url = URI(url).resolve(c.getHeaderField("Location") ?: return null).toString()
                    return@repeat
                }
                if (code != 200) return null
                val out = ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val part = ByteArray(16_384)
                    while (true) {
                        val n = input.read(part)
                        if (n < 0) break
                        out.write(part, 0, n)
                        if (out.size() > limit) if (cut) break else return null
                    }
                }
                return Answer(url, out.toByteArray())
            } catch (_: IOException) {
                return null
            } catch (_: IllegalArgumentException) {
                return null // a broken address in the redirect
            } finally {
                c.disconnect()
            }
        }
        return null
    }

    private fun isPublic(url: String): Boolean {
        if (!isWebUrl(url)) return false
        val host = runCatching { URL(url).host }.getOrNull().orEmpty()
        if (host.isEmpty() || LocalNetwork.isLocalName(host)) return false
        return try { InetAddress.getAllByName(host).none(LocalNetwork::isLocal) } catch (_: IOException) { false }
    }
}

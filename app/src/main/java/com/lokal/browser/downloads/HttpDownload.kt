package com.lokal.browser.downloads

import com.lokal.browser.l10n.L
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Where the bytes go. */
interface FileSink {
    /** Everything written so far is forgotten. */
    fun reset()
    fun write(bytes: ByteArray, count: Int)
}

class HttpError(val code: Int) : IOException("HTTP $code")
class SinkError(cause: Exception) : IOException(cause)
class Cancelled : IOException("cancelled")

/** Of an incognito session: when it is over, its profile must get nothing more, and the file goes on with what it had. Any thread. */
class SessionCookies(private val real: HttpDownload.Cookies) : HttpDownload.Cookies {
    private val known = HashMap<String, String>()
    private var over = false

    @Synchronized
    override fun get(url: String): String? = if (over) known[url] else real.get(url).also { if (it == null) known -= url else known[url] = it }

    @Synchronized
    override fun set(url: String, cookie: String) { if (!over) real.set(url, cookie) }

    @Synchronized
    fun end() { over = true }
}

/**
 * One file over HTTP: follows redirects itself (each site gets only its own cookies), goes on from the same place when the
 * connection breaks and the server allows it. Pure Java, tested in HttpDownloadTest.
 */
class HttpDownload(
    private val url: String,
    private val userAgent: String,
    private val referer: (target: String) -> String?,
    private val cookies: Cookies,
    private val isCancelled: () -> Boolean,
    private val pause: (Long) -> Unit = Thread::sleep,
) {
    interface Cookies {
        fun get(url: String): String?
        fun set(url: String, cookie: String)
    }

    /** What the server told about the file. */
    class Head(val url: String, val disposition: String?, val mime: String?, val size: Long?)

    @Volatile
    private var connection: HttpURLConnection? = null

    /** Breaks a waiting read; not on the main thread. */
    fun disconnect() { connection?.disconnect() }

    /** [onStart] is called once, before the first byte. */
    fun run(onStart: (Head) -> FileSink, onProgress: (got: Long, size: Long?) -> Unit) {
        var sink: FileSink? = null
        var got = 0L
        var tag: String? = null
        var failures = 0
        while (true) {
            var moved = false
            try {
                if (isCancelled()) throw Cancelled()
                val from = if (tag != null) got else 0L
                val c = open(from, tag)
                val code = c.responseCode
                if (code !in 200..299) throw HttpError(code)
                val goesOn = from > 0 && code == 206 && c.getHeaderField("Content-Range").orEmpty().startsWith("bytes $from-")
                if (from > 0 && code == 206 && !goesOn) throw HttpError(code)
                if (!goesOn) got = 0
                val length = c.contentLengthLong.takeIf { it >= 0 }
                val size = length?.let { it + got }
                tag = (c.getHeaderField("ETag")?.takeIf { !it.startsWith("W/") } ?: c.getHeaderField("Last-Modified"))
                if (sink == null) sink = onStart(Head(c.url.toString(), c.getHeaderField("Content-Disposition"), c.contentType, size))
                else if (!goesOn) sink.reset()
                onProgress(got, size)
                c.inputStream.use { input ->
                    val part = ByteArray(65_536)
                    while (true) {
                        val n = input.read(part)
                        if (isCancelled()) throw Cancelled()
                        if (n < 0) break
                        sink.write(part, n)
                        got += n
                        moved = true
                        onProgress(got, size)
                    }
                }
                if (size != null && got < size) throw IOException("The answer is shorter than promised")
                return
            } catch (e: IOException) {
                if (isCancelled()) throw Cancelled()
                val hopeless = e is SinkError || e is Cancelled || (e is HttpError && e.code < 500) || (e is SSLException && got == 0L)
                if (moved) failures = 0
                if (hopeless || ++failures > TRIES || (sink == null && failures > 2)) throw e
                rest(1000L shl (failures - 1))
            } finally {
                connection?.disconnect()
                connection = null
            }
        }
    }

    private fun rest(ms: Long) {
        var left = ms
        while (left > 0 && !isCancelled()) {
            pause(minOf(200, left))
            left -= 200
        }
    }

    private fun open(from: Long, tag: String?): HttpURLConnection {
        var address = url
        repeat(MAX_REDIRECTS) {
            if (!address.startsWith("http://", true) && !address.startsWith("https://", true)) throw IOException("Not a web address")
            val c = URL(address).openConnection() as HttpURLConnection
            connection = c
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", "*/*")
            // The file as it is, or its size and the place to go on from would be wrong.
            c.setRequestProperty("Accept-Encoding", "identity")
            cookies.get(address)?.let { c.setRequestProperty("Cookie", it) }
            referer(address)?.let { c.setRequestProperty("Referer", it) }
            if (from > 0 && tag != null) {
                c.setRequestProperty("Range", "bytes=$from-")
                c.setRequestProperty("If-Range", tag)
            }
            val code = c.responseCode
            for ((name, values) in c.headerFields) if (name.equals("Set-Cookie", true)) values.forEach { cookies.set(address, it) }
            if (code !in setOf(301, 302, 303, 307, 308)) return c
            val next = c.getHeaderField("Location") ?: throw HttpError(code)
            c.disconnect()
            address = try { URI(address).resolve(next.replace(" ", "%20")).toString() } catch (_: IllegalArgumentException) { throw HttpError(code) }
        }
        throw IOException("Too many redirects")
    }

    companion object {
        private const val TRIES = 5
        private const val MAX_REDIRECTS = 15

        internal val FORBIDDEN = setOf(401, 403, 407)
        internal fun isNoRoom(e: SinkError) = generateSequence<Throwable>(e) { it.cause }.any { "ENOSPC" in it.message.orEmpty() }

        /** Why it failed, for the user. */
        fun errorText(e: Exception): String = when {
            e is HttpError && e.code in FORBIDDEN -> L.t("downloads.error.forbidden", "code" to e.code)
            e is HttpError && e.code in setOf(404, 410) -> L.t("downloads.error.not_found", "code" to e.code)
            e is HttpError -> L.t("downloads.error.site_error", "code" to e.code)
            e is SinkError && isNoRoom(e) -> L.t("downloads.error.no_room")
            e is SinkError -> L.t("downloads.error.not_written")
            e is SSLException -> L.t("downloads.error.not_secure")
            e is UnknownHostException -> L.t("downloads.error.no_connection")
            e is SocketTimeoutException -> L.t("downloads.error.timeout")
            else -> L.t("downloads.error.broken_off")
        }
    }
}

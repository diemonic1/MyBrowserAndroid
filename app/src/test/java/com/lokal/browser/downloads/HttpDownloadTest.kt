package com.lokal.browser.downloads

import com.lokal.browser.l10n.Russian
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class HttpDownloadTest {
    @get:Rule val russian = Russian()
    private val content = ByteArray(200_000) { (it * 7).toByte() }
    private val requests = CopyOnWriteArrayList<Map<String, String>>()
    /** Path and headers of the request → the raw answer: head, body. */
    private lateinit var answer: (Map<String, String>) -> Pair<String, ByteArray>
    private lateinit var server: ServerSocket
    private val root get() = "http://127.0.0.1:${server.localPort}"
    private val sink = object : FileSink {
        val out = ByteArrayOutputStream()
        var resets = 0
        override fun reset() { out.reset(); resets++ }
        override fun write(bytes: ByteArray, count: Int) = out.write(bytes, 0, count)
    }
    private val jar = object : HttpDownload.Cookies {
        val set = ArrayList<String>()
        override fun get(url: String) = if ("/file" in url) "a=1" else null
        override fun set(url: String, cookie: String) { set += cookie }
    }

    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: IOException) { return@thread }
                socket.use {
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(it.getInputStream().read().toChar())
                    val lines = head.lines()
                    val request = lines.drop(1).filter { l -> ": " in l }.associate { l -> l.substringBefore(": ").lowercase() to l.substringAfter(": ") } +
                        ("path" to lines[0].split(' ')[1])
                    requests += request
                    val (text, body) = answer(request)
                    it.getOutputStream().write("HTTP/1.1 $text\r\nConnection: close\r\n\r\n".replace("\n", "\r\n").replace("\r\r", "\r").toByteArray() + body)
                }
            }
        }
    }

    @After fun stop() = server.close()

    private fun load(path: String = "/file.bin", cancelled: () -> Boolean = { false }): HttpDownload.Head? {
        var head: HttpDownload.Head? = null
        HttpDownload(root + path, "agent", { "https://from.ru/" }, jar, cancelled, pause = {}).run({ head = it; sink }) { _, _ -> }
        return head
    }

    @Test fun plainFile() {
        answer = { "200 OK\nContent-Length: ${content.size}\nContent-Disposition: attachment; filename=x.bin" to content }
        val head = load()!!
        assertArrayEquals(content, sink.out.toByteArray())
        assertEquals(content.size.toLong(), head.size)
        assertEquals("attachment; filename=x.bin", head.disposition)
        val request = requests.single()
        assertEquals(listOf("agent", "a=1", "https://from.ru/", "identity"), listOf("user-agent", "cookie", "referer", "accept-encoding").map(request::get))
    }

    @Test fun redirectGetsOnlyItsOwnCookies() {
        answer = { r -> if (r["path"] == "/file.bin") "302 Found\nLocation: /real name.zip\nSet-Cookie: s=2" to ByteArray(0) else "200 OK\nContent-Length: 1" to ByteArray(1) }
        assertEquals("$root/real%20name.zip", load()!!.url)
        assertNull(requests[1]["cookie"])
        assertEquals(listOf("s=2"), jar.set)
    }

    @Test fun goesOnAfterABreak() {
        answer = { r ->
            val from = r["range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            val part = content.copyOfRange(from, if (from == 0) 70_000 else content.size)
            (if (from == 0) "200 OK\nContent-Length: ${content.size}\nETag: \"v1\""
            else "206 Partial\nContent-Length: ${content.size - from}\nContent-Range: bytes $from-${content.size - 1}/${content.size}\nETag: \"v1\"") to part
        }
        load()
        assertArrayEquals(content, sink.out.toByteArray())
        assertEquals("\"v1\"", requests[1]["if-range"])
        assertEquals(0, sink.resets)
    }

    @Test fun startsOverWhenTheServerCantGoOn() {
        answer = { "200 OK\nContent-Length: ${content.size}" to if (requests.size == 1) content.copyOf(1000) else content }
        load()
        assertArrayEquals(content, sink.out.toByteArray())
        assertEquals(1, sink.resets)
    }

    @Test fun refusalIsNotRepeated() {
        answer = { "404 No\nContent-Length: 0" to ByteArray(0) }
        try { load(); fail() } catch (e: HttpError) { assertEquals("Файла на сайте нет (404)", HttpDownload.errorText(e)) }
        assertEquals(1, requests.size)
    }

    @Test fun brokenForever() {
        answer = { "200 OK\nContent-Length: 10" to ByteArray(0) }
        try { load(); fail() } catch (_: IOException) {}
        assertTrue(requests.size in 3..7)
    }

    @Test fun cancelled() {
        answer = { "200 OK\nContent-Length: ${content.size}" to content }
        try { load(cancelled = { sink.out.size() > 0 }); fail() } catch (_: Cancelled) {}
        assertTrue(sink.out.size() < content.size)
    }

    @Test fun errorTexts() {
        assertEquals("На телефоне не хватает места", HttpDownload.errorText(SinkError(IOException("write failed: ENOSPC (No space left)"))))
        assertEquals("Нет связи с сайтом", HttpDownload.errorText(UnknownHostException()))
    }
}

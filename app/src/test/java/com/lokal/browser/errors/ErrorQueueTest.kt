package com.lokal.browser.errors

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class ErrorQueueTest {
    @get:Rule val tmp = TemporaryFolder()
    private val source = ErrorSource("1.0.5", "17", 37, "159.0")
    private val got = ArrayList<Pair<Map<String, String>, JSONObject>>()
    @Volatile private var answer = 202
    private lateinit var server: ServerSocket
    private val folder by lazy { File(tmp.root, "q") }
    private val queue by lazy { ErrorQueue(folder, "key", "http://127.0.0.1:${server.localPort}/").also { it.open() } }

    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: IOException) { return@thread }
                socket.use(::answerOne)
            }
        }
    }

    private fun answerOne(socket: Socket) {
        val input = socket.getInputStream()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
        val headers = head.lines().drop(1).filter { ": " in it }.associate { it.substringBefore(": ").lowercase() to it.substringAfter(": ") }
        val body = ByteArray(headers.getValue("content-length").toInt())
        DataInputStream(input).readFully(body)
        got += headers to JSONObject(String(body))
        socket.getOutputStream().write("HTTP/1.1 $answer X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
    }

    @After fun stop() = server.close()

    private fun event(message: String = "m", kind: String? = null) =
        ErrorEvent.of(IllegalStateException(message, RuntimeException("https://a.ru/x")), source, 0, true, false, kind, emptyList())

    @Test fun sendsAndroidEvent() {
        assertTrue(queue.add(event("see https://secret.ru/1")))
        queue.send()
        val (headers, body) = got.single()
        assertEquals("key", headers["bugsnag-api-key"])
        assertEquals("MyBrowser", headers["user-agent"])
        val e = body.getJSONArray("events").getJSONObject(0)
        assertEquals("android", e.getJSONObject("app").getString("type"))
        assertEquals("1.0.5", e.getJSONObject("app").getString("version"))
        val first = e.getJSONArray("exceptions").getJSONObject(0)
        assertEquals("java.lang.IllegalStateException", first.getString("errorClass"))
        assertEquals("see <address>", first.getString("message"))
        assertTrue(first.getJSONArray("stacktrace").getJSONObject(0).getBoolean("inProject"))
        assertEquals(2, e.getJSONArray("exceptions").length())
        assertFalse(body.toString().contains("secret"))
        // Only what the consent text names.
        assertEquals(setOf("osName", "osVersion", "time", "runtimeVersions"), e.getJSONObject("device").keys().asSequence().toSet())
        assertTrue(queue.waiting().isEmpty())
    }

    @Test fun waitsWhenTheServerIsDown() {
        queue.add(event())
        for (code in listOf(500, 429, 408)) { answer = code; queue.send(); assertEquals(1, queue.waiting().size) }
        answer = 400
        queue.send()
        assertTrue(queue.waiting().isEmpty())
        queue.add(event(kind = "Other"))
        server.close()
        queue.send()
        assertEquals(1, queue.waiting().size)
    }

    @Test fun repeatsAndLimit() {
        val same = event()
        assertTrue(queue.add(same))
        assertFalse(queue.add(same))
        for (i in 0 until 30) queue.add(event(kind = "K$i"))
        assertEquals(20, queue.waiting().size)
        queue.send()
        assertFalse(queue.add(event(kind = "Later")))
    }

    @Test fun nothingWithoutConsent() {
        val q = ErrorQueue(folder, "key")
        assertFalse(q.add(event()))
        assertFalse(folder.exists())
        queue.add(event())
        queue.isPrivate = true
        assertTrue(queue.isPrivate)
        queue.close()
        assertFalse(folder.exists())
        assertFalse(ErrorQueue(folder, "").also { it.open() }.isOpen)
    }

    @Test fun silentWhileAProfileWithAPasswordIsOpen() {
        queue.isPrivate = true
        assertFalse(queue.add(event()))
        assertTrue(queue.waiting().isEmpty())
        // The app died meanwhile: the mark is still there.
        assertTrue(ErrorQueue(folder, "key").also { it.open() }.isPrivate)
        queue.isPrivate = false
        assertTrue(queue.add(event()))
    }
}

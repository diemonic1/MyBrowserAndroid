package com.lokal.browser.sync

import com.lokal.browser.l10n.Russian
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The client against a small S3 on this computer; signatures are checked by SyncVectorsTest on the PC's examples, here — that they reach the server unchanged. */
class S3ClientTest {
    @get:Rule val russian = Russian()
    private class Request(val method: String, val target: String, val headers: Map<String, String>, val body: ByteArray)
    private class Reply(val status: Int, val body: ByteArray = ByteArray(0), val headers: String = "", val length: Int = body.size)

    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val requests = CopyOnWriteArrayList<Request>()
    private val files = sortedMapOf<String, ByteArray>()
    private val pauses = ArrayList<Long>()
    private var pageSize = 1000
    /** Answers instead of the storage; null — the storage itself. */
    @Volatile private var instead: (Request) -> Reply? = { null }
    private val counted = CopyOnWriteArrayList<String>()
    private val at = Instant.parse("2026-12-22T19:00:00Z")
    private val client = S3Client("http://127.0.0.1:${server.localPort}", "ru-central-1", "bucket", "tenant:key", "secret", now = { at }, pause = { pauses += it }, onRequest = { counted += it })

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: IOException) { return@thread }
                try {
                    socket.use {
                        val input = it.getInputStream()
                        val head = StringBuilder()
                        while (!head.endsWith("\r\n\r\n")) { val c = input.read(); if (c < 0) return@use; head.append(c.toChar()) }
                        val lines = head.lines()
                        val headers = lines.drop(1).filter { l -> ": " in l }.associate { l -> l.substringBefore(": ").lowercase() to l.substringAfter(": ") }
                        val (method, target) = lines[0].split(' ')
                        val r = Request(method, target, headers, input.readNBytes(headers["content-length"]?.toInt() ?: 0))
                        requests += r
                        val a = instead(r) ?: storage(r)
                        it.getOutputStream().write("HTTP/1.1 ${a.status} X\r\nContent-Length: ${a.length}\r\n${a.headers}Connection: close\r\n\r\n".toByteArray() + a.body)
                    }
                } catch (_: IOException) {
                    // The client has hung up.
                }
            }
        }
    }

    @After fun stop() = server.close()

    private fun error(status: Int, code: String) = Reply(status, "<?xml version=\"1.0\"?><Error><Code>$code</Code><Message>Text &amp; more</Message><AWSAccessKeyId>tenant:key</AWSAccessKeyId></Error>".toByteArray())

    private fun storage(r: Request): Reply {
        val path = URLDecoder.decode(r.target.substringBefore('?').replace("+", "%2B"), "UTF-8")
        val query = r.target.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val key = path.removePrefix("/bucket").removePrefix("/")
        // Signed again from what has arrived: the address, the body and the host must be the ones that were signed.
        val signed = client.build(r.method, key, query, r.body, at)
        if (r.headers["authorization"] != signed.headers["Authorization"] || r.headers["host"] != "127.0.0.1:${server.localPort}" || !signed.url.endsWith(r.target)) return error(403, "SignatureDoesNotMatch")
        return when (r.method) {
            "PUT" -> Reply(200).also { files[key] = r.body }
            "DELETE" -> Reply(204).also { files.remove(key) }
            else -> if (key.isEmpty()) {
                val all = files.keys.filter { it.startsWith(query.getValue("prefix")) && it > query["continuation-token"].orEmpty() }
                val page = all.take(pageSize)
                val more = page.size < all.size
                Reply(200, ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\"><Name>bucket</Name><IsTruncated>$more</IsTruncated>" +
                    page.joinToString("") { "<Contents><Key>${it.replace("&", "&amp;")}</Key><Size>1</Size></Contents>" } + (if (more) "<NextContinuationToken>${page.last()}</NextContinuationToken>" else "") + "</ListBucketResult>").toByteArray())
            } else {
                val data = files[key] ?: return error(404, "NoSuchKey")
                val tag = "\"${SyncCrypto.hash(data)}\""
                if (r.headers["if-none-match"] == tag) Reply(304) else Reply(200, data, "ETag: $tag\r\n")
            }
        }
    }

    @Test fun putGetListDelete() {
        val data = ByteArray(300_000) { (it * 7).toByte() }
        client.put("my/devices/a/c", data)
        client.put("my/devices/a/имя с пробелом+&~", byteArrayOf(1))
        client.put("my/other", ByteArray(0))
        val r = client.get("my/devices/a/c")
        assertArrayEquals(data, r.data)
        assertTrue(client.get("my/devices/a/c", r.etag).run { notModified && this.data == null && etag == r.etag })
        assertFalse(client.get("my/devices/a/c", "\"old\"").notModified)
        assertNull(client.get("my/devices/a/нет").data)
        assertArrayEquals(ByteArray(0), client.get("my/other").data)
        for (size in listOf(1, 2, 1000)) {
            pageSize = size
            assertEquals(listOf("my/devices/a/c", "my/devices/a/имя с пробелом+&~"), client.list("my/devices/"))
        }
        client.delete("my/devices/a/c")
        client.delete("my/devices/a/c")
        assertEquals(listOf("my/devices/a/имя с пробелом+&~"), client.list("my/devices/"))
        assertTrue(client.list("nothing/").isEmpty())
        assertTrue(pauses.isEmpty())
    }

    @Test fun deniedIsRepeatedSixTimes() {
        // Goes through on the seventh.
        var left = 6
        instead = { if (left-- > 0) error(403, "AccessDenied") else null }
        client.put("a", byteArrayOf(1))
        assertEquals(listOf(400L, 800L, 1200L, 1600L, 2000L, 2400L), pauses)
        assertEquals(requests.map { it.method }, counted.toList())
        requests.clear()
        instead = { error(403, "AccessDenied") }
        val e = assertThrows(S3Exception::class.java) { client.get("a") }
        assertEquals(403 to "AccessDenied", e.status to e.code)
        assertTrue(e.message!!.contains("нет прав"))
        assertEquals(7, requests.size)
    }

    @Test fun wrongKeysAreNotRepeatedAndNotTold() {
        for ((code, text) in mapOf("InvalidAccessKeyId" to "не знает такого ключа", "SignatureDoesNotMatch" to "секретный ключ", "RequestTimeTooSkewed" to "Часы телефона", "Другое" to "проверьте ключи")) {
            requests.clear()
            instead = { error(403, code) }
            val e = assertThrows(S3Exception::class.java) { client.list("a") }
            assertTrue(e.message!!, e.message!!.contains(text))
            assertEquals(1, requests.size)
            assertFalse("tenant:key" in e.message + e.details || "secret" in e.message + e.details)
        }
        assertTrue(pauses.isEmpty())
    }

    @Test fun overloadIsRepeatedThreeTimes() {
        for (status in listOf(429, 500, 503)) {
            pauses.clear(); requests.clear()
            instead = { Reply(status) }
            assertEquals(status, assertThrows(S3Exception::class.java) { client.put("a", byteArrayOf(1)) }.status)
            assertEquals(3, requests.size)
            assertEquals(listOf(1500L, 3000L), pauses)
            var left = 2
            instead = { if (left-- > 0) Reply(status) else null }
            client.put("a", byteArrayOf(1))
        }
    }

    @Test fun missingBucketIsAnError() {
        instead = { error(404, "NoSuchBucket") }
        for (call in listOf<() -> Unit>({ client.get("a") }, { client.list("a") }, { client.delete("a") }, { client.put("a", ByteArray(1)) }))
            assertEquals("NoSuchBucket", assertThrows(S3Exception::class.java) { call() }.code)
    }

    @Test fun brokenConnection() {
        // An answer cut off in the middle is not a file.
        var left = 2
        files["a"] = ByteArray(1000)
        instead = { if (left-- > 0) Reply(200, ByteArray(10), length = 1000) else null }
        assertEquals(1000, client.get("a").data!!.size)
        assertEquals(listOf(1500L, 3000L), pauses)
        server.close()
        val e = assertThrows(S3Exception::class.java) { client.get("a") }
        assertEquals("Network", e.code)
        assertTrue(e.message!!.contains("Нет связи"))
    }

    @Test fun notS3() {
        for (page in listOf("<html><p>Welcome", "", "{}", "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>")) {
            instead = { Reply(200, page.toByteArray()) }
            assertTrue(assertThrows(S3Exception::class.java) { client.list("a") }.message!!.contains("не как S3"))
        }
        // Redirects aren't followed: the signature is for this server only.
        instead = { Reply(301, headers = "Location: http://127.0.0.1:1/\r\n") }
        assertEquals(301, assertThrows(S3Exception::class.java) { client.get("a") }.status)
    }

    @Test fun canBeStopped() {
        val stopped = S3Client("http://127.0.0.1:${server.localPort}", "r", "bucket", "k", "s", isCancelled = { true })
        assertThrows(CancellationException::class.java) { stopped.get("a") }
        assertTrue(requests.isEmpty())
    }

    /** A profile is closed while the storage is silent: nobody waits for the network. */
    @Test fun isStoppedAtOnceInTheMiddle() {
        val stop = java.util.concurrent.atomic.AtomicBoolean()
        val slow = S3Client("http://127.0.0.1:${server.localPort}", "r", "bucket", "k", "s", isCancelled = stop::get)
        instead = { Thread.sleep(3_000); null }
        val start = System.nanoTime()
        thread { Thread.sleep(200); stop.set(true) }
        assertThrows(CancellationException::class.java) { slow.get("a") }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1_000)
        // And in the pause before the next attempt.
        stop.set(false)
        instead = { Reply(500) }
        thread { Thread.sleep(200); stop.set(true) }
        assertThrows(CancellationException::class.java) { slow.get("a") }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    @Test fun twoDevicesOverHttp() {
        val clock = TestDevice.Clock()
        val a = TestDevice(TestCloud(), "aaa", pc = true, clock)
        val b = TestDevice(TestCloud(), "bbb", pc = false, clock)
        a.link("x"); b.link("y")
        a.files.getValue("default").write("tab-icons/x.ru.png", byteArrayOf(1, 2, 3))
        a.engine = a.engine(store = client)
        b.engine = b.engine(store = client)
        repeat(3) { a.sync(force = true); b.sync(force = true) }
        assertEquals(setOf("x", "y"), a.bookmarks().items.keys)
        assertEquals(a.bookmarks().items, b.bookmarks().items)
        assertArrayEquals(byteArrayOf(1, 2, 3), b.files.getValue("default").read("tab-icons/x.ru.png"))
        requests.clear()
        a.sync(); b.sync()
        assertTrue(requests.all { it.method == "GET" })
        // Manifests that haven't changed are answered with 304.
        assertTrue(requests.all { "if-none-match" in it.headers })
    }
}

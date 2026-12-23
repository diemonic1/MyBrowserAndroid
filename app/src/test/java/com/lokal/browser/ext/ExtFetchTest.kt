package com.lokal.browser.ext

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import kotlin.concurrent.thread

class ExtFetchTest {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val base get() = "http://127.0.0.1:${server.localPort}"
    private val asked = java.util.Collections.synchronizedList(ArrayList<Map<String, String>>())

    @Before fun up() {
        thread(isDaemon = true) { while (true) try { server.accept().use(::answer) } catch (_: IOException) { if (server.isClosed) return@thread } }
    }
    @After fun down() = server.close()

    private fun answer(s: Socket) {
        val input = s.getInputStream()
        fun line() = generateSequence { input.read().takeIf { it >= 0 && it != 10 } }.filter { it != 13 }.map { it.toChar() }.joinToString("")
        val (method, path) = line().split(' ')
        val got = HashMap<String, String>()
        for (l in generateSequence { line().ifEmpty { null } }) got[l.substringBefore(':').lowercase()] = l.substringAfter(": ")
        val body = ByteArray(got["content-length"]?.toInt() ?: 0).also { java.io.DataInputStream(input).readFully(it) }
        asked += got + mapOf("path" to path, "method" to method, "body" to String(body))
        val to = path.substringAfter("?to=", "").ifEmpty { null }
        val code = if (to != null) 302 else if (path == "/no") 404 else 200
        s.getOutputStream().write("HTTP/1.1 $code X\r\nSet-Cookie: secret=1\r\n${to?.let { "Location: $it\r\n" }.orEmpty()}Content-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
    }

    private fun fetch(hosts: String, ip: String = "8.8.8.8") = ExtFetch(ExtManifest.parse { if (it == "manifest.json") """{"manifest_version":3,"name":"a","version":"1","host_permissions":[$hosts]}""".toByteArray() else null }, "UA", { "c=1" }, { listOf(InetAddress.getByName(ip)) })
    private fun request(url: String, method: String = "GET", headers: List<Pair<String, String>> = emptyList(), body: String? = null, cookies: Boolean = false, redirect: String = "follow") =
        ExtFetch.Request(url, method, headers, body?.toByteArray(), cookies, redirect)
    private val named get() = "\"http://127.0.0.1/*\""

    @Test fun answersComeWhole() {
        val a = JSONObject(fetch(named).run(request("$base/a", "POST", listOf("X-A" to "1", "Cookie" to "bad", "Origin" to "bad", "Sec-Fetch-Site" to "bad"), "hi")))
        assertEquals(200, a.getInt("status"))
        assertEquals("ok", String(Base64.getDecoder().decode(a.getString("body"))))
        assertFalse("secret" in a.toString())
        val r = asked.single()
        assertEquals(listOf("POST", "hi", "1", "UA"), listOf(r["method"], r["body"], r["x-a"], r["user-agent"]))
        assertNull(r["cookie"])
        assertEquals(404, JSONObject(fetch(named).run(request("$base/no", cookies = true))).getInt("status"))
        assertEquals("c=1", asked.last()["cookie"])
    }

    @Test fun redirectsAreCheckedToo() {
        val a = JSONObject(fetch(named).run(request("$base/a?to=/b")))
        assertTrue(a.getBoolean("redirected"))
        assertEquals("$base/b", a.getString("url"))
        assertThrows(IOException::class.java) { fetch(named).run(request("$base/a?to=http://localhost:${server.localPort}/b")) }
        assertThrows(IOException::class.java) { fetch(named).run(request("$base/a?to=/a?to=/a", redirect = "error")) }
        assertEquals(302, JSONObject(fetch(named).run(request("$base/a?to=/b", redirect = "manual"))).getInt("status"))
    }

    @Test fun onlyPermittedSitesAndNoLocalNetwork() {
        fun refused(hosts: String, url: String, ip: String = "8.8.8.8") = assertThrows(IOException::class.java) { fetch(hosts, ip).run(request(url)) }
        refused("\"https://a.ru/*\"", "$base/")
        // "All sites" doesn't mean the router.
        refused("\"<all_urls>\"", "$base/")
        refused("\"<all_urls>\"", "http://router.lan/")
        refused("\"<all_urls>\"", "http://[::1]/")
        // An ordinary name that leads home.
        refused("\"<all_urls>\"", "http://site.example/", "192.168.1.1")
        assertTrue(asked.isEmpty())
    }
}

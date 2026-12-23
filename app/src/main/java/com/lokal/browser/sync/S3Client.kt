package com.lokal.browser.sync

import org.w3c.dom.Document
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.IOException
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory

/** The storage answered with an error; the message is for the user, [details] — for a report, without keys. */
class S3Exception(message: String, val status: Int = 0, val code: String = "", val details: String = "", cause: Throwable? = null) : SyncException(message, cause)

/**
 * S3 without libraries (PC Core/Sync/S3Client.cs; SYNC.md, 2): AWS Signature V4, addresses https://server/bucket/file. Calls block;
 * once [isCancelled], they end at once, whatever the network is doing.
 */
class S3Client(
    endpoint: String, private val region: String, private val bucket: String, private val accessKey: String, private val secretKey: String,
    private val isCancelled: () -> Boolean = { false },
    private val now: () -> Instant = Instant::now,
    private val pause: ((Long) -> Unit)? = null,
    /** The method of every attempt. */
    private val onRequest: (String) -> Unit = {},
) : ObjectStore {
    private val endpoint = URL(endpoint.trimEnd('/') + "/")

    @Volatile
    private var connection: HttpURLConnection? = null

    /** Connecting can't be broken off from outside: the request goes on another thread, and that one is left to end by itself. */
    private fun <T> cancellable(action: () -> T): T {
        val task = FutureTask(action)
        threads.execute(task)
        while (true) {
            try {
                return task.get(50, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                if (!isCancelled()) continue
                threads.execute { connection?.disconnect() }
                throw CancellationException()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }

    private fun rest(ms: Long) {
        pause?.let { return it(ms) }
        val until = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < until) {
            if (isCancelled()) throw CancellationException()
            Thread.sleep(50)
        }
    }

    override fun get(key: String, etag: String?): Stored {
        val r = send("GET", key, etag = etag)
        if (r.status == 304) return Stored(null, etag, notModified = true)
        if (r.status == 404 && r.errorCode() != "NoSuchBucket") return Stored(null)
        r.check()
        return Stored(r.body, r.etag)
    }

    override fun put(key: String, data: ByteArray) = send("PUT", key, body = data).check()

    override fun delete(key: String) {
        val r = send("DELETE", key)
        if (r.status != 404 || r.errorCode() == "NoSuchBucket") r.check()
    }

    override fun list(prefix: String): List<String> {
        val found = ArrayList<String>()
        var token: String? = null
        do {
            val query = TreeMap(mapOf("list-type" to "2", "prefix" to prefix))
            token?.let { query["continuation-token"] = it }
            val r = send("GET", "", query)
            r.check()
            val doc = xml(r.body) ?: throw S3Exception("Сервер ответил не как S3-хранилище. Проверьте адрес.", r.status, details = r.what)
            val contents = doc.elements("Contents")
            for (c in contents) for (i in 0 until c.childNodes.length) c.childNodes.item(i).let { if (it.nodeName.substringAfterLast(':') == "Key") found += it.textContent }
            token = if (doc.text("IsTruncated") == "true") doc.text("NextContinuationToken") else null
        } while (!token.isNullOrEmpty())
        return found
    }

    private class Answer(val status: Int, val body: ByteArray, val etag: String?, val requestId: String?, val what: String) {
        private val error by lazy { xml(body) }
        fun errorCode(): String = error?.text("Code").orEmpty()

        fun check() {
            if (status in 200..299) return
            val code = errorCode()
            val message = error?.text("Message").orEmpty()
            val text = when {
                code == "InvalidAccessKeyId" -> "Хранилище не знает такого ключа. Проверьте tenant ID и Key ID."
                code == "SignatureDoesNotMatch" -> "Не подошёл секретный ключ (Key Secret). Проверьте, что он скопирован целиком."
                code == "NoSuchBucket" -> "Такого бакета нет. Проверьте его название."
                code == "RequestTimeTooSkewed" -> "Часы телефона сильно отличаются от часов хранилища. Включите в настройках телефона автоматическую установку времени."
                code == "AccessDenied" -> "Хранилище не пускает: у ключа нет прав на этот бакет. Если права выданы только что, подождите: они доходят до всех серверов не сразу."
                code == "QuotaExceeded" -> "В хранилище закончилось место."
                status == 403 -> "Хранилище не пускает: проверьте ключи и права на бакет."
                else -> "Хранилище ответило ошибкой $status" + (if (code.isEmpty()) "" else " $code") + (if (message.isEmpty()) "" else ": $message") + "."
            }
            // Not the whole answer: to a wrong signature the server replies with the access key in it.
            throw S3Exception(text, status, code, "$what; $status $code; request ${requestId ?: "-"}")
        }
    }

    private fun send(method: String, key: String, query: Map<String, String> = emptyMap(), body: ByteArray? = null, etag: String? = null): Answer {
        var denied = 0
        var attempt = 1
        while (true) {
            if (isCancelled()) throw CancellationException()
            try {
                onRequest(method)
                val r = cancellable { once(method, key, query, body, etag) }
                // Cloud.ru: after rights are given, the same request now passes, now doesn't — a part of its servers remembers the old ones.
                if (r.status == 403 && denied < DENIED_RETRIES && r.errorCode() == "AccessDenied") {
                    denied++
                    rest(400L * denied)
                    continue
                }
                if ((r.status != 429 && r.status < 500) || attempt >= ATTEMPTS) return r
            } catch (e: IOException) {
                if (isCancelled()) throw CancellationException()
                if (attempt >= ATTEMPTS) throw S3Exception(
                    if (e is SocketTimeoutException) "Хранилище не ответило вовремя." else "Нет связи с хранилищем.", code = "Network", details = "$method $key; ${e.javaClass.simpleName}", cause = e,
                )
            }
            rest(1500L * attempt++)
        }
    }

    private fun once(method: String, key: String, query: Map<String, String>, body: ByteArray?, etag: String?): Answer {
        val request = build(method, key, query, body, now())
        val c = URL(request.url).openConnection() as HttpURLConnection
        connection = c
        try {
            c.requestMethod = method
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 15_000
            c.readTimeout = 60_000
            for ((name, value) in request.headers) c.setRequestProperty(name, value)
            c.setRequestProperty("Accept-Encoding", "identity")
            etag?.let { c.setRequestProperty("If-None-Match", it) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/octet-stream")
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val status = c.responseCode
            val input = if (status >= 400) c.errorStream else if (status == 304 || status == 204) null else c.inputStream
            val data = input?.use { it.readBytes() } ?: ByteArray(0)
            if (status in 200..299 && method == "GET" && c.contentLengthLong > data.size) throw IOException("The answer is shorter than promised")
            return Answer(status, data, c.getHeaderField("ETag"), c.getHeaderField("x-amz-request-id"), "$method $key" + (body?.let { ", ${it.size} B" } ?: ""))
        } finally {
            connection = null
            // The connection itself stays for the next request; a broken one Java closes by itself.
        }
    }

    internal class Request(val url: String, val headers: Map<String, String>)

    /** `Host` is set by Java itself, the same as signed here. */
    internal fun build(method: String, key: String, query: Map<String, String>, body: ByteArray?, at: Instant): Request {
        val path = endpoint.path + encode(bucket) + if (key.isEmpty()) "" else "/" + key.split('/').joinToString("/", transform = ::encode)
        val queryText = query.toSortedMap().entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        val host = endpoint.host + if (endpoint.port == -1 || endpoint.port == endpoint.defaultPort) "" else ":${endpoint.port}"
        val hash = SyncCrypto.hex(SyncCrypto.sha256(body ?: ByteArray(0)))
        val date = DATE.format(at)
        return Request(
            "${endpoint.protocol}://$host$path" + if (queryText.isEmpty()) "" else "?$queryText",
            mapOf("x-amz-date" to date, "x-amz-content-sha256" to hash, "Authorization" to sign(method, path, queryText, host, hash, date)),
        )
    }

    private fun sign(method: String, path: String, query: String, host: String, hash: String, date: String): String {
        val signed = "host;x-amz-content-sha256;x-amz-date"
        val canonical = "$method\n$path\n$query\nhost:$host\nx-amz-content-sha256:$hash\nx-amz-date:$date\n\n$signed\n$hash"
        val scope = "${date.take(8)}/$region/s3/aws4_request"
        val text = "AWS4-HMAC-SHA256\n$date\n$scope\n${SyncCrypto.hex(SyncCrypto.sha256(canonical.toByteArray()))}"
        val key = listOf(date.take(8), region, "s3", "aws4_request").fold("AWS4$secretKey".toByteArray(), ::hmac)
        return "AWS4-HMAC-SHA256 Credential=$accessKey/$scope, SignedHeaders=$signed, Signature=${SyncCrypto.hex(hmac(key, text))}"
    }

    private fun hmac(key: ByteArray, text: String): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(text.toByteArray()) }

    companion object {
        private const val ATTEMPTS = 3
        private val threads = Executors.newCachedThreadPool { Thread(it, "sync-net").apply { isDaemon = true } }
        private const val DENIED_RETRIES = 6
        private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

        /** By the rules of S3 only letters, digits and `-._~` stay as they are. */
        private fun encode(s: String): String = buildString {
            for (b in s.toByteArray()) {
                val ch = b.toInt().toChar()
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-._~") append(ch) else append("%%%02X".format(b.toInt() and 0xFF))
            }
        }

        private fun xml(body: ByteArray): Document? {
            val text = String(body)
            // No answer of S3 has it, and with it a file can be pulled in from outside.
            if (body.isEmpty() || "<!DOCTYPE" in text) return null
            return try {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().apply { setErrorHandler(null) }.parse(InputSource(StringReader(text)))
            } catch (_: SAXException) {
                null
            }
        }

        private fun Document.elements(name: String) = getElementsByTagName("*").let { all -> (0 until all.length).map(all::item).filter { it.nodeName.substringAfterLast(':') == name } }
        private fun Document.text(name: String): String? = elements(name).firstOrNull()?.textContent
    }
}

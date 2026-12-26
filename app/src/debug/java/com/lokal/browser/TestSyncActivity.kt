package com.lokal.browser

import android.app.Activity
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.profiles.ProfileVault
import com.lokal.browser.sync.JsonText
import com.lokal.browser.sync.MemoryStore
import com.lokal.browser.sync.PhoneRecords
import com.lokal.browser.sync.ProfileRecords
import com.lokal.browser.sync.S3Client
import com.lokal.browser.sync.SharedTab
import com.lokal.browser.sync.SyncCrypto
import com.lokal.browser.sync.SyncEngine
import com.lokal.browser.sync.SyncHost
import com.lokal.browser.sync.SyncItem
import com.lokal.browser.sync.SyncState
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Instant
import java.util.Base64
import kotlin.concurrent.thread

/**
 * The core of the sync on Android's own cryptography and at the phone's speed, over adb; answers — `adb logcat -d -s MBCheck`.
 * `--es vectors sync-vectors.json` (in the app's `cache/`). Two made-up devices and a cloud in memory: the app's data aren't touched, nothing leaves the phone.
 */
class TestSyncActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        val vectors = intent.getStringExtra("vectors")?.let { File(cacheDir, File(it).name) } ?: return
        thread {
            val v = JSONObject(vectors.readText())
            val key = crypto(v)
            merging(v)
            passes(key)
            http()
            say("done")
        }
    }

    private fun say(text: String) = Log.i("MBCheck", text)

    private fun <T> timed(name: String, action: () -> T): T {
        val start = SystemClock.elapsedRealtimeNanos()
        return action().also { say("$name: ${(SystemClock.elapsedRealtimeNanos() - start) / 1_000_000} ms") }
    }

    private fun crypto(v: JSONObject): ByteArray {
        val d = v.getJSONObject("deriveKey")
        val key = timed("deriveKey") { SyncCrypto.deriveKey(d.getString("password"), d.getString("bucket"), d.getString("folder")) }
        say("deriveKey same: ${SyncCrypto.hex(key) == d.getString("keyHex")}")
        val sealed = v.getJSONArray("sealedFiles")
        for (i in 0 until sealed.length()) sealed.getJSONObject(i).let {
            say("sealedFiles $i: ${String(SyncCrypto.open(key, it.getString("name"), Base64.getDecoder().decode(it.getString("base64")))) == it.getString("plainUtf8")}")
        }
        val p = v.getJSONObject("passwordProfile")
        val private = ProfileVault.unlock(ProfileCrypto.fromJson(p.getJSONObject("crypto")), p.getString("password"))!!
        val inner = SyncCrypto.open(key, p.getString("name"), Base64.getDecoder().decode(p.getString("base64")))
        say("passwordProfile: ${String(ProfileVault.open(inner.copyOfRange(1, inner.size), private)) == p.getString("plainUtf8")}")
        val s = v.getJSONObject("s3Requests")
        val request = s.getJSONArray("requests").getJSONObject(1)
        val made = S3Client(s.getString("endpoint"), s.getString("region"), "test-bucket", s.getString("accessKey"), s.getString("secretKey"))
            .build("PUT", request.getString("key"), emptyMap(), "hello".toByteArray(), Instant.parse("2026-12-22T19:00:00Z"))
        say("s3Requests: ${made.headers["Authorization"] == request.getJSONObject("headers").getString("Authorization") && made.url == request.getString("url")}")
        val data = ByteArray(6 * 1024 * 1024).also { java.util.Random(1).nextBytes(it) }
        val file = timed("seal 6 MB") { SyncCrypto.seal(key, "a", data) }
        say("open same: " + timed("open 6 MB") { SyncCrypto.open(key, "a", file) }.contentEquals(data))
        return key
    }

    private fun merging(v: JSONObject) {
        for (part in listOf("diff", "merge")) {
            val all = v.getJSONArray(part)
            val good = (0 until all.length()).map(all::getJSONObject).count {
                val state = SyncState(SyncItem.readAll(it.getJSONObject("state").toString()))
                if (part == "diff") state.diff(JsonText.fields(it.getJSONObject("local").toString()), it.getLong("now"), it.getString("device"), it.getBoolean("join"))
                else state.merge(SyncItem.readShared("{\"items\":${it.getJSONObject("remote")}}"), it.getLong("now"))
                JsonText.same(JsonText.fields(state.toJson())["items"], it.getJSONObject("result").toString())
            }
            say("$part: $good of ${all.length()}")
        }
    }

    private fun passes(key: ByteArray) {
        val cloud = MemoryStore()
        val a = Device()
        val b = Device()
        val items = LinkedHashMap<String, Bookmark>()
        for (i in 0 until 70) items["f$i"] = Bookmark("f$i", "Папка $i", parent = if (i < 10) "" else "f${i % 10}")
        for (i in 0 until 900) items["b$i"] = Bookmark("b$i", "Закладка номер $i", "https://example.com/page/$i?query=value", "f${i % 70}")
        a.records = PhoneRecords(a.files, Bookmarks(items).asShown(), List(5000) { HistoryEntry("%016x".format(it), "https://site${it % 300}.ru/article/$it", "Заголовок страницы номер $it", 1_766_000_000_000 - it * 60_000L) })
        for (i in 0 until 200) a.files.write("tab-icons/site$i.ru.png", ByteArray(8_000).also { java.util.Random(i.toLong()).nextBytes(it) })
        fun engine(d: Device, id: String) = SyncEngine(d, cloud, key, "test", id, id)
        val ea = engine(a, "aaa")
        val eb = engine(b, "bbb")
        timed("A first: 970 bookmarks, 5000 history, 200 icons") { ea.run(true) }
        say("in the cloud: ${cloud.files.values.sumOf { it.size } / 1024} KB")
        timed("B first: everything is new") { eb.run(true) }
        timed("A reads B") { ea.run(true) }
        for (i in 1..5) timed("A quiet $i") { ea.run() }
        val more = List(10) { HistoryEntry("new$it", "https://new.ru/$it", "Новая $it", 1_766_000_100_000 + it) }
        b.records = b.records.copy(history = (more.reversed() + b.records.history).take(5000))
        timed("B sends 10 new pages") { eb.run(true) }
        timed("A takes them") { ea.run(true) }
        val restarted = engine(a, "aaa")
        val writes = a.files.writes + a.stateFiles.writes
        timed("A after a restart") { restarted.run(true) }
        say("same: ${a.records.history == b.records.history && a.records.bookmarks.items == b.records.bookmarks.items && a.records.history.first().id == "new9"}, " +
            "written after the restart: ${a.files.writes + a.stateFiles.writes - writes}")
        Runtime.getRuntime().gc()
        say("heap: ${Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1024 / 1024} MB, native ${Debug.getNativeHeapAllocatedSize() / 1024 / 1024} MB")
    }

    /** Android has its own HTTP and XML: the client against a tiny storage inside this app. */
    private fun http() = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
        val files = sortedMapOf<String, ByteArray>()
        thread {
            while (true) {
                val socket = try { server.accept() } catch (_: IOException) { return@thread }
                socket.use {
                    val input = DataInputStream(it.getInputStream())
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(input.readByte().toInt().toChar())
                    val (method, target) = head.lines()[0].split(' ')
                    val length = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                    val body = ByteArray(length).also(input::readFully)
                    val file = files[target]
                    val (status, answer) = when {
                        method == "PUT" -> { files[target] = body; 200 to ByteArray(0) }
                        method == "DELETE" -> { files.remove(target); 204 to null }
                        "?" in target -> 200 to ("<?xml version=\"1.0\"?><ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\"><IsTruncated>false</IsTruncated>" +
                            files.keys.joinToString("") { "<Contents><Key>${it.removePrefix("/bucket/")}&amp;</Key></Contents>" } + "</ListBucketResult>").toByteArray()
                        file == null -> 404 to "<Error><Code>NoSuchKey</Code></Error>".toByteArray()
                        "if-none-match: \"1\"" in head.toString().lowercase() -> 304 to null
                        else -> 200 to file
                    }
                    it.getOutputStream().write("HTTP/1.1 $status X\r\nETag: \"1\"\r\n${answer?.let { a -> "Content-Length: ${a.size}\r\n" }.orEmpty()}Connection: close\r\n\r\n".toByteArray() + (answer ?: ByteArray(0)))
                }
            }
        }
        val client = S3Client("http://127.0.0.1:${server.localPort}", "r", "bucket", "k", "s")
        val data = ByteArray(2_000_000) { it.toByte() }
        client.put("a/b", data)
        val got = client.get("a/b")
        val same = got.data.contentEquals(data)
        val notModified = client.get("a/b", got.etag).notModified
        val list = client.list("a/")
        client.delete("a/b")
        say("http: put and get $same, 304 $notModified, list ${list == listOf("a/b&")}, 404 ${client.get("a/b").data == null}")
    }

    private class Files : ProfileFiles {
        val all = HashMap<String, ByteArray>()
        var writes = 0
        override fun read(path: String) = all[path]
        override fun write(path: String, data: ByteArray) { all[path] = data; writes++ }
        override fun delete(path: String) { all.remove(path) }
        override fun list(prefix: String) = all.keys.filter { it.startsWith("$prefix/") }
    }

    private class Device : SyncHost {
        val files = Files()
        override val stateFiles = Files()
        var records = PhoneRecords(files, Bookmarks(), emptyList())
        override fun supports(key: String) = key.startsWith("bm") || key.startsWith("h/") || key.startsWith("f/tab-icons/") || key.startsWith("profile/")
        override fun captureCommon(blobs: MutableMap<String, () -> ByteArray?>) = mapOf("profile/default" to """{"n":"Основной","b":false,"c":"2026-01-01T00:00:00Z"}""")
        override fun applyCommon(changes: Map<String, String?>, shared: (String) -> String?, blob: (String) -> ByteArray?) = changes.keys
        override fun profiles() = listOf(ProfileInfo(ProfileInfo.DEFAULT_ID, "Основной", createdUtc = "2026-01-01T00:00:00Z"))
        override fun read(profile: ProfileInfo) = records
        override fun commit(profile: ProfileInfo, old: ProfileRecords, new: ProfileRecords, history: Boolean): Boolean {
            if (records !== old) return false
            records = new as PhoneRecords
            return true
        }
        override fun filesChanged(profile: ProfileInfo, paths: List<String>) {}
        override fun flush() {}
        override fun privateKey(profileId: String): ByteArray? = null
        override fun tabs(profile: ProfileInfo) = emptyList<SharedTab>()
        override fun closeTabs(profile: ProfileInfo, requests: List<com.lokal.browser.sync.CloseRequest>) = 0
        override fun otherTabs(profile: ProfileInfo) = com.lokal.browser.sync.OtherTabs()
        override fun commitOtherTabs(profile: ProfileInfo, old: com.lokal.browser.sync.OtherTabs, new: com.lokal.browser.sync.OtherTabs) = true
        override fun confirmMassDelete(profile: ProfileInfo, count: Int) = null
    }
}

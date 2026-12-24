package com.lokal.browser.web

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SealedFolder
import com.lokal.browser.data.objects
import com.lokal.browser.data.strings
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.concurrent.CopyOnWriteArraySet
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The files of a [SavedPage]: each answers for the addresses it was loaded from, so the page lives at its own address, with its own
 * storage, and doesn't notice that there is no internet. File 0 is the list of the others. Any thread.
 */
class SavedCopy(val page: SavedPage, private val folder: SealedFolder, files: List<Entry>) {
    /** [type] — the whole Content-Type. */
    class Entry(val number: Int, val urls: List<String>, val type: String, val size: Long, val headers: Map<String, String> = emptyMap(), /** Texts are, with gzip. */ val packed: Boolean = false)

    private val byUrl = HashMap<String, Entry>()
    /** Without `?…`; null — several different ones. */
    private val byPath = HashMap<String, Entry?>()

    init {
        for (e in files) for (url in e.urls) {
            byUrl[url] = e
            val path = url.substringBefore('?')
            byPath[path] = if (path in byPath && byPath[path] !== e) null else e
        }
    }

    /** What is asked for with a number that is new each time is the same file. */
    fun find(url: String): Entry? = url.substringBefore('#').let { byUrl[it] ?: byPath[it.substringBefore('?')] }

    fun open(e: Entry): InputStream = folder.open(e.number).let { if (e.packed) GZIPInputStream(it, 1 shl 16) else it }

    /** Of a page saved as a picture. */
    fun html(): String = open(find(page.url) ?: throw IOException("No page")).use { it.readBytes() }.toString(Charsets.UTF_8)

    fun answer(request: WebResourceRequest): WebResourceResponse? {
        if (request.method != "GET") return null
        val entry = find(request.url.toString()) ?: return null
        fun asked(name: String) = request.requestHeaders.entries.firstOrNull { it.key.equals(name, true) }?.value
        val stream = try { open(entry) } catch (_: IOException) { return null }
        val headers = HashMap(entry.headers)
        // It was allowed once.
        val origin = asked("Origin")
        headers["Access-Control-Allow-Origin"] = origin ?: "*"
        if (origin != null) headers["Access-Control-Allow-Credentials"] = "true"
        headers.putIfAbsent("Cross-Origin-Resource-Policy", "cross-origin")
        val (mime, charset) = typeOf(entry.type)
        // The engine skips to the place by itself, we only say which part it is.
        val from = asked("Range")?.let(::startOf)?.takeIf { it < entry.size && !entry.packed }
        if (from != null) headers["Content-Range"] = "bytes $from-${entry.size - 1}/${entry.size}"
        return WebResourceResponse(mime, charset, if (from != null) 206 else 200, if (from != null) "Partial Content" else "OK", headers, stream)
    }

    /** Collects a new copy. Any thread. */
    class Writer(private val folder: SealedFolder) {
        private val files = ArrayList<Entry>()
        private val known = HashSet<String>()
        private var next = 1
        var size = 0L
            private set
        val count: Int @Synchronized get() = files.size

        /** False — there already is one. */
        @Synchronized
        fun isNew(url: String) = url !in known

        /** A file being written; it counts only after [done]. */
        inner class File(private val urls: List<String>, private val type: String, private val headers: Map<String, String>) {
            private val number = synchronized(this@Writer) { next++ }
            /** A blocker of ads alone adds 700 KB of styles to every page. */
            private val packed = Regex("text/(html|css)|image/svg", RegexOption.IGNORE_CASE).containsMatchIn(type)
            private val out: OutputStream = folder.write(number).let { if (packed) GZIPOutputStream(it, 1 shl 16) else it }
            private var length = 0L

            fun write(part: ByteArray, count: Int = part.size) {
                out.write(part, 0, count)
                length += count
            }

            fun done() {
                out.close()
                synchronized(this@Writer) {
                    val fresh = urls.filter(known::add)
                    files += Entry(number, fresh, type, length, headers, packed)
                    size += length
                }
            }

            fun drop() = runCatching { out.close() }
        }

        @Synchronized
        fun finish() = folder.write(0).use { it.write(toJson(files).toString().toByteArray()) }
    }

    companion object {
        /** Those shown in tabs now: service workers belong to no tab, and ask all of them. */
        val shown = CopyOnWriteArraySet<SavedCopy>()

        /** Without them a game with threads or somebody else's frame doesn't work. */
        val KEPT_HEADERS = listOf("Cross-Origin-Opener-Policy", "Cross-Origin-Embedder-Policy", "Cross-Origin-Resource-Policy", "Service-Worker-Allowed", "Origin-Agent-Cluster")

        fun folderOf(folder: java.io.File, key: String) = SealedFolder(folder, Base64.getDecoder().decode(key))

        /** Reads the disk. */
        fun load(page: SavedPage, folder: java.io.File): SavedCopy = folderOf(folder, page.key).let { f ->
            try {
                SavedCopy(page, f, fromJson(JSONObject(f.open(0).use { it.readBytes() }.toString(Charsets.UTF_8))))
            } catch (e: org.json.JSONException) {
                throw IOException(e)
            }
        }

        internal fun toJson(files: List<Entry>) = JSONObject().put("Files", JSONArray(files.map {
            JSONObject().put("N", it.number).put("Urls", JSONArray(it.urls)).put("Type", it.type).put("Size", it.size).put("Headers", JSONObject(it.headers)).putOpt("Packed", true.takeIf { _ -> it.packed })
        }))

        internal fun fromJson(o: JSONObject) = o.optJSONArray("Files").objects().map { f ->
            val headers = f.optJSONObject("Headers") ?: JSONObject()
            Entry(f.getInt("N"), f.optJSONArray("Urls").strings(), f.optString("Type"), f.optLong("Size"), headers.keys().asSequence().associateWith(headers::getString), f.optBoolean("Packed"))
        }

        /** "text/html; charset=utf-8" → the type and the charset. */
        internal fun typeOf(type: String): Pair<String, String?> {
            val parts = type.split(';').map(String::trim)
            val charset = parts.drop(1).firstOrNull { it.startsWith("charset=", true) }?.substringAfter('=')?.trim('"', '\'')?.ifEmpty { null }
            return parts[0].lowercase().ifEmpty { "application/octet-stream" } to charset
        }

        /** "bytes=100-" → 100; null — not such a simple one. */
        internal fun startOf(range: String): Long? = Regex("""bytes=(\d+)-\d*""").matchEntire(range.trim())?.groupValues?.get(1)?.toLongOrNull()
    }
}

package com.lokal.browser.ext

import com.lokal.browser.l10n.L
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Paths inside an extension: they come from its files, from addresses and from other devices. */
object PackagePath {
    /** Without `./` and the first `/`; null — it leads out of the package, or isn't a path at all. */
    fun of(address: String): String? {
        if (address.any { it == '\\' || it == ':' || it < ' ' }) return null
        val parts = ArrayList<String>()
        for (p in address.split('/')) when (p) {
            "", "." -> {}
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> parts += p
        }
        return parts.joinToString("/").ifEmpty { null }
    }

    /** From an address on the page: `%20` and the like are turned back — once, and only then is the path looked at. */
    fun ofEncoded(address: String): String? {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < address.length) {
            val c = address[i]
            if (c == '%') {
                val code = address.substring(i + 1, minOf(i + 3, address.length)).takeIf { it.length == 2 }?.toIntOrNull(16) ?: return null
                out.write(code)
                i += 3
            } else {
                val n = if (c.isHighSurrogate() && i + 1 < address.length) 2 else 1
                out.write(address.substring(i, i + n).toByteArray())
                i += n
            }
        }
        return of(out.toString("UTF-8"))
    }
}

/**
 * Files of an extension. They stay in the zip they came in and are read straight from it: nothing is ever unpacked to the disk, so no path can
 * get out of the folder, and an extension of half a gigabyte (AdBlock) takes as much room as its package. Any thread.
 */
class ExtPackage(private val file: File) : Closeable {
    private val zip: ZipFile
    /** Path → the entry; all the files may lie in one folder. */
    private val entries: Map<String, ZipEntry>

    init {
        zip = try { ZipFile(file) } catch (_: IOException) { throw ExtensionError(L.t("extensions.error.package_broken")) }
        try {
            entries = read()
        } catch (e: IOException) {
            zip.close()
            throw e
        }
    }

    private fun read(): Map<String, ZipEntry> {
        val all = LinkedHashMap<String, ZipEntry>()
        var total = 0L
        for (e in zip.entries()) {
            if (e.isDirectory) continue
            if (all.size >= MAX_FILES) throw ExtensionError(L.t("extensions.error.too_many_files"))
            // Such a package was made to do harm: Chrome doesn't take it either.
            if (e.name.startsWith("/") || e.name.split('/').any { it == ".." } || PackagePath.of(e.name) != e.name) throw ExtensionError(L.t("extensions.error.bad_file_names"))
            total += e.size.coerceAtLeast(0)
            if (total > MAX_TOTAL) throw ExtensionError(L.t("extensions.error.too_big"))
            all[e.name] = e
        }
        if (MANIFEST in all) return all
        val inside = all.keys.firstOrNull { it.endsWith("/$MANIFEST") && it.count { c -> c == '/' } == 1 } ?: return all
        val prefix = inside.removeSuffix(MANIFEST)
        return all.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
    }

    val paths: Set<String> get() = entries.keys

    fun has(path: String) = path in entries

    fun packedSize(path: String): Long = entries[path]?.compressedSize ?: 0

    fun open(path: String): InputStream? = entries[path]?.let(zip::getInputStream)

    /** The whole file; one that turns out longer than it says, or than [limit], isn't read. */
    fun read(path: String, limit: Int = MAX_FILE): ByteArray? {
        val e = entries[path] ?: return null
        if (e.size > limit) throw ExtensionError(L.t("extensions.error.file_too_big", "path" to path))
        return zip.getInputStream(e).use { it.limited(limit, path) }
    }

    fun text(path: String): String? = read(path)?.let { String(it, Charsets.UTF_8).removePrefix("\uFEFF") }

    override fun close() = zip.close()

    companion object {
        private const val MANIFEST = "manifest.json"
        const val MAX_FILES = 50_000
        const val MAX_TOTAL = 1024L * 1024 * 1024
        const val MAX_FILE = 64 * 1024 * 1024

        fun InputStream.limited(limit: Int, path: String = ""): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val part = ByteArray(65_536)
            while (true) {
                val n = read(part)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > limit) throw ExtensionError(L.t("extensions.error.file_too_big", "path" to path))
                out.write(part, 0, n)
            }
        }

        fun mime(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "text/javascript"
            "css" -> "text/css"
            "json", "map" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "ttf" -> "font/ttf"
            "wasm" -> "application/wasm"
            "mp3" -> "audio/mpeg"
            "txt", "md" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}

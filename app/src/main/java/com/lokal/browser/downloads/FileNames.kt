package com.lokal.browser.downloads

import com.lokal.browser.l10n.L
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Base64

/** The name of a downloaded file. Pure, tested in FileNamesTest. */
object FileNames {
    private const val MAX = 120

    /**
     * [disposition] — the server's `Content-Disposition`, [given] — `<a download="…">`, [extensionOf] — the usual
     * extension of a type, without the dot.
     */
    fun guess(url: String, disposition: String?, given: String?, mime: String?, extensionOf: (String) -> String?): String {
        val name = fromDisposition(disposition) ?: given?.takeIf { it.isNotBlank() } ?: fromUrl(url)
        val clean = clean(name.orEmpty()).ifEmpty { L.t("downloads.default_file_name") }
        if ('.' in clean.drop(1).takeLast(9)) return clean
        val extension = mime?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it != "application/octet-stream" }?.let(extensionOf)
        return if (extension == null) clean else "$clean.$extension"
    }

    /** RFC 6266: `filename*=UTF-8''…` is better than `filename="…"`. */
    fun fromDisposition(value: String?): String? {
        if (value.isNullOrBlank()) return null
        EXTENDED.find(value)?.let { m ->
            val charset = runCatching { Charset.forName(m.groupValues[1]) }.getOrNull() ?: Charsets.UTF_8
            unescape(m.groupValues[2], charset)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val plain = QUOTED.find(value)?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1") ?: BARE.find(value)?.groupValues?.get(1) ?: return null
        // Servers often send UTF-8 as it is, headers are read as Latin-1.
        val raw = if (plain.all { it.code < 256 } && plain.any { it.code > 127 }) utf8OrNull(plain.toByteArray(Charsets.ISO_8859_1)) ?: plain else plain
        return (if (Regex("%[0-9a-fA-F]{2}").containsMatchIn(raw)) unescape(raw, Charsets.UTF_8) ?: raw else raw).takeIf { it.isNotBlank() }
    }

    private val EXTENDED = Regex("(?i)(?:^|[;\\s])filename\\*\\s*=\\s*([\\w-]*)'[^']*'([^;\\s]+)")
    private val QUOTED = Regex("(?i)(?:^|[;\\s])filename\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val BARE = Regex("(?i)(?:^|[;\\s])filename\\s*=\\s*([^;\"\\s][^;]*)")

    private fun fromUrl(url: String): String? {
        if (!url.startsWith("http", true)) return null
        val path = url.substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "")
        val last = path.trimEnd('/').substringAfterLast('/')
        return (unescape(last, Charsets.UTF_8) ?: last).ifEmpty { url.substringAfter("://").substringBefore('/').substringBefore(':').replace('.', '_') }
    }

    /** No folders, nothing invisible that hides the real extension (`exe.txt` written from right to left). */
    fun clean(name: String): String {
        val one = name.map { c ->
            when {
                c in "/\\:*?\"<>|" -> '_'
                c.isISOControl() || c.category == CharCategory.FORMAT -> ' '
                else -> c
            }
        }.joinToString("").trim(' ', '.')
        if (one.length <= MAX) return one
        val extension = one.substringAfterLast('.', "").takeIf { it.length in 1..9 }?.let { ".$it" }.orEmpty()
        return one.take(MAX - extension.length).trimEnd().let { if (it.last().isHighSurrogate()) it.dropLast(1) else it } + extension
    }

    private fun unescape(text: String, charset: Charset): String? {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val code = if (text[i] == '%') text.drop(i + 1).take(2).takeIf { it.length == 2 }?.toIntOrNull(16) else null
            if (code != null) { out.write(code); i += 3 } else { out.write(text[i].toString().toByteArray(charset)); i++ }
        }
        return if (charset == Charsets.UTF_8) utf8OrNull(out.toByteArray()) else String(out.toByteArray(), charset)
    }

    private fun utf8OrNull(bytes: ByteArray): String? = String(bytes, Charsets.UTF_8).takeIf { '\uFFFD' !in it }
}

/** `data:image/png;base64,…` */
class DataUrl(val mime: String, val bytes: ByteArray) {
    companion object {
        fun parse(url: String): DataUrl? {
            if (!url.startsWith("data:", true) || ',' !in url) return null
            val head = url.substring(5, url.indexOf(','))
            val body = url.substring(url.indexOf(',') + 1)
            val raw = ByteArrayOutputStream()
            var i = 0
            while (i < body.length) {
                val code = if (body[i] == '%' && i + 2 < body.length) body.substring(i + 1, i + 3).toIntOrNull(16) else null
                if (code != null) { raw.write(code); i += 3 } else {
                    val whole = if (body[i].isHighSurrogate() && i + 1 < body.length) 2 else 1
                    raw.write(body.substring(i, i + whole).toByteArray()); i += whole
                }
            }
            val bytes = if (!head.endsWith(";base64", true)) raw.toByteArray() else try {
                Base64.getMimeDecoder().decode(raw.toByteArray())
            } catch (_: IllegalArgumentException) {
                return null
            }
            return DataUrl(head.substringBefore(';').lowercase().ifEmpty { "text/plain" }, bytes)
        }
    }
}

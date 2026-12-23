package com.lokal.browser.ext

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Reads a LevelDB of Chromium, where extensions of the PC keep `chrome.storage` (SYNC.md, 5.4): [files] — name → contents. Only reading, and
 * only what is needed: all live records, the newest of each key. The copy may have been made while the browser was writing, so a broken end
 * of a journal is just the end. Format: github.com/google/leveldb, doc/table_format.md, log_format.md, impl.md. Pure.
 */
object LevelDb {
    class Broken(message: String) : IOException(message)

    fun read(files: Map<String, ByteArray>): Map<String, ByteArray> {
        val newest = HashMap<String, Pair<Long, ByteArray?>>()
        fun take(key: ByteArray, order: Long, value: ByteArray?) {
            // Bytes one to one: a key isn't always text.
            val k = String(key, Charsets.ISO_8859_1)
            val old = newest[k]
            if (old == null || order >= old.first) newest[k] = order to value
        }
        val live = live(files)
        for ((name, data) in files) {
            val (number, kind) = split(name) ?: continue
            when (kind) {
                "ldb", "sst" -> if (live == null || number in live.tables) table(data, ::take)
                "log" -> if (live == null || number >= live.journal || number == live.previous) journal(data) { batch(it, ::take) }
            }
        }
        return newest.mapNotNull { (k, v) -> v.second?.let { String(k.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) to it } }.toMap()
    }

    private fun split(name: String): Pair<Long, String>? = name.substringAfterLast('/').let { n -> n.substringBefore('.').toLongOrNull()?.let { it to n.substringAfter('.', "") } }

    private class Live(val tables: Set<Long>, val journal: Long, val previous: Long)

    /** Which files count; null — it isn't known or not all of them are here: then everything is read. */
    private fun live(files: Map<String, ByteArray>): Live? {
        val byName = files.mapKeys { it.key.substringAfterLast('/') }
        val manifest = byName["CURRENT"]?.let { byName[String(it).trim()] } ?: return null
        val tables = HashSet<Long>()
        var journal = 0L
        var previous = 0L
        try {
            journal(manifest) { edit ->
                val r = Reader(edit)
                while (!r.done) when (r.number().toInt()) {
                    1 -> r.piece()
                    2 -> journal = r.number()
                    3, 4 -> r.number()
                    5 -> { r.number(); r.piece() }
                    6 -> { r.number(); tables -= r.number() }
                    7 -> { r.number(); tables += r.number(); r.number(); r.piece(); r.piece() }
                    9 -> previous = r.number()
                    else -> throw Broken("Unknown edit")
                }
            }
        } catch (_: Broken) {
            return null
        }
        val here = byName.keys.mapNotNull { split(it) }.filter { it.second == "ldb" || it.second == "sst" }.map { it.first }.toSet()
        return Live(tables, journal, previous).takeIf { here.containsAll(tables) }
    }

    // ───────────────────────────── journal ─────────────────────────────

    private const val BLOCK = 32_768

    private fun journal(data: ByteArray, record: (ByteArray) -> Unit) {
        val whole = ByteArrayOutputStream()
        var i = 0
        while (i + 7 <= data.size) {
            val left = BLOCK - i % BLOCK
            if (left < 7) { i += left; continue }
            val length = (data[i + 4].toInt() and 255) or (data[i + 5].toInt() and 255 shl 8)
            val type = data[i + 6].toInt()
            // Zeros — room taken in advance.
            if (type == 0 && length == 0) { i += left; continue }
            if (length > left - 7 || i + 7 + length > data.size) return
            if (Crc32c.masked(data, i + 6, length + 1) != Reader(data, i).int()) { whole.reset(); i += left; continue }
            if (type == 1 || type == 2) whole.reset()
            whole.write(data, i + 7, length)
            if (type == 1 || type == 4) { record(whole.toByteArray()); whole.reset() }
            i += 7 + length
        }
    }

    private fun batch(data: ByteArray, take: (ByteArray, Long, ByteArray?) -> Unit) {
        if (data.size < 12) return
        val r = Reader(data)
        var order = r.long()
        repeat(r.int()) {
            when (r.byte()) {
                1 -> take(r.piece(), order, r.piece())
                0 -> take(r.piece(), order, null)
                else -> throw Broken("Unknown record")
            }
            order++
        }
    }

    // ───────────────────────────── tables ─────────────────────────────

    private val MAGIC = 0xdb4775248b80fb57uL.toLong()

    private fun table(data: ByteArray, take: (ByteArray, Long, ByteArray?) -> Unit) {
        if (data.size < 48 || Reader(data, data.size - 8).long() != MAGIC) throw Broken("Not a table")
        val end = Reader(data, data.size - 48)
        end.number(); end.number() // where the filters are
        block(data, end.number(), end.number()) { _, handle ->
            val h = Reader(handle)
            block(data, h.number(), h.number()) { key, value ->
                if (key.size < 8) throw Broken("Short key")
                val tag = Reader(key, key.size - 8).long()
                take(key.copyOf(key.size - 8), tag ushr 8, value.takeIf { tag and 255 == 1L })
            }
        }
    }

    private fun block(data: ByteArray, from: Long, size: Long, entry: (ByteArray, ByteArray) -> Unit) {
        if (from < 0 || size < 4 || from + size + 5 > data.size) throw Broken("Block out of the file")
        val at = from.toInt()
        val length = size.toInt()
        if (Crc32c.masked(data, at, length + 1) != Reader(data, at + length + 1).int()) throw Broken("Damaged block")
        val b = when (data[at + length].toInt()) {
            0 -> data.copyOfRange(at, at + length)
            1 -> Snappy.unpack(data.copyOfRange(at, at + length))
            else -> throw Broken("Unknown compression")
        }
        val restarts = Reader(b, b.size - 4).int()
        val end = b.size - 4L - restarts * 4L
        if (restarts < 0 || end < 0) throw Broken("Broken block")
        val r = Reader(b, 0, end.toInt())
        var key = ByteArray(0)
        while (!r.done) {
            val shared = r.number().toInt()
            val own = r.number().toInt()
            val value = r.number().toInt()
            if (shared < 0 || shared > key.size) throw Broken("Broken key")
            key = key.copyOf(shared) + r.bytes(own)
            entry(key, r.bytes(value))
        }
    }

    /** Little-endian numbers. */
    internal class Reader(private val b: ByteArray, private var i: Int = 0, private val end: Int = b.size) {
        val done get() = i >= end
        fun byte(): Int { if (i < 0 || i >= end) throw Broken("Too short"); return b[i++].toInt() and 255 }
        fun int(): Int = (0..3).fold(0) { v, n -> v or (byte() shl n * 8) }
        fun long(): Long = (0..7).fold(0L) { v, n -> v or (byte().toLong() shl n * 8) }
        fun number(): Long {
            var v = 0L
            for (shift in 0..63 step 7) { val c = byte(); v = v or ((c and 127).toLong() shl shift); if (c and 128 == 0) return v }
            throw Broken("Broken number")
        }
        fun bytes(n: Int): ByteArray { if (n < 0 || n > end - i) throw Broken("Too short"); return b.copyOfRange(i, i + n).also { i += n } }
        fun piece(): ByteArray = bytes(number().let { if (it in 0..Int.MAX_VALUE) it.toInt() else -1 })
    }
}

/** Decompression only: github.com/google/snappy, format_description.txt. */
internal object Snappy {
    private const val MAX = 64 * 1024 * 1024

    fun unpack(data: ByteArray): ByteArray {
        val r = LevelDb.Reader(data)
        val size = r.number()
        if (size !in 0..MAX) throw LevelDb.Broken("Too big")
        val out = ByteArray(size.toInt())
        var at = 0
        while (!r.done) {
            val tag = r.byte()
            if (tag and 3 == 0) {
                var n = tag shr 2
                if (n >= 60) n = (0 until n - 59).fold(0) { v, k -> v or (r.byte() shl k * 8) }
                if (n < 0 || n >= out.size - at) throw LevelDb.Broken("Broken compression")
                r.bytes(n + 1).copyInto(out, at)
                at += n + 1
            } else {
                val (n, back) = when (tag and 3) {
                    1 -> (tag shr 2 and 7) + 4 to ((tag shr 5 shl 8) or r.byte())
                    2 -> (tag shr 2) + 1 to (r.byte() or (r.byte() shl 8))
                    else -> (tag shr 2) + 1 to r.int()
                }
                if (back <= 0 || back > at || n > out.size - at) throw LevelDb.Broken("Broken compression")
                // Byte by byte: the piece may overlap itself.
                repeat(n) { out[at] = out[at - back]; at++ }
            }
        }
        if (at != out.size) throw LevelDb.Broken("Broken compression")
        return out
    }
}

/** java.util.zip has it only since Android 14. */
internal object Crc32c {
    private const val POLY = 0x82f63b78.toInt()
    private val table = IntArray(256) { n -> (0 until 8).fold(n) { c, _ -> if (c and 1 != 0) (c ushr 1) xor POLY else c ushr 1 } }

    fun of(b: ByteArray, from: Int, count: Int): Int {
        var c = -1
        for (i in from until from + count) c = table[(c xor b[i].toInt()) and 255] xor (c ushr 8)
        return c.inv()
    }

    /** As LevelDB writes it. */
    fun masked(b: ByteArray, from: Int, count: Int): Int = of(b, from, count).let { ((it ushr 15) or (it shl 17)) + 0xa282ead8L.toInt() }
}

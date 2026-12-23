package com.lokal.browser.ext

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Files are made here by the description of the format; with a real database of the engine it was checked on the phone (docs/agents/EXTENSIONS.md). */
class LevelDbTest {
    private fun le(n: Long, bytes: Int) = ByteArray(bytes) { (n shr it * 8).toByte() }
    private fun v(n: Int): ByteArray = if (n < 128) byteArrayOf(n.toByte()) else byteArrayOf((n and 127 or 128).toByte()) + v(n ushr 7)
    private fun piece(b: ByteArray) = v(b.size) + b
    private fun b(s: String) = s.toByteArray()

    private fun batch(order: Long, vararg items: Pair<String, String?>) = le(order, 8) + le(items.size.toLong(), 4) +
        items.map { (k, x) -> if (x == null) byteArrayOf(0) + piece(b(k)) else byteArrayOf(1) + piece(b(k)) + piece(b(x)) }.reduce(ByteArray::plus)

    private fun journal(vararg records: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (r in records) {
            var from = 0
            do {
                var left = 32768 - out.size() % 32768
                if (left < 7) { out.write(ByteArray(left)); left = 32768 }
                val n = minOf(left - 7, r.size - from)
                val type = if (from == 0) (if (n == r.size) 1 else 2) else if (from + n == r.size) 4 else 3
                val body = byteArrayOf(type.toByte()) + r.copyOfRange(from, from + n)
                out.write(le(Crc32c.masked(body, 0, body.size).toLong(), 4) + le(n.toLong(), 2) + body)
                from += n
            } while (from < r.size)
        }
        return out.toByteArray()
    }

    /** The second and later keys share their beginning with the previous one. */
    private fun block(items: List<Pair<ByteArray, ByteArray>>): ByteArray {
        var out = ByteArray(0)
        var last = ByteArray(0)
        for ((k, x) in items) {
            val shared = k.indices.takeWhile { it < last.size && k[it] == last[it] }.size
            out += v(shared) + v(k.size - shared) + v(x.size) + k.copyOfRange(shared, k.size) + x
            last = k
        }
        return out + le(0, 4) + le(1, 4)
    }

    private fun table(vararg items: Triple<String, Long, String?>, packed: Boolean = false): ByteArray {
        var file = ByteArray(0)
        fun put(block: ByteArray, packed: Boolean): ByteArray {
            // Literals only, 60 bytes at a time: the simplest compression there is.
            val data = if (packed) v(block.size) + block.asList().chunked(60).map { byteArrayOf((it.size - 1 shl 2).toByte()) + it }.reduce(ByteArray::plus) else block
            val at = v(file.size) + v(data.size)
            val body = data + byteArrayOf(if (packed) 1 else 0)
            file += body + le(Crc32c.masked(body, 0, body.size).toLong(), 4)
            return at
        }
        val handle = put(block(items.map { (k, n, x) -> b(k) + le(n shl 8 or (if (x == null) 0 else 1), 8) to b(x.orEmpty()) }), packed)
        val index = put(block(listOf(b("zz") + ByteArray(8) to handle)), false)
        val footer = v(0) + v(0) + index
        return file + footer + ByteArray(40 - footer.size) + le(0xdb4775248b80fb57uL.toLong(), 8)
    }

    private fun read(vararg files: Pair<String, ByteArray>) = LevelDb.read(files.toMap()).mapValues { String(it.value) }

    @Test fun checksum() = assertEquals(0xE3069283.toInt(), Crc32c.of(b("123456789"), 0, 9))

    @Test fun journalAloneWithLongAndDeletedRecords() {
        val long = "\"${"я".repeat(50_000)}\""
        val log = journal(batch(1, "a" to "1", "b" to "2"), batch(3, "long" to long), batch(4, "a" to null, "b" to "3"), batch(6, "ключ" to "4"))
        assertEquals(mapOf("b" to "3", "long" to long, "ключ" to "4"), read("000003.log" to log))
        // Copied in the middle of writing: what was whole is there.
        assertEquals(mapOf("b" to "3", "long" to long), read("000003.log" to log.copyOf(log.size - 3)))
        assertEquals(mapOf("b" to "3", "long" to long, "ключ" to "4"), read("000003.log" to log + ByteArray(500)))
    }

    @Test fun tablesAndTheJournalTogether() {
        val old = table(Triple("app", 1, "1"), Triple("apple", 2, "2"), Triple("b", 3, "3"))
        val new = table(Triple("apple", 5, "5"), Triple("b", 6, null), packed = true)
        val log = journal(batch(9, "app" to "9"))
        assertEquals(mapOf("app" to "9", "apple" to "5"), read("000005.ldb" to old, "000007.ldb" to new, "000008.log" to log, "LOCK" to ByteArray(0)))
    }

    @Test fun manifestSaysWhichFilesLive() {
        fun edit(vararg parts: ByteArray) = parts.reduce(ByteArray::plus)
        fun add(n: Int) = v(7) + v(0) + v(n) + v(10) + piece(b("a")) + piece(b("z"))
        val manifest = journal(edit(v(1) + piece(b("cmp")), v(2) + v(3), add(5)), edit(v(6) + v(0) + v(5), add(7), v(2) + v(8), v(3) + v(9), v(4) + v(9)))
        val dead = table(Triple("ghost", 1, "1"))
        val alive = table(Triple("a", 2, "2"))
        val files = arrayOf("CURRENT" to b("MANIFEST-000004\n"), "MANIFEST-000004" to manifest, "000005.ldb" to dead, "000007.ldb" to alive, "000003.log" to journal(batch(1, "ghost2" to "1")))
        assertEquals(mapOf("a" to "2"), read(*files))
        // Without one of the live tables — everything there is.
        assertEquals(setOf("ghost", "ghost2"), read(*files.filter { it.first != "000007.ldb" }.toTypedArray()).keys)
    }

    @Test fun damageIsAnErrorNotNonsense() {
        val t = table(Triple("a", 1, "1"))
        for (at in listOf(0, 5, t.size - 1, t.size - 45)) assertThrows(LevelDb.Broken::class.java) { read("1.ldb" to t.clone().also { it[at] = (it[at] + 1).toByte() }) }
        assertThrows(LevelDb.Broken::class.java) { read("1.ldb" to ByteArray(10)) }
    }

    @Test fun snappyCopies() {
        // "abcd", then 8 bytes from 4 back (overlapping), then a long offset form.
        assertEquals("abcdabcdabcdab", String(Snappy.unpack(v(14) + byteArrayOf(12) + b("abcd") + byteArrayOf(17, 4) + byteArrayOf(6, 8, 0))))
        for (bad in listOf(v(5) + byteArrayOf(12) + b("abcd"), v(4) + byteArrayOf(1, 9), v(2) + byteArrayOf(12) + b("abcd"), v(Int.MAX_VALUE))) assertThrows(LevelDb.Broken::class.java) { Snappy.unpack(bad) }
    }

    @Test fun dataOfAnotherDevice() {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                for ((name, data) in listOf(
                    "Local Extension Settings/000003.log" to journal(batch(1, "on" to "true", "bad" to "{")), "Sync Extension Settings/000003.log" to journal(batch(1, "s" to "\"x\"")),
                    "IndexedDB/1" to ByteArray(5), "../../evil" to ByteArray(5),
                )) { z.putNextEntry(ZipEntry(name)); z.write(data) }
            }
        }.toByteArray()
        assertEquals(mapOf("local" to mapOf("on" to "true"), "sync" to mapOf("s" to "\"x\"")), ProfileExtension.readShared(zip))
    }
}

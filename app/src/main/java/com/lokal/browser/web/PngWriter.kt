package com.lokal.browser.web

import java.io.Closeable
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/** Writes a PNG row by row: Android's own writer needs the whole picture in memory once more. Doesn't close [target]. */
internal class PngWriter(target: OutputStream, private val width: Int, height: Int) : Closeable {
    private val out = DataOutputStream(target)
    private val deflater = Deflater(4)
    private val packed = ByteArray(1 shl 16)
    private var line = ByteArray(1 + width * 3)
    private var above = ByteArray(width * 3)

    init {
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val header = java.nio.ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(2).put(0).put(0).put(0)
        chunk("IHDR", header.array(), 13)
    }

    /** ARGB; the transparency is dropped. */
    fun row(colors: IntArray) {
        line[0] = 2 // each byte is written as the difference from the one above
        for (x in 0 until width) {
            val c = colors[x]
            put(x * 3, c shr 16)
            put(x * 3 + 1, c shr 8)
            put(x * 3 + 2, c)
        }
        deflater.setInput(line)
        while (!deflater.needsInput()) pack()
    }

    private fun put(at: Int, value: Int) {
        line[at + 1] = (value - above[at]).toByte()
        above[at] = value.toByte()
    }

    private fun pack() {
        val count = deflater.deflate(packed)
        if (count > 0) chunk("IDAT", packed, count)
    }

    private fun chunk(type: String, data: ByteArray, count: Int) {
        val name = type.toByteArray(Charsets.US_ASCII)
        out.writeInt(count)
        out.write(name)
        out.write(data, 0, count)
        out.writeInt(CRC32().apply { update(name); update(data, 0, count) }.value.toInt())
    }

    override fun close() {
        try {
            deflater.finish()
            while (!deflater.finished()) pack()
            chunk("IEND", ByteArray(0), 0)
            out.flush()
        } finally { deflater.end() }
    }
}

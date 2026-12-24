package com.lokal.browser.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Big files, numbered, encrypted with a [key] that is kept in the profile's own files: so a profile with a password keeps them secret too,
 * though they don't fit into its vault. AES-CTR: any place can be read at once. A number is written only once with one key. Pure, tested in SavedTest.
 */
class SealedFolder(val folder: File, private val key: ByteArray) {
    private fun file(number: Int) = File(folder, "$number")

    private fun cipher(number: Int, block: Long) = Cipher.getInstance("AES/CTR/NoPadding").apply {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteBuffer.allocate(16).putLong(number.toLong()).putLong(block).array()))
    }

    fun write(number: Int): OutputStream {
        folder.mkdirs()
        return CipherOutputStream(file(number).outputStream().buffered(1 shl 16), cipher(number, 0))
    }

    fun open(number: Int): InputStream = Input(RandomAccessFile(file(number), "r"), number)

    /** `available` is the whole rest and `skip` jumps: the engine counts on both when it wants a part of a file. */
    private inner class Input(private val file: RandomAccessFile, private val number: Int) : InputStream() {
        private val size = file.length()
        private var at = 0L
        private var cipher = cipher(number, 0)

        override fun available() = (size - at).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        override fun skip(n: Long): Long {
            val to = (at + n).coerceIn(at, size)
            val skipped = to - at
            if (skipped == 0L) return 0
            at = to
            file.seek(to)
            cipher = cipher(number, to / 16)
            cipher.update(ByteArray((to % 16).toInt()))
            return skipped
        }

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 1) -1 else it[0].toInt() and 0xFF }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val n = file.read(b, off, len)
            if (n <= 0) return -1
            // CTR gives back exactly as much as it gets.
            cipher.update(b.copyOfRange(off, off + n)).copyInto(b, off)
            at += n
            return n
        }

        override fun close() = file.close()
    }
}

package com.lokal.browser.ext

import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Ids of extensions, as in Chrome: the first 16 bytes of the key's SHA-256, digits 0–f → letters a–p (PC ExtensionPackage.cs). */
object ExtensionId {
    fun isValid(id: String?) = id != null && id.length == 32 && id.all { it in 'a'..'p' }
    fun ofKey(key: ByteArray): String = text(MessageDigest.getInstance("SHA-256").digest(key))
    /** Null — not a key. */
    fun ofKey(base64: String?): String? = try { base64?.let { ofKey(Base64.getMimeDecoder().decode(it)) } } catch (_: IllegalArgumentException) { null }
    fun text(hash: ByteArray) = buildString(32) { for (i in 0 until 16) { append('a' + (hash[i].toInt() shr 4 and 15)); append('a' + (hash[i].toInt() and 15)) } }
}

/**
 * A package from the Chrome Web Store: CRX version 3, a header with signatures and a zip after it. Unlike the PC version all signatures are
 * checked, as Chrome itself does: that of the extension's own key (its hash is the id) and that of the store.
 */
class CrxFile private constructor(val id: String, val publicKey: String, private val file: File, private val zipAt: Long) {
    /** Only the zip: the signatures have done their work. */
    fun writeZip(to: File) {
        file.inputStream().use { input ->
            input.channel.position(zipAt)
            to.outputStream().use { out -> input.copyTo(out, 1 shl 16); out.fd.sync() }
        }
    }

    companion object {
        private const val MAX_HEADER = 1 shl 20
        /** SHA-256 of the store's key (Chromium, components/crx_file/crx_verifier.cc, `kPublisherKeyHash`). */
        private const val STORE = "61f7f2a6bfcf74cd0bc1fe2497cc9b04254c658f79f2145392867ea8366367cf"

        /** Throws [ExtensionError] if anything at all is wrong. [store] — it must be signed by the store. */
        fun check(file: File, id: String, store: Boolean = true): CrxFile = try {
            RandomAccessFile(file, "r").use { read(it, file, id, store) }
        } catch (_: EOFException) {
            throw broken()
        } catch (_: GeneralSecurityException) {
            throw ExtensionError("Подпись расширения не сошлась — оно не установлено")
        }

        private fun broken() = ExtensionError("Это не пакет расширения или он испорчен")
        private fun unsigned() = ExtensionError("Подпись расширения не сошлась — оно не установлено")

        private fun read(f: RandomAccessFile, file: File, id: String, store: Boolean): CrxFile {
            val start = ByteArray(12).also(f::readFully)
            if (String(start, 0, 4, Charsets.ISO_8859_1) != "Cr24" || int(start, 4) != 3) throw broken()
            val length = int(start, 8)
            if (length !in 1..MAX_HEADER || 12L + length >= f.length()) throw broken()
            val header = ByteArray(length).also(f::readFully)
            val proofs = ArrayList<Triple<String, ByteArray, ByteArray>>()
            var signed: ByteArray? = null
            for ((field, data) in fields(header)) when (field) {
                2, 3 -> fields(data).toMap().let { p -> proofs += Triple(if (field == 2) "RSA" else "EC", p[1] ?: throw broken(), p[2] ?: throw broken()) }
                10000 -> signed = data
            }
            val data = signed ?: throw broken()
            val crxId = fields(data).toMap()[1]?.takeIf { it.size == 16 }?.let(ExtensionId::text) ?: throw broken()
            if (crxId != id) throw ExtensionError("Пришло другое расширение — оно не установлено")
            if (proofs.isEmpty()) throw unsigned()

            val signatures = proofs.map { (kind, key, _) ->
                Signature.getInstance(if (kind == "RSA") "SHA256withRSA" else "SHA256withECDSA").apply {
                    initVerify(KeyFactory.getInstance(kind).generatePublic(X509EncodedKeySpec(key)))
                    update("CRX3 SignedData\u0000".toByteArray(Charsets.ISO_8859_1))
                    update(ByteArray(4) { (data.size shr it * 8).toByte() })
                    update(data)
                }
            }
            val part = ByteArray(1 shl 16)
            while (true) {
                val n = f.read(part)
                if (n < 0) break
                signatures.forEach { it.update(part, 0, n) }
            }
            if (!signatures.zip(proofs).all { (s, p) -> s.verify(p.third) }) throw unsigned()
            val own = proofs.firstOrNull { ExtensionId.ofKey(it.second) == id } ?: throw unsigned()
            if (store && proofs.none { hex(MessageDigest.getInstance("SHA-256").digest(it.second)) == STORE }) throw unsigned()
            return CrxFile(id, Base64.getEncoder().encodeToString(own.second), file, 12L + length)
        }

        private fun int(b: ByteArray, at: Int) = (0..3).fold(0) { v, i -> v or (b[at + i].toInt() and 255 shl i * 8) }
        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

        /** Fields of a protobuf message that carry bytes. */
        private fun fields(b: ByteArray): List<Pair<Int, ByteArray>> {
            val found = ArrayList<Pair<Int, ByteArray>>()
            var i = 0
            fun number(): Long {
                var v = 0L
                var shift = 0
                while (true) {
                    if (i >= b.size || shift > 63) throw broken()
                    val c = b[i++].toInt()
                    v = v or ((c and 127).toLong() shl shift)
                    if (c and 128 == 0) return v
                    shift += 7
                }
            }
            while (i < b.size) {
                val tag = number()
                when ((tag and 7).toInt()) {
                    0 -> number()
                    1 -> i += 8
                    5 -> i += 4
                    2 -> {
                        val n = number()
                        if (n < 0 || n > b.size - i) throw broken()
                        found += (tag shr 3).toInt() to b.copyOfRange(i, i + n.toInt())
                        i += n.toInt()
                    }
                    else -> throw broken()
                }
            }
            return found
        }

    }
}

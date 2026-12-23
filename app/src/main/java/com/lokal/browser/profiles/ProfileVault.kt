package com.lokal.browser.profiles

import com.lokal.browser.data.ProfileCrypto
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * Encryption of a profile with a password: Core/ProfileVault.cs of the PC version, the format — SYNC.md 3.4.
 * The public key lies open and can only encrypt; the private one is itself encrypted with the password, so data can be put
 * away without the password and read only with it. Pure, tested in ProfileVaultTest.
 */
object ProfileVault {
    private const val ITERATIONS = 600_000
    private const val CHUNK = 1 shl 20
    private const val TAG = 16
    /** The size of a vault says only roughly how much is in it. */
    private const val PAD = 64 * 1024
    private const val LAST = Int.MIN_VALUE
    private val MAGIC = "MBV1".toByteArray()
    private val random = SecureRandom()
    // By default Java takes SHA-1 for MGF1.
    private val OAEP = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)

    /** [privateKey] is to be wiped after use. */
    class Keys(val crypto: ProfileCrypto, val privateKey: ByteArray)

    fun create(password: String): Keys {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        val private = pair.private.encoded
        return Keys(rewrap(ProfileCrypto("", 0, "", encode(pair.public.encoded)), private, password), private)
    }

    /** Another password: the private key is encrypted anew, the data stays as it is. */
    fun rewrap(crypto: ProfileCrypto, privateKey: ByteArray, password: String): ProfileCrypto {
        val salt = bytes(16)
        val nonce = bytes(12)
        val key = derive(password, salt, ITERATIONS)
        try {
            val sealed = gcm(Cipher.ENCRYPT_MODE, key, nonce).doFinal(privateKey)
            val at = sealed.size - TAG
            // Java puts the tag last, the format wants it before the cipher.
            val wrapped = nonce + sealed.copyOfRange(at, sealed.size) + sealed.copyOfRange(0, at)
            return crypto.copy(salt = encode(salt), iterations = ITERATIONS, wrappedPrivateKey = encode(wrapped))
        } finally {
            key.fill(0)
        }
    }

    /** The private key, or null — the password is wrong. Slow on purpose: not on the main thread. */
    fun unlock(crypto: ProfileCrypto, password: String): ByteArray? {
        try {
            val wrapped = decode(crypto.wrappedPrivateKey)
            if (wrapped.size <= 12 + TAG) return null
            val key = derive(password, decode(crypto.salt), crypto.iterations)
            try {
                val cipher = gcm(Cipher.DECRYPT_MODE, key, wrapped.copyOfRange(0, 12))
                return cipher.doFinal(wrapped.copyOfRange(12 + TAG, wrapped.size) + wrapped.copyOfRange(12, 12 + TAG))
            } finally {
                key.fill(0)
            }
        } catch (_: GeneralSecurityException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null // the record itself is broken
        }
    }

    /** "MBV1" of [data]; the password isn't needed. */
    fun seal(data: ByteArray, publicKey: String): ByteArray {
        val out = ByteArrayOutputStream(data.size + 1024)
        Sealing(out, publicKey).use { it.write(data) }
        return out.toByteArray()
    }

    fun open(sealed: ByteArray, privateKey: ByteArray): ByteArray = Opening(ByteArrayInputStream(sealed), privateKey).use { it.readBytes() }

    /** All files of a profile as one: the same simple archive as on the PC. */
    fun pack(files: Map<String, ByteArray>, publicKey: String): ByteArray {
        val out = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.BEST_SPEED, true)
        DeflaterOutputStream(Sealing(out, publicKey), deflater, 64 * 1024).use { archive ->
            for ((path, data) in files) {
                val name = path.toByteArray()
                archive.write(ByteBuffer.allocate(1 + 2 + name.size + 8).order(ByteOrder.LITTLE_ENDIAN).put(1).putShort(name.size.toShort()).put(name).putLong(data.size.toLong()).array())
                archive.write(data)
            }
            archive.write(0)
        }
        deflater.end()
        out.write(bytes((PAD - out.size() % PAD) % PAD))
        return out.toByteArray()
    }

    fun unpack(vault: ByteArray, privateKey: ByteArray): Map<String, ByteArray> {
        val inflater = Inflater(true)
        try {
            val archive = DataInputStream(InflaterInputStream(Opening(ByteArrayInputStream(vault), privateKey), inflater, 64 * 1024))
            val files = LinkedHashMap<String, ByteArray>()
            while (archive.readUnsignedByte() != 0) {
                val name = ByteArray(little(archive, 2).short.toInt() and 0xFFFF).also(archive::readFully)
                val size = little(archive, 8).long
                if (size !in 0..Int.MAX_VALUE) throw IOException("Broken vault")
                files[String(name)] = ByteArray(size.toInt()).also(archive::readFully)
            }
            return files
        } catch (e: ZipException) {
            throw IOException("Broken vault", e)
        } finally {
            inflater.end()
        }
    }

    private fun little(from: InputStream, size: Int): ByteBuffer {
        val b = ByteArray(size)
        DataInputStream(from).readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    }

    internal fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    internal fun gcm(mode: Int, key: ByteArray, nonce: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, nonce)) }

    private fun nonce(prefix: ByteArray, block: Long): ByteArray =
        ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).put(prefix).putLong(block).array()

    private fun bytes(count: Int) = ByteArray(count).also(random::nextBytes)
    private fun encode(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun decode(s: String): ByteArray = Base64.getDecoder().decode(s)

    /** Closing writes the last block; without it the file counts as cut off. */
    private class Sealing(private val out: OutputStream, publicKey: String) : OutputStream() {
        private val key = bytes(32)
        private val prefix = bytes(4)
        private val buffer = ByteArray(CHUNK)
        private var count = 0
        private var block = 0L
        private var closed = false

        init {
            val rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
            rsa.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decode(publicKey))), OAEP)
            val wrapped = rsa.doFinal(key + prefix)
            out.write(MAGIC)
            out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(wrapped.size.toShort()).array())
            out.write(wrapped)
        }

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            while (from < off + len) {
                val n = minOf(off + len - from, CHUNK - count)
                b.copyInto(buffer, count, from, from + n)
                count += n
                from += n
                if (count == CHUNK) writeBlock(last = false)
            }
        }

        private fun writeBlock(last: Boolean) {
            val cipher = gcm(Cipher.ENCRYPT_MODE, key, nonce(prefix, block++))
            cipher.updateAAD(byteArrayOf(if (last) 1 else 0))
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(if (last) count or LAST else count).array())
            out.write(cipher.doFinal(buffer, 0, count))
            buffer.fill(0)
            count = 0
        }

        override fun close() {
            if (closed) return
            closed = true
            writeBlock(last = true)
            key.fill(0)
        }
    }

    private class Opening(private val from: InputStream, privateKey: ByteArray) : InputStream() {
        private val key: ByteArray
        private val prefix: ByteArray
        private var buffer = ByteArray(0)
        private var at = 0
        private var block = 0L
        private var last = false

        init {
            val head = ByteArray(4)
            DataInputStream(from).readFully(head)
            if (!head.contentEquals(MAGIC)) throw IOException("Not a vault")
            val wrapped = ByteArray(little(from, 2).short.toInt() and 0xFFFF)
            DataInputStream(from).readFully(wrapped)
            val rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
            val secret = broken {
                rsa.init(Cipher.DECRYPT_MODE, KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privateKey)), OAEP)
                rsa.doFinal(wrapped)
            }
            if (secret.size != 36) throw IOException("Broken vault")
            key = secret.copyOfRange(0, 32)
            prefix = secret.copyOfRange(32, 36)
            secret.fill(0)
        }

        override fun read(): Int = if (fill()) buffer[at++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, buffer.size - at)
            buffer.copyInto(b, off, at, at + n)
            at += n
            return n
        }

        private fun fill(): Boolean {
            while (at == buffer.size) {
                if (last) return false
                val head = little(from, 4).int
                last = head < 0
                val size = head and Int.MAX_VALUE
                if (size > CHUNK) throw IOException("Broken vault")
                val sealed = ByteArray(size + TAG)
                DataInputStream(from).readFully(sealed)
                buffer.fill(0)
                buffer = broken {
                    val cipher = gcm(Cipher.DECRYPT_MODE, key, nonce(prefix, block++))
                    cipher.updateAAD(byteArrayOf(if (last) 1 else 0))
                    cipher.doFinal(sealed)
                }
                at = 0
            }
            return true
        }

        private fun <T> broken(action: () -> T): T = try {
            action()
        } catch (e: GeneralSecurityException) {
            throw IOException("Broken vault or another key", e)
        }

        override fun close() {
            key.fill(0)
            buffer.fill(0)
        }
    }
}

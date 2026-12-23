package com.lokal.browser.sync

import com.lokal.browser.profiles.ProfileVault
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher

/** The message is for the user. */
open class SyncException(message: String, cause: Throwable? = null) : IOException(message, cause)

class SyncPasswordException : SyncException("Пароль синхронизации не подходит к данным в облаке. Введите тот же пароль, что на другом устройстве.")

/** Encryption of files in the cloud, "MBS1": PC Core/Sync/SyncCrypto.cs, SYNC.md 3.1–3.2. The storage sees only the cipher. */
object SyncCrypto {
    private const val ITERATIONS = 600_000
    private const val NONCE = 12
    private const val TAG = 16
    private val MAGIC = "MBS1".toByteArray()
    private val HEAD = MAGIC.size + NONCE + TAG
    private val random = SecureRandom()

    /** There is no file with the salt: it comes from the bucket and the folder ([folder] — without slashes at the ends). */
    fun salt(bucket: String, folder: String): ByteArray = sha256("MyBrowser.Sync|1|$bucket|$folder".toByteArray())

    /** Slow on purpose: not on the main thread, once. */
    fun deriveKey(password: String, bucket: String, folder: String): ByteArray =
        ProfileVault.derive(Normalizer.normalize(password, Normalizer.Form.NFKC), salt(bucket, folder), ITERATIONS)

    /** [name] — the full name of the object: a file can't be passed off as another one. */
    fun seal(key: ByteArray, name: String, data: ByteArray): ByteArray {
        val packed = ByteArrayOutputStream(data.size / 3 + 64)
        GZIPOutputStream(packed).use { it.write(data) }
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        val sealed = ProfileVault.gcm(Cipher.ENCRYPT_MODE, key, nonce).run { updateAAD(name.toByteArray()); doFinal(packed.toByteArray()) }
        // Java puts the tag last, the format wants it before the cipher.
        val at = sealed.size - TAG
        val file = ByteArray(HEAD + at)
        MAGIC.copyInto(file)
        nonce.copyInto(file, MAGIC.size)
        sealed.copyInto(file, MAGIC.size + NONCE, at)
        sealed.copyInto(file, HEAD, 0, at)
        return file
    }

    fun open(key: ByteArray, name: String, file: ByteArray): ByteArray {
        if (file.size < HEAD || MAGIC.indices.any { file[it] != MAGIC[it] }) throw SyncException("Это не файл синхронизации MyBrowser: $name")
        val packed = try {
            val cipher = ProfileVault.gcm(Cipher.DECRYPT_MODE, key, file.copyOfRange(MAGIC.size, MAGIC.size + NONCE))
            cipher.updateAAD(name.toByteArray())
            cipher.doFinal(file.copyOfRange(HEAD, file.size) + file.copyOfRange(MAGIC.size + NONCE, HEAD))
        } catch (_: GeneralSecurityException) {
            throw SyncPasswordException()
        }
        return GZIPInputStream(packed.inputStream()).use { it.readBytes() }
    }

    /** The same for the same content: versions of files, names of pictures. */
    fun hash(data: ByteArray): String = hex(sha256(data)).take(40)

    /**
     * The id of a history record made before records had ids, so that it is the same on all devices. This phone has never had such
     * records; .NET counts time from the year 1 in tenths of a microsecond.
     */
    fun legacyHistoryId(url: String, time: Instant): String {
        val ticks = (time.epochSecond + 62_135_596_800) * 10_000_000 + time.nano / 100
        return hex(sha256("$url|$ticks".toByteArray())).take(16)
    }

    internal fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    internal fun hex(b: ByteArray): String {
        val digits = "0123456789abcdef"
        return buildString(b.size * 2) { for (x in b) append(digits[x.toInt() shr 4 and 15]).append(digits[x.toInt() and 15]) }
    }
}

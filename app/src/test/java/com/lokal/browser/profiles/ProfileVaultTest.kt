package com.lokal.browser.profiles

import com.lokal.browser.data.ProfileCrypto
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

class ProfileVaultTest {
    /** A copy of ../MyBrowserWindows/docs/sync-vectors.json. */
    private val vectors = JSONObject(javaClass.getResource("/sync-vectors.json")!!.readText())

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun passwordProfile() {
        val v = vectors.getJSONObject("passwordProfile")
        val crypto = ProfileCrypto.fromJson(v.getJSONObject("crypto"))
        assertNull(ProfileVault.unlock(crypto, v.getString("password") + " "))
        val key = ProfileVault.unlock(crypto, v.getString("password"))!!
        assertEquals(v.getString("privateKeyPkcs8Sha256Hex"), hex(MessageDigest.getInstance("SHA-256").digest(key)))

        // The outer layer, "MBS1", belongs to the sync (stage 9): here only to get to ours.
        val file = Base64.getDecoder().decode(v.getString("base64"))
        val common = vectors.getJSONObject("deriveKey").getString("keyHex").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val gcm = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(common, "AES"), GCMParameterSpec(128, file.copyOfRange(4, 16)))
            updateAAD(v.getString("name").toByteArray())
        }
        val content = GZIPInputStream(gcm.doFinal(file.copyOfRange(32, file.size) + file.copyOfRange(16, 32)).inputStream()).readBytes()
        assertEquals(1, content[0].toInt())
        assertEquals(v.getString("plainUtf8"), String(ProfileVault.open(content.copyOfRange(1, content.size), key)))
    }

    @Test fun passwords() {
        val made = ProfileVault.create("пароль 1")
        assertArrayEquals(made.privateKey, ProfileVault.unlock(made.crypto, "пароль 1"))
        assertNull(ProfileVault.unlock(made.crypto, "Пароль 1"))
        assertNull(ProfileVault.unlock(made.crypto, ""))

        val changed = ProfileVault.rewrap(made.crypto, made.privateKey, "другой")
        assertEquals(made.crypto.publicKey, changed.publicKey)
        assertNull(ProfileVault.unlock(changed, "пароль 1"))
        assertArrayEquals(made.privateKey, ProfileVault.unlock(changed, "другой"))

        for (broken in listOf(ProfileCrypto("", 0, "", ""), made.crypto.copy(wrappedPrivateKey = "!!"), made.crypto.copy(iterations = 0), made.crypto.copy(salt = "")))
            assertNull(ProfileVault.unlock(broken, "пароль 1"))
    }

    @Test fun blocks() {
        val mb = 1 shl 20
        for (size in listOf(0, 1, mb - 1, mb, mb + 1, 2 * mb + 5)) {
            val data = Random(size).nextBytes(size)
            val sealed = ProfileVault.seal(data, KEYS.crypto.publicKey)
            // Magic, the length and the wrapped key, then the length and the tag of every block; the last one is always there.
            assertEquals(4 + 2 + 384 + size + (size / mb + 1) * 20, sealed.size)
            assertArrayEquals(data, ProfileVault.open(sealed, KEYS.privateKey))
        }
    }

    @Test fun damageIsNoticed() {
        val sealed = ProfileVault.seal(Random(1).nextBytes((1 shl 20) + 100), KEYS.crypto.publicKey)
        val second = 390 + 4 + (1 shl 20) + 16
        for (bad in listOf(sealed.copyOf(second), sealed.copyOf(sealed.size - 1), sealed.copyOf(100), ByteArray(0), "MBV2".toByteArray() + sealed.drop(4), sealed.copyOf().also { it[500]++ }, sealed.copyOf().also { it[10]++ }))
            assertThrows(IOException::class.java) { ProfileVault.open(bad, KEYS.privateKey) }
        // The first block passed off as the last.
        assertThrows(IOException::class.java) { ProfileVault.open(sealed.copyOf(second).also { it[393] = (it[393].toInt() or 0x80).toByte() }, KEYS.privateKey) }
        assertThrows(IOException::class.java) { ProfileVault.open(sealed, ProfileVault.create("x").privateKey) }
    }

    @Test fun archive() {
        val files = mapOf("tabs.json" to "{}".toByteArray(), "tab-icons/пример.рф.png" to ByteArray(0), "tab-shots/a" to Random(3).nextBytes(3_000_000))
        val vault = ProfileVault.pack(files, KEYS.crypto.publicKey)
        assertEquals(0, vault.size % (64 * 1024))
        val back = ProfileVault.unpack(vault, KEYS.privateKey)
        assertEquals(files.keys, back.keys)
        for ((path, data) in files) assertArrayEquals(data, back[path])
        assertEquals(emptyMap<String, ByteArray>(), ProfileVault.unpack(ProfileVault.pack(emptyMap(), KEYS.crypto.publicKey), KEYS.privateKey))
        assertFalse(String(vault, Charsets.ISO_8859_1).contains("tabs.json"))
        assertNotNull(back["tabs.json"])
    }

    companion object {
        /** Making them takes a while. */
        val KEYS by lazy { ProfileVault.create("1234") }
    }
}

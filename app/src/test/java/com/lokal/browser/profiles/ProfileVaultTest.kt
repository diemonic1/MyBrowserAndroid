package com.lokal.browser.profiles

import com.lokal.browser.data.ProfileCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.random.Random

/** The PC's example of a profile with a password — sync/SyncVectorsTest. */
class ProfileVaultTest {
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

    /** Ours is only faster than the standard one. */
    @Test fun keyFromAPassword() {
        val random = Random(7)
        for (password in listOf("a", "1234", "пароль 🔑", "x".repeat(63), "x".repeat(64), "x".repeat(65), "длинный".repeat(40)))
            for ((salt, iterations) in listOf(1 to 1, 16 to 2, 16 to 1000, 51 to 3, 52 to 3, 60 to 1, 64 to 2, 119 to 5, 200 to 5)) {
                val s = random.nextBytes(salt)
                val standard = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), s, iterations, 256)).encoded
                assertArrayEquals("${password.length} $salt $iterations", standard, ProfileVault.derive(password, s, iterations))
            }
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

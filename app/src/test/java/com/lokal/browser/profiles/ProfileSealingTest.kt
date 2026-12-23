package com.lokal.browser.profiles

import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.ProfileCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ProfileSealingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val keys = ProfileVaultTest.KEYS
    private val data = mapOf("bookmarks.json" to "закладки", "history.json" to "история", "tab-icons/ya.ru.png" to "значок", "tab-shots/1" to "снимок")

    /** The phone went off: nothing after this is done, no `catch` helps. */
    private class PowerCut : Error()

    /** Breaks at the change number [at] — before it, or in the middle of a write. */
    private class Breaking(root: File, private var at: Int, private val how: () -> Throwable, private val half: Boolean) : FolderFiles(root) {
        var broke = false
        fun step(path: String? = null) {
            if (at-- != 0) return
            broke = true
            if (half && path != null) File(root, "$path.tmp").apply { parentFile!!.mkdirs() }.writeText("истор")
            throw how()
        }
        override fun write(path: String, data: ByteArray) { step(path); super.write(path, data) }
        override fun delete(path: String) { step(); super.delete(path) }
    }

    private fun folder() = tmp.newFolder().also { f -> FolderFiles(f).run { data.forEach { (p, t) -> write(p, t.toByteArray()) }; write(ProfileSealing.AVATAR, "лицо".toByteArray()) } }
    private fun open(f: File) = FolderFiles(f).run { listAll().filter { it != ProfileSealing.AVATAR && it != VaultFiles.FILE }.associateWith { String(read(it)!!) } }
    private fun sealed(f: File) = FolderFiles(f).read(VaultFiles.FILE)?.let { v -> ProfileVault.unpack(v, keys.privateKey).mapValues { String(it.value) } }

    private fun assertWhole(f: File, crypto: ProfileCrypto?) {
        if (crypto == null) { assertEquals(data, open(f)); assertNull(sealed(f)) } else { assertEquals(data, sealed(f)); assertEquals(emptyMap<String, String>(), open(f)) }
        assertEquals("лицо", String(FolderFiles(f).read(ProfileSealing.AVATAR)!!))
    }

    @Test fun thereAndBack() {
        val f = folder()
        ProfileSealing.seal(FolderFiles(f), keys) { }
        assertWhole(f, keys.crypto)
        ProfileSealing.unseal(FolderFiles(f), keys.privateKey) { }
        assertWhole(f, null)
    }

    /** Breaks off [action] at each of its steps, the commit among them, until it gets through; returns how many there were. */
    private fun atEveryStep(sealedFirst: Boolean, how: () -> Throwable, half: Boolean, recover: Boolean, action: (FolderFiles, () -> Unit) -> Unit): Int {
        for (at in 0..100) {
            val f = folder()
            if (sealedFirst) ProfileSealing.seal(FolderFiles(f), keys) { }
            // As `profiles.json` has it.
            var crypto = if (sealedFirst) keys.crypto else null
            val files = Breaking(f, at, how, half)
            try {
                action(files) { files.step(); crypto = if (sealedFirst) null else keys.crypto }
            } catch (e: Throwable) {
                if (!files.broke) throw e
            }
            if (recover) ProfileSealing.recover(FolderFiles(f), crypto)
            assertWhole(f, crypto)
            if (!files.broke) return at
        }
        throw AssertionError("Never ends")
    }

    @Test fun powerCutWhileSealing() {
        for (half in listOf(false, true)) assertTrue(atEveryStep(false, ::PowerCut, half, true) { f, commit -> ProfileSealing.seal(f, keys, commit) } >= 6)
    }

    @Test fun powerCutWhileUnsealing() {
        for (half in listOf(false, true)) assertTrue(atEveryStep(true, ::PowerCut, half, true) { f, commit -> ProfileSealing.unseal(f, keys.privateKey, commit) } >= 6)
    }

    /** The phone is full: the app goes on, the next start puts the rest in order. */
    @Test fun errors() {
        atEveryStep(false, { IOException("full") }, false, true) { f, commit -> ProfileSealing.seal(f, keys, commit) }
        atEveryStep(true, { IOException("full") }, false, true) { f, commit -> ProfileSealing.unseal(f, keys.privateKey, commit) }
    }

    @Test fun failedCommitLeavesEverythingAsItWas() {
        val f = folder()
        assertThrows(IOException::class.java) { ProfileSealing.seal(FolderFiles(f), keys) { throw IOException("full") } }
        assertWhole(f, null)
        ProfileSealing.seal(FolderFiles(f), keys) { }
        assertThrows(IOException::class.java) { ProfileSealing.unseal(FolderFiles(f), keys.privateKey) { throw IOException("full") } }
        assertWhole(f, keys.crypto)
        // Another key opens nothing and spoils nothing.
        assertThrows(IOException::class.java) { ProfileSealing.unseal(FolderFiles(f), ProfileVault.create("x").privateKey) { } }
        assertWhole(f, keys.crypto)
    }

    @Test fun recoveryDeletesNoOnlyCopy() {
        // Keys are there, but nothing was encrypted.
        val f = folder()
        ProfileSealing.recover(FolderFiles(f), keys.crypto)
        assertWhole(f, keys.crypto)
        // A vault alone, though the list says there is no password.
        ProfileSealing.recover(FolderFiles(f), null)
        assertEquals(data, sealed(f))
        val empty = tmp.newFolder()
        ProfileSealing.recover(FolderFiles(empty), keys.crypto)
        ProfileSealing.recover(FolderFiles(empty), null)
        assertEquals(emptyList<String>(), FolderFiles(empty).listAll())
    }

    @Test fun vaultFiles() {
        val f = tmp.newFolder()
        val waiting = ArrayList<() -> Unit>()
        fun open() = VaultFiles.open(FolderFiles(f), keys.crypto.publicKey, keys.privateKey) { _, action -> waiting += action }
        val one = open()
        one.write("a/b", "1".toByteArray())
        one.write("a/b", "2".toByteArray())
        one.write("c", "3".toByteArray())
        assertEquals(listOf("a/b"), one.list("a"))
        assertEquals(1, waiting.size)
        assertEquals(emptyList<String>(), FolderFiles(f).listAll())
        waiting.single()()
        assertEquals(mapOf("a/b" to "2", "c" to "3"), sealed(f))
        one.delete("c")
        one.close()
        assertEquals(mapOf("a/b" to "2"), sealed(f))
        // Whoever still holds it writes nothing.
        one.write("late", "4".toByteArray())
        one.flush()
        assertNull(one.read("a/b"))
        assertEquals(listOf(VaultFiles.FILE), FolderFiles(f).listAll())
        assertEquals("2", String(open().read("a/b")!!))
    }

    @Test fun whatCouldNotBeWrittenIsNotLost() {
        val f = tmp.newFolder()
        // A folder in place of the temporary file: writing fails.
        val obstacle = File(f, VaultFiles.FILE + ".tmp").apply { mkdirs() }
        fun open() = VaultFiles.open(FolderFiles(f), keys.crypto.publicKey, keys.privateKey) { _, _ -> }
        open().apply { write("a", "1".toByteArray()); assertThrows(IOException::class.java) { flush() }; close() }
        assertNull(sealed(f))
        val again = open()
        assertEquals("1", String(again.read("a")!!))
        again.close()
        obstacle.delete()
        VaultFiles.retryUnsaved()
        assertEquals(mapOf("a" to "1"), sealed(f))
    }

    @Test fun closedFolderIsNotWritten() {
        val f = folder()
        val old = FolderFiles(f)
        old.close()
        ProfileSealing.seal(FolderFiles(f), keys) { }
        old.write("history.json", "поздно".toByteArray())
        old.delete(VaultFiles.FILE)
        assertWhole(f, keys.crypto)
    }
}

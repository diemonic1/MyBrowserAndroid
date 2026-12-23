package com.lokal.browser.profiles

import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.ProfileFiles
import java.io.IOException

/**
 * Files of an open profile with a password (PC Core/ProfileFiles.cs `VaultFiles`): they live in memory, on the disk there is only
 * the encrypted `data.vault`. It is written whole, not at once but [DELAY_MS] after the first change, and on [flush].
 */
class VaultFiles private constructor(
    private val disk: FolderFiles, private val publicKey: String, private val files: HashMap<String, ByteArray>,
    /** Runs an action later on another thread. */
    private val later: (Long, () -> Unit) -> Unit,
) : ProfileFiles {
    private val writing = Any()
    private var changed = false
    private var scheduled = false
    private var closed = false

    @Synchronized
    override fun read(path: String): ByteArray? = files[path]?.copyOf()

    @Synchronized
    override fun write(path: String, data: ByteArray) {
        require(FolderFiles.isSafePath(path)) { "Unsafe path" }
        if (closed) return
        files.put(path, data.copyOf())?.fill(0)
        touch()
    }

    @Synchronized
    override fun delete(path: String) {
        if (!closed) files.remove(path)?.let { it.fill(0); touch() }
    }

    @Synchronized
    override fun list(prefix: String): List<String> = files.keys.filter { prefix.isEmpty() || it.startsWith("$prefix/") }.sorted()

    private fun touch() {
        changed = true
        if (scheduled) return
        scheduled = true
        later(DELAY_MS) {
            try {
                flush()
            } catch (_: IOException) {
                // No room on the phone: tried again with the next change, on leaving the app and on closing.
            }
        }
    }

    override fun flush() = synchronized(writing) {
        val sealed = take() ?: return@synchronized
        try {
            disk.write(FILE, sealed)
            synchronized(unsaved) { unsaved.remove(disk.root.path) }
        } catch (e: IOException) {
            synchronized(this) { changed = true }
            throw e
        }
        Unit
    }

    @Synchronized
    private fun take(): ByteArray? {
        scheduled = false
        if (!changed || closed) return null
        changed = false
        return ProfileVault.pack(files, publicKey)
    }

    /** Writes what is left and wipes everything from memory. Couldn't write — the data waits, encrypted, for [retryUnsaved]. */
    override fun close() = synchronized(writing) {
        val sealed = take()
        synchronized(this) {
            closed = true
            files.values.forEach { it.fill(0) }
            files.clear()
        }
        if (sealed != null) {
            synchronized(unsaved) { unsaved[disk.root.path] = disk to sealed }
            retryUnsaved()
        }
    }

    companion object {
        const val FILE = "data.vault"
        private const val DELAY_MS = 5_000L

        /** By the folder of the profile. */
        private val unsaved = HashMap<String, Pair<FolderFiles, ByteArray>>()

        /** No vault yet — an empty profile. Throws [IOException] if it is broken or the key is another one. */
        fun open(disk: FolderFiles, publicKey: String, privateKey: ByteArray, later: (Long, () -> Unit) -> Unit): VaultFiles {
            val vault = VaultFiles(disk, publicKey, HashMap(sealed(disk)?.let { ProfileVault.unpack(it, privateKey) }.orEmpty()), later)
            // What couldn't be written last time is now this vault's to write.
            if (synchronized(unsaved) { unsaved.remove(disk.root.path) } != null) synchronized(vault) { vault.touch() }
            return vault
        }

        /** What the profile's vault is now, even if it couldn't be written. */
        fun sealed(disk: FolderFiles): ByteArray? = synchronized(unsaved) { unsaved[disk.root.path]?.second } ?: disk.read(FILE)

        fun forget(disk: FolderFiles) { synchronized(unsaved) { unsaved.remove(disk.root.path) } }

        fun retryUnsaved() = synchronized(unsaved) {
            unsaved.values.removeAll { (disk, sealed) ->
                try {
                    disk.write(FILE, sealed)
                    true
                } catch (_: IOException) {
                    false
                }
            }
            Unit
        }
    }
}

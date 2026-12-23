package com.lokal.browser.profiles

import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.ProfileCrypto
import java.io.IOException

/**
 * A profile gets a password or loses it (PC ProfilePasswords.cs). Whenever it breaks off, the data is whole: first the new copy is
 * written and checked, then `commit` records in `profiles.json` which copy counts, and only then the old one is deleted. What a
 * break leaves behind is put in order by [recover] at the next start. Pure, tested in ProfileSealingTest.
 */
object ProfileSealing {
    const val AVATAR = "avatar.png"

    /** The name and the picture of a profile are seen without the password, as on the PC. */
    private fun plain(files: FolderFiles) = files.listAll().filter { it != AVATAR && it != VaultFiles.FILE }

    /** Encrypts everything in the folder; [commit] records the keys. */
    fun seal(files: FolderFiles, keys: ProfileVault.Keys, commit: () -> Unit) {
        try {
            val data = plain(files).filterNot(FolderFiles::isTemporary).associateWith { files.read(it) ?: throw IOException("A file is gone") }
            files.write(VaultFiles.FILE, ProfileVault.pack(data, keys.crypto.publicKey))
            check(data, ProfileVault.unpack(files.read(VaultFiles.FILE) ?: throw IOException("No vault"), keys.privateKey))
            files.sync()
            commit()
        } catch (e: Exception) {
            files.delete(VaultFiles.FILE)
            throw e
        }
        files.sync()
        plain(files).forEach(files::delete)
    }

    /** Decrypts everything; [commit] records that there are no keys any more. */
    fun unseal(files: FolderFiles, privateKey: ByteArray, commit: () -> Unit) {
        try {
            val data = VaultFiles.sealed(files)?.let { ProfileVault.unpack(it, privateKey) }.orEmpty()
            for ((path, bytes) in data) files.write(path, bytes)
            check(data, data.keys.associateWith { files.read(it) ?: throw IOException("A file is gone") })
            files.sync()
            commit()
        } catch (e: Exception) {
            // Nothing open may stay beside the vault.
            plain(files).forEach(files::delete)
            throw e
        }
        VaultFiles.forget(files)
        files.sync()
        files.delete(VaultFiles.FILE)
    }

    /** At the start of the app, before the profile is opened: [crypto] says which copy counts. */
    fun recover(files: FolderFiles, crypto: ProfileCrypto?) {
        val plain = plain(files)
        val vault = files.read(VaultFiles.FILE) != null
        when {
            crypto == null -> {
                val (unfinished, whole) = plain.partition(FolderFiles::isTemporary)
                unfinished.forEach(files::delete)
                if (vault && whole.isNotEmpty()) files.delete(VaultFiles.FILE)
            }
            plain.isEmpty() -> Unit
            vault -> plain.forEach(files::delete)
            else -> {
                val data = plain.filterNot(FolderFiles::isTemporary).associateWith { files.read(it) ?: throw IOException("A file is gone") }
                if (data.isNotEmpty()) files.write(VaultFiles.FILE, ProfileVault.pack(data, crypto.publicKey))
                files.sync()
                plain.forEach(files::delete)
            }
        }
    }

    private fun check(one: Map<String, ByteArray>, other: Map<String, ByteArray>) {
        if (one.keys != other.keys || one.any { !it.value.contentEquals(other[it.key]) }) throw IOException("The copy differs")
    }
}

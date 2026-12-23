package com.lokal.browser.data

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Files of a profile (or of the whole app) behind one interface, as Core/ProfileFiles.cs in the PC version: a profile
 * with a password will keep them encrypted (stage 8) and nothing above has to know. Paths are relative, with `/`.
 */
interface ProfileFiles {
    fun read(path: String): ByteArray?
    fun write(path: String, data: ByteArray)
    fun delete(path: String)
    /** Paths of the files inside the folder [prefix] ("" — all). */
    fun list(prefix: String): List<String>
}

/** Ordinary files in the folder [root]. Writing is atomic: a crash never leaves half a file. */
class FolderFiles(val root: File) : ProfileFiles {
    override fun read(path: String): ByteArray? = file(path).takeIf { it.isFile }?.readBytes()

    override fun write(path: String, data: ByteArray) {
        val target = file(path)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + TMP)
        tmp.outputStream().use { it.write(data); it.fd.sync() }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun delete(path: String) {
        file(path).delete()
    }

    override fun list(prefix: String): List<String> {
        val dir = if (prefix.isEmpty()) root else file(prefix)
        return dir.walkTopDown().filter { it.isFile && !it.name.endsWith(TMP) }
            .map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList()
    }

    private fun file(path: String): File {
        require(isSafePath(path)) { "Unsafe path" }
        return File(root, path)
    }

    companion object {
        private const val TMP = ".tmp"

        /** Some paths come from the cloud (SYNC.md, 5.2): they must not lead out of the folder. */
        fun isSafePath(path: String): Boolean =
            path.isNotEmpty() && path.none { it == '\\' || it == ':' || it == '\u0000' } &&
                path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }
}

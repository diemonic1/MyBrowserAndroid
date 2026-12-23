package com.lokal.browser.data

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Files of a profile (or of the whole app) behind one interface, as Core/ProfileFiles.cs in the PC version: a profile
 * with a password keeps them encrypted (`profiles/VaultFiles`) and nothing above has to know. Paths are relative, with `/`.
 */
interface ProfileFiles {
    fun read(path: String): ByteArray?
    fun write(path: String, data: ByteArray)
    fun delete(path: String)
    /** Paths of the files inside the folder [prefix] ("" — all). */
    fun list(prefix: String): List<String>
    /** What is still only in memory goes to the disk. */
    fun flush() {}
    /** The profile is closed: whoever still holds the files writes nothing any more. */
    fun close() {}
}

/** Ordinary files in the folder [root]. Writing is atomic: a crash never leaves half a file. */
open class FolderFiles(val root: File) : ProfileFiles {
    override fun read(path: String): ByteArray? = file(path).takeIf { it.isFile }?.readBytes()

    private var closed = false

    @Synchronized
    override fun write(path: String, data: ByteArray) {
        if (closed) return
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

    @Synchronized
    override fun delete(path: String) {
        if (!closed) file(path).delete()
    }

    @Synchronized
    override fun close() {
        closed = true
    }

    /** Also half-written ones. */
    fun listAll(): List<String> = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList()

    /** What was created, renamed and deleted before this can't come after what follows, even if the phone loses power. */
    fun sync() {
        try {
            FileChannel.open(root.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: IOException) {
            // Not every system can do it with a folder.
        }
    }

    override fun list(prefix: String): List<String> {
        val dir = if (prefix.isEmpty()) root else file(prefix)
        return dir.walkTopDown().filter { it.isFile && !isTemporary(it.name) }
            .map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList()
    }

    private fun file(path: String): File {
        require(isSafePath(path)) { "Unsafe path" }
        return File(root, path)
    }

    companion object {
        private const val TMP = ".tmp"

        fun isTemporary(path: String) = path.endsWith(TMP)

        /** Some paths come from the cloud (SYNC.md, 5.2): they must not lead out of the folder. */
        fun isSafePath(path: String): Boolean =
            path.isNotEmpty() && path.none { it == '\\' || it == ':' || it == '\u0000' } &&
                path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }
}

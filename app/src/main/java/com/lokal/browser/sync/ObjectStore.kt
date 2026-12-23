package com.lokal.browser.sync

/** The user's storage of files: any S3 ([S3Client]); in memory — for tests and to count how much would be sent. Calls block. */
interface ObjectStore {
    /** [etag] — of the copy already read. */
    fun get(key: String, etag: String? = null): Stored
    fun put(key: String, data: ByteArray)
    /** No such file — not an error. */
    fun delete(key: String)
    /** Names of all files that begin with [prefix]. */
    fun list(prefix: String): List<String>
}

/** [data] is null if there is no such file or it hasn't changed ([notModified]). */
class Stored(val data: ByteArray?, val etag: String? = null, val notModified: Boolean = false)

class MemoryStore : ObjectStore {
    val files = LinkedHashMap<String, ByteArray>()

    override fun get(key: String, etag: String?) = Stored(files[key])
    override fun put(key: String, data: ByteArray) { files[key] = data }
    override fun delete(key: String) { files.remove(key) }
    override fun list(prefix: String): List<String> = files.keys.filter { it.startsWith(prefix) }
}

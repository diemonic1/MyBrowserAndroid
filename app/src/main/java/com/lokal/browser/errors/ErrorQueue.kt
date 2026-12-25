package com.lokal.browser.errors

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Reports waiting to be sent (Core/ErrorReports.cs): each is first put into [folder] and deleted once the server has answered,
 * so an error just before closing or without a network leaves at the next start. No more than 20 a run, the same one once.
 */
class ErrorQueue(private val folder: File, private val apiKey: String, private val endpoint: String = ENDPOINT) {
    private val seen = HashSet<String>()
    private val sending = Any()

    @Volatile
    var isOpen = false
        private set

    private val privateMark get() = File(folder, "private.txt")
    private val checkedMark get() = File(folder, "checked.txt")

    fun open() {
        if (apiKey.isEmpty()) return
        folder.mkdirs()
        isOpen = true
    }

    /** Refusal: nothing is collected any more, what wasn't sent is deleted. */
    @Synchronized
    fun close() {
        isOpen = false
        folder.deleteRecursively()
    }

    /** False — this one has already been this run, or there are too many. */
    @Synchronized
    fun add(built: ErrorEvent.Built, now: Long = System.currentTimeMillis()): Boolean {
        if (!isOpen || isPrivate || seen.size >= MAX || built.key in seen || waiting().size >= MAX) return false
        val file = File(folder, "%013d-%s".format(now, UUID.randomUUID()))
        val tmp = File(folder, file.name + ".tmp")
        tmp.writeText(ErrorEvent.payload(built.event).toString())
        seen += built.key
        return tmp.renameTo(File(folder, file.name + ".json"))
    }

    fun waiting(): List<File> = folder.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }

    /** Sends everything that waits; without a network the rest stays for later. Not on the main thread. */
    fun send() = synchronized(sending) {
        for (file in waiting()) {
            if (!isOpen) return
            val code = try {
                post(file.readBytes())
            } catch (_: IOException) {
                return
            }
            if (code == 408 || code == 429 || code >= 500) return
            file.delete()
        }
    }

    private fun post(body: ByteArray): Int {
        val c = URL(endpoint).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.doOutput = true
            // Otherwise Android adds its own, with the phone's model.
            c.setRequestProperty("User-Agent", "MyBrowser")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Bugsnag-Api-Key", apiKey)
            c.setRequestProperty("Bugsnag-Payload-Version", "5")
            c.setRequestProperty("Bugsnag-Sent-At", ErrorEvent.isoTime(System.currentTimeMillis()))
            c.outputStream.use { it.write(body) }
            return c.responseCode
        } finally {
            c.disconnect()
        }
    }

    /** Set while a profile with a password is open: a death at that time isn't reported either. */
    var isPrivate: Boolean
        get() = privateMark.exists()
        set(value) {
            if (!isOpen) return
            if (value) privateMark.writeText("") else privateMark.delete()
        }

    /** Until what time the system's list of deaths has been looked through; null — never. */
    var checkedUntil: Long?
        get() = runCatching { checkedMark.readText().toLong() }.getOrNull()
        set(value) {
            if (isOpen) checkedMark.writeText(value.toString())
        }

    companion object {
        internal const val ENDPOINT = "https://notify.bugsnag.com/"
        private const val MAX = 20
    }
}

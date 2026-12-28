package com.lokal.browser.web

import android.os.Bundle
import android.net.http.SslError
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** `WebView.saveState` as bytes for a file. WebView puts only byte arrays there; a `Parcel` may not be kept on disk. */
object PageState {
    private const val MAX = 2_000_000

    fun toBytes(bundle: Bundle): ByteArray? {
        @Suppress("DEPRECATION")
        val parts = bundle.keySet().mapNotNull { key -> (bundle.get(key) as? ByteArray)?.let { key to it } }.toMap()
        return write(parts).takeIf { parts.isNotEmpty() && it.size <= MAX }
    }

    fun toBundle(bytes: ByteArray): Bundle? =
        read(bytes)?.let { parts -> Bundle().also { b -> parts.forEach { (k, v) -> b.putByteArray(k, v) } } }

    internal fun write(parts: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run {
            writeInt(parts.size)
            for ((key, value) in parts) { writeUTF(key); writeInt(value.size); write(value) }
        }
        return out.toByteArray()
    }

    internal fun read(bytes: ByteArray): Map<String, ByteArray>? = try {
        DataInputStream(ByteArrayInputStream(bytes)).run {
            (0 until readInt()).associate {
                val key = readUTF()
                val size = readInt()
                if (size !in 0..available()) throw IOException("bad size")
                key to ByteArray(size).also(::readFully)
            }
        }
    } catch (_: IOException) {
        null
    }
}

/** Bad certificates the user agreed to, until the app is restarted or incognito is over: this very certificate on this very site. Only in memory. */
class Certificates {
    private val allowed = HashSet<String>()

    fun allow(key: String) { allowed += key }
    fun isAllowed(key: String) = key in allowed
    fun reset() = allowed.clear()

    companion object {
        fun key(error: SslError): String = hostOf(error.url) + "|" + error.certificate + "|" + error.primaryError
    }
}

/**
 * "Back" over what a site that doesn't answer leaves in the list: an entry of the attempt and one of the copy shown instead, the second
 * one with the address `data:…`. The step is to the attempt before: the site is asked again, and if it is silent, its copy opens.
 */
object BackSteps {
    /** [urls] — up to the current one. 0 — nowhere to go. */
    fun of(urls: List<String>): Int {
        val pages = ArrayList<String>()
        for (url in urls) pages += if (url.startsWith("data:")) pages.lastOrNull() ?: url else url
        val now = pages.lastIndex
        var to = now
        while (to >= 0 && pages[to] == pages[now]) to--
        if (to < 0) return 0
        while (to > 0 && pages[to - 1] == pages[to]) to--
        return to - now
    }
}

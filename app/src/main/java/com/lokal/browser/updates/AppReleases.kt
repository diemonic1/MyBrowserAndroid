package com.lokal.browser.updates

import com.lokal.browser.data.stringOrNull
import org.json.JSONArray
import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeParseException

/** A version of the app published in GitHub releases. [sha256] — hex, null if GitHub did not give it; [publishedAt] — ms. */
data class AppRelease(val version: String, val build: Int, val notes: String, val publishedAt: Long?, val page: String, val apk: String, val sha256: String?)

/**
 * Releases of this app on GitHub (docs/RELEASE.md). The clients are told apart by the tag: `android-v1.0.152` here, `windows-v2.0.196` in the
 * PC version. The last number of the version is the build, only it is compared. Not on the main thread; throws [IOException]. Tested in AppReleasesTest.
 */
object AppReleases {
    const val TAG_PREFIX = "android-v"
    const val PAGE = "https://github.com/diemonic1/MyBrowserAndroid/releases"
    private const val API = "https://api.github.com/repos/diemonic1/MyBrowserAndroid/releases?per_page=50"
    private val VERSION = Regex("\\d+\\.\\d+\\.(\\d{1,9})")

    /** Null — nothing has been published. */
    fun latest(): AppRelease? = newest(get(API))

    /** Drafts, pre-releases, releases without an APK and tags of other clients are skipped. */
    fun newest(json: String): AppRelease? = try {
        val list = JSONArray(json)
        (0 until list.length()).mapNotNull { i ->
            val o = list.getJSONObject(i)
            if (o.optBoolean("draft") || o.optBoolean("prerelease")) return@mapNotNull null
            val version = o.optString("tag_name").takeIf { it.startsWith(TAG_PREFIX, true) }?.drop(TAG_PREFIX.length) ?: return@mapNotNull null
            val build = VERSION.matchEntire(version)?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            val assets = o.optJSONArray("assets") ?: return@mapNotNull null
            val apk = (0 until assets.length()).map(assets::getJSONObject)
                .firstOrNull { it.optString("name").endsWith(".apk", true) && it.optString("browser_download_url").startsWith("https://", true) } ?: return@mapNotNull null
            AppRelease(
                version, build, o.stringOrNull("body").orEmpty().trim(), time(o.stringOrNull("published_at")), o.stringOrNull("html_url") ?: PAGE,
                apk.getString("browser_download_url"), apk.stringOrNull("digest")?.takeIf { it.startsWith("sha256:", true) }?.drop("sha256:".length),
            )
        }.maxByOrNull { it.build }
    } catch (e: JSONException) {
        throw IOException("Unexpected answer", e)
    }

    private fun time(text: String?): Long? = try { text?.let { Instant.parse(it).toEpochMilli() } } catch (_: DateTimeParseException) { null }

    fun hasSum(file: File, sha256: String): Boolean {
        val sum = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val part = ByteArray(65_536)
            while (true) {
                val n = input.read(part)
                if (n < 0) break
                sum.update(part, 0, n)
            }
        }
        return sum.digest().joinToString("") { "%02x".format(it) }.equals(sha256, true)
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "MyBrowser")
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val part = ByteArray(8192)
                while (true) {
                    val n = input.read(part)
                    if (n < 0) break
                    out.write(part, 0, n)
                    if (out.size() > 4_000_000) throw IOException("Too long an answer")
                }
            }
            return out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }
}

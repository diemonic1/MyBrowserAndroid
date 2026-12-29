package com.lokal.browser.updates

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class AppReleasesTest {
    private fun release(tag: String, asset: String = "MyBrowser.apk", draft: Boolean = false, prerelease: Boolean = false) = JSONObject()
        .put("tag_name", tag).put("draft", draft).put("prerelease", prerelease).put("body", "- One\n- Two\n").put("html_url", "https://github.com/x/$tag")
        .put("published_at", "2026-12-29T11:35:24Z")
        .put("assets", JSONArray().put(JSONObject().put("name", asset).put("digest", "sha256:ABCD").put("browser_download_url", "https://github.com/x/$asset")))

    private fun newest(vararg all: JSONObject) = AppReleases.newest(JSONArray(all.toList()).toString())

    @Test
    fun `the newest build wins whatever the order`() =
        assertEquals(200, newest(release("android-v1.0.99"), release("android-v1.0.200"), release("android-v1.0.100"))!!.build)

    @Test
    fun `releases of another client are not ours`() {
        assertNull(newest(release("windows-v9.0.999"), release("v9.0.999"), release("android-vNext")))
        assertEquals("1.0.5", newest(release("windows-v9.0.999"), release("android-v1.0.5"))!!.version)
    }

    @Test
    fun `unfinished releases are skipped`() =
        assertNull(newest(release("android-v1.0.5", draft = true), release("android-v1.0.6", prerelease = true), release("android-v1.0.7", asset = "notes.txt")))

    @Test
    fun `everything the window needs is read`() {
        val r = newest(release("android-v1.0.5"))!!
        assertEquals("- One\n- Two", r.notes)
        assertEquals("ABCD", r.sha256)
        assertEquals("https://github.com/x/MyBrowser.apk", r.apk)
        assertEquals(1798544124000L, r.publishedAt)
    }

    @Test
    fun `no releases yet`() = assertNull(newest())

    @Test(expected = IOException::class)
    fun `not an answer of GitHub`() { AppReleases.newest("<html>") }

    @Test
    fun `the sum of a file`() {
        val file = File.createTempFile("sum", null)
        try {
            file.writeText("hello")
            assertTrue(AppReleases.hasSum(file, "2CF24DBA5FB0A30E26E83B2AC5B9E29E1B161E5C1FA7425E73043362938B9824"))
            assertFalse(AppReleases.hasSum(file, "00"))
        } finally {
            file.delete()
        }
    }
}

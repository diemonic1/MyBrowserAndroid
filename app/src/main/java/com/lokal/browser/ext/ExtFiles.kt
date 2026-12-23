package com.lokal.browser.ext

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.InputStream

/** Files of extensions at their addresses `https://<id>.mb-ext.invalid/…`: such a site can't exist, and only the app answers for it. Any thread. */
object ExtFiles {
    fun isOurs(url: Uri) = url.host?.endsWith(RunningExtension.HOST) == true

    /** For the extension's own pages. */
    fun serve(ext: RunningExtension, url: Uri, nonce: String): WebResourceResponse {
        val path = url.encodedPath?.let(PackagePath::ofEncoded) ?: return missing()
        if (path == RunningExtension.BACKGROUND) return background(ext, nonce)
        return file(ext, path, own = true)
    }

    /** For a page of a site: only what the extension offers it (`web_accessible_resources`). [top] — the address of the tab. */
    fun forSite(running: Map<String, RunningExtension>, request: WebResourceRequest, top: String): WebResourceResponse {
        val ext = running[request.url.host.orEmpty().removeSuffix(RunningExtension.HOST)] ?: return refused()
        val path = request.url.encodedPath?.let(PackagePath::ofEncoded) ?: return refused()
        if (request.isForMainFrame) return refused()
        fun header(name: String) = request.requestHeaders.entries.firstOrNull { it.key.equals(name, true) }?.value
        // Of a frame the engine names its own site here; neither can be made up by a page.
        val site = header("Origin")?.takeIf { it != "null" } ?: header("Referer") ?: top
        return if (ext.manifest.isAccessible(path, site)) file(ext, path, own = false) else refused()
    }

    private fun file(ext: RunningExtension, path: String, own: Boolean): WebResourceResponse {
        val mime = ExtPackage.mime(path)
        val headers = HashMap<String, String>()
        headers["X-Content-Type-Options"] = "nosniff"
        if (own) headers["Cache-Control"] = "no-store" else headers["Access-Control-Allow-Origin"] = "*"
        if (mime == "text/html") headers["Content-Security-Policy"] = if (path in ext.manifest.sandboxed) ext.manifest.sandboxPolicy else ext.manifest.policy
        val data = try {
            if (mime == "text/css") ext.files.text(path)?.let { ByteArrayInputStream(ext.css(it).toByteArray()) } else ext.files.open(path)
        } catch (_: Exception) { null } // closed this very moment, or broken
        return if (data == null) missing() else answer(200, "OK", mime, headers, data)
    }

    private fun background(ext: RunningExtension, nonce: String): WebResourceResponse {
        val m = ext.manifest
        val scripts = m.backgroundScripts.joinToString("") { "<script src=\"/${Uri.encode(it, "/")}\"${if (m.backgroundModule) " type=\"module\"" else ""}></script>" }
        // The mark lets in what `importScripts` brings, and nothing else.
        val policy = m.policy.replace("script-src 'self'", "script-src 'self' 'nonce-$nonce'")
        return answer(200, "OK", "text/html", mapOf("Content-Security-Policy" to policy, "Cache-Control" to "no-store"), "<!doctype html><meta charset=\"utf-8\"><body>$scripts".byteInputStream())
    }

    fun missing() = answer(404, "Not Found", "text/plain", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    fun refused() = answer(403, "Forbidden", "text/plain", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun answer(code: Int, reason: String, mime: String, headers: Map<String, String>, data: InputStream) =
        WebResourceResponse(mime, if (mime.startsWith("text/") || mime == "application/json") "utf-8" else null, code, reason, headers, data)
}

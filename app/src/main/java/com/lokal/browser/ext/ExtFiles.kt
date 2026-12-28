package com.lokal.browser.ext

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.lokal.browser.l10n.L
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

    // ───────────────────────────── answers instead of the network ─────────────────────────────

    /** What a rule has chosen to give instead: a file of the extension or `data:`. */
    fun instead(ext: RunningExtension, what: String, request: WebResourceRequest): WebResourceResponse {
        val origin = request.requestHeaders.entries.firstOrNull { it.key.equals("Origin", true) }?.value
        // Whatever way the site asks, it mustn't notice that the answer isn't from there.
        val headers = if (origin == null) mapOf("Access-Control-Allow-Origin" to "*") else mapOf("Access-Control-Allow-Origin" to origin, "Access-Control-Allow-Credentials" to "true")
        if (!what.startsWith("data:")) {
            val data = try { ext.files.open(what) } catch (_: Exception) { null } ?: return blocked(request)
            return answer(200, "OK", ExtPackage.mime(what), headers, data)
        }
        val comma = what.indexOf(',')
        if (comma < 0) return blocked(request)
        val head = what.substring(5, comma)
        val body = what.substring(comma + 1)
        val data = try { if (head.endsWith(";base64")) java.util.Base64.getMimeDecoder().decode(body) else Uri.decode(body).toByteArray() } catch (_: IllegalArgumentException) { return blocked(request) }
        return answer(200, "OK", head.substringBefore(';').ifEmpty { "text/plain" }, headers, ByteArrayInputStream(data))
    }

    /** An empty frame instead of an error in it; for the rest it's as if the server had refused. */
    fun blocked(request: WebResourceRequest): WebResourceResponse {
        val isFrame = request.requestHeaders.entries.any { it.key.equals("Accept", true) && it.value.startsWith("text/html") }
        return if (isFrame) answer(200, "OK", "text/html", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0))) else refused()
    }

    /** The page itself is forbidden: the user has to know by whom. */
    fun blockedPage(ext: RunningExtension): WebResourceResponse {
        fun html(text: String) = android.text.TextUtils.htmlEncode(text)
        val title = html(L.t("extensions.blocked_page.title"))
        val text = html(L.t("extensions.blocked_page.text", "name" to ext.manifest.name))
        val page = "<!doctype html><html lang=${L.language}><meta charset=utf-8><meta name=viewport content='width=device-width'><title>$title</title><style>body{background:#111;color:#ddd;font:17px/1.5 sans-serif;" +
            "margin:30vh auto 0;padding:0 28px;max-width:480px}h1{font-size:22px;color:#fff}</style><h1>$title</h1><p>$text"
        return answer(403, "Forbidden", "text/html", mapOf("Cache-Control" to "no-store", "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'"), page.byteInputStream())
    }

    fun missing() = answer(404, "Not Found", "text/plain", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    fun refused() = answer(403, "Forbidden", "text/plain", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun answer(code: Int, reason: String, mime: String, headers: Map<String, String>, data: InputStream) =
        WebResourceResponse(mime, if (mime.startsWith("text/") || mime == "application/json") "utf-8" else null, code, reason, headers, data)
}

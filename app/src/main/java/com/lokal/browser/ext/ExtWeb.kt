package com.lokal.browser.ext

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import com.lokal.browser.data.AppData
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.sync.JsonError
import com.lokal.browser.sync.JsonText
import com.lokal.browser.web.BrowserIdentity
import com.lokal.browser.web.FileChooser
import com.lokal.browser.web.LocalNetwork
import com.lokal.browser.web.SecretWebView
import com.lokal.browser.web.isWebUrl
import java.util.UUID

/**
 * A page of an extension itself: its window, its settings, the background. A WebView of its own, where `chrome` is given only to the
 * extension's address; whatever leads elsewhere opens in a tab. Main thread.
 * [incognito] — it lies over incognito: what is typed or photographed in it may be of there. Its own data are of the profile all the same.
 */
@SuppressLint("RequiresFeature", "SetJavaScriptEnabled")
class ExtWeb(context: Context, val ext: RunningExtension, private val kind: ExtContext.Kind, path: String, val popup: Boolean = false, private val incognito: Boolean = false) {
    /** `alert`, `confirm`, `prompt` ([default] isn't null). */
    class Ask(val text: String, val canRefuse: Boolean, val default: String?, val answer: (String?) -> Unit)

    var ask by mutableStateOf<Ask?>(null)
        private set
    /** How much the page of a small window needs, dp; 0 — not known yet. */
    var height by mutableIntStateOf(0)
        private set
    var title by mutableStateOf("")
        private set

    private val nonce = UUID.randomUUID().toString().replace("-", "")
    private val contexts = HashMap<String, Own>()
    private var closed = false

    private inner class Own(private val proxy: JavaScriptReplyProxy) : ExtContext(kind) {
        override fun send(json: String) { if (!closed) proxy.postMessage(json) }
    }

    val web: WebView = SecretWebView(context).also { WebProfiles.use(it, AppData.profile.id); it.secret = incognito }

    init {
        web.setBackgroundColor(android.graphics.Color.WHITE)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(true)
            // A small window is as wide as the screen, whatever it was made for.
            useWideViewPort = !popup
            loadWithOverviewMode = !popup
        }
        BrowserIdentity.apply(web, desktop = false)
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        val origin = setOf(ext.base.trimEnd('/'))
        WebViewCompat.addWebMessageListener(web, RunningExtension.PORT, origin) { _, message, from, _, proxy ->
            if (from.toString().trimEnd('/') == ext.base.trimEnd('/')) message.data?.let { onMessage(it, proxy) }
        }
        WebViewCompat.addDocumentStartJavaScript(web, ext.bootstrap(if (kind == ExtContext.Kind.Background) "background" else "page", popup, nonce), origin)
        web.loadUrl(ext.base + path)
    }

    private fun onMessage(text: String, proxy: JavaScriptReplyProxy) {
        if (closed || ext.closed) return
        try {
            val o = JsonText.fields(text)
            val id = o["c"] ?: return
            val m = JsonText.string(o["m"]) ?: return
            val args = o["a"]?.let(JsonText::elements).orEmpty()
            val c = contexts.getOrPut(id) { Own(proxy) }
            when (m) {
                "hello" -> { c.url = JsonText.string(args.getOrNull(0)).orEmpty(); ext.router.contexts += c }
                "size" -> args.getOrNull(0)?.toIntOrNull()?.let { height = it }
                "close" -> if (kind == ExtContext.Kind.Page) Extensions.closePage(this)
                else -> ext.api.handle(c, m, o["i"]?.toIntOrNull() ?: 0, args)
            }
        } catch (_: JsonError) {
            // Nothing of ours.
        }
    }

    fun close() {
        if (closed) return
        closed = true
        contexts.values.forEach(ext.router::remove)
        contexts.clear()
        ask = null
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        // Maybe it is in a call from this very WebView.
        Extensions.main.post { web.destroy() }
    }

    private inner class Client : WebViewClient() {
        /** On the engine's thread. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val host = request.url.host.orEmpty()
            if (host == ext.id + RunningExtension.HOST) return ExtFiles.serve(ext, request.url, nonce)
            // The way into the local network is only through the permission for the very host.
            if (host.isEmpty() || !LocalNetwork.isLocalName(host) || ext.manifest.hosts.any { it.names(host) }) return null
            return ExtFiles.refused()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (url.startsWith(ext.base)) return false
            if (!request.isForMainFrame) return !isWebUrl(url)
            if (isWebUrl(url)) Extensions.openTab(ext, url)
            return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (kind == ExtContext.Kind.Background) ext.stopBackground() else Extensions.closePage(this@ExtWeb)
            close()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        /** Otherwise WebView writes it to the phone's log, with addresses of pages. DevTools still shows it. */
        override fun onConsoleMessage(message: ConsoleMessage) = true

        override fun onReceivedTitle(view: WebView, text: String?) { if (text != null && !text.contains("://") && RunningExtension.HOST !in text) title = text }

        /** `window.open` and links to a new window: where to, is seen only when it starts to load. */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, result: Message): Boolean {
            if (kind == ExtContext.Kind.Background && !isUserGesture) return false
            val probe = WebView(view.context).also { WebProfiles.use(it, AppData.profile.id) }
            var found = false
            fun go(url: String) {
                if (found || url == "about:blank") return
                found = true
                if (url.startsWith(ext.base)) Extensions.openPage(ext, url.removePrefix(ext.base)) else if (isWebUrl(url)) Extensions.openTab(ext, url)
                Extensions.main.post { probe.destroy() }
            }
            probe.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean { go(r.url.toString()); return true }
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse { r.url.toString().let { u -> Extensions.main.post { go(u) } }; return ExtFiles.refused() }
            }
            (result.obj as WebView.WebViewTransport).webView = probe
            result.sendToTarget()
            Extensions.main.postDelayed({ if (!found) { found = true; probe.destroy() } }, 5_000)
            return true
        }

        private fun ask(text: String, canRefuse: Boolean, default: String?, answer: (String?) -> Unit): Boolean {
            // Nobody sees the background, and a second question at once can't be: scripts wait for the first.
            if (kind == ExtContext.Kind.Background || ask != null) answer(null)
            else ask = Ask(text.take(5000), canRefuse, default) { ask = null; answer(it) }
            return true
        }
        override fun onJsAlert(view: WebView, address: String, text: String, result: JsResult) = ask(text, false, null) { result.confirm() }
        override fun onJsConfirm(view: WebView, address: String, text: String, result: JsResult) = ask(text, true, null) { if (it != null) result.confirm() else result.cancel() }
        override fun onJsPrompt(view: WebView, address: String, text: String, default: String?, result: JsPromptResult) =
            ask(text, true, default.orEmpty()) { if (it != null) result.confirm(it) else result.cancel() }
        override fun onJsBeforeUnload(view: WebView, address: String, text: String, result: JsResult): Boolean { result.confirm(); return true }

        override fun onShowFileChooser(view: WebView, done: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            if (kind == ExtContext.Kind.Background) done.onReceiveValue(null) else FileChooser.open(params, incognito, done::onReceiveValue)
            return true
        }

        override fun onCloseWindow(window: WebView) { if (kind == ExtContext.Kind.Page) Extensions.closePage(this@ExtWeb) }
    }
}

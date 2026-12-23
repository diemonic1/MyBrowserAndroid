package com.lokal.browser.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A tab's page that is in memory: its WebView and what the screen shows about it. Main thread only. */
class Page(context: Context, val tabId: String, val openerId: String?, private val events: Events) {
    interface Events {
        /** The address or the title changed. */
        fun onAddress(page: Page)
        /** A page to put into the history. */
        fun onVisit(page: Page)
        fun onTitle(page: Page)
        /** `window.open` and `target=_blank`: the page for the new window; null — not allowed. */
        fun onNewWindow(opener: Page): Page?
        fun onCloseWindow(page: Page)
        fun onDownload(page: Page)
        /** The site's own icon came with the page, or the page named a bigger one. */
        fun onIcon(page: Page, icon: Bitmap)
        fun onIconAddress(page: Page, address: String)
        fun onEngineGone(page: Page, crashed: Boolean)
    }

    var url by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set
    /** 0–100. */
    var progress by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<PageError?>(null)
        private set
    /** What the user asked to open, until it answers. An address opened by the page itself is shown only when it is there. */
    private var opening by mutableStateOf<String?>(null)
    private var canGoBack by mutableStateOf(false)
    var panelShown by mutableStateOf(true)
        private set
    /** The page doesn't scroll: it is made shorter so that the panel doesn't cover its bottom. */
    var shortened by mutableStateOf(false)
        private set
    /** How far the page is pulled down, dp. */
    var pull by mutableFloatStateOf(0f)
        private set
    /** Reloading after a pull: the round icon turns until the page is loaded. */
    var refreshing by mutableStateOf(false)
        private set

    val web = BrowserWebView(context)
    private val panel = PanelRules((24 * context.resources.displayMetrics.density).toInt())
    /** A restored page is not a new visit. */
    private var restoredUrl: String? = null
    private var short = 0

    /** The main page that is being asked for and hasn't answered yet; written from the engine's thread too. */
    @Volatile
    private var pending: String? = null

    /** What the address field shows. */
    val address: String get() = error?.url ?: opening ?: url
    val hasBack: Boolean get() = canGoBack || (error != null && url.isNotEmpty() && error?.url != url)
    val isBlank: Boolean get() = url.isEmpty() || url == "about:blank"

    init {
        configure()
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.onScrolled = { dy, y ->
            panel.onScroll(dy, y)
            panelShown = panel.shown
        }
        web.onPull = { dp, released ->
            pull = if (released) 0f else dp
            if (released && dp >= PULL_DP) {
                refreshing = true
                reload()
            }
        }
        web.setDownloadListener { _, _, _, _, _ -> events.onDownload(this) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            // Windows only after a tap: no pop-up advertising.
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = false
        }
        // As in Chrome: signing in through another site often needs them.
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        BrowserIdentity.apply(web)
    }

    fun load(address: String) {
        startLoading(address)
        error = null
        opening = address
        web.loadUrl(address)
    }

    /** [state] — from [saveState]; if it doesn't fit (another WebView version), the address is opened anew. */
    fun restore(state: ByteArray?, address: String, oldTitle: String) {
        title = oldTitle
        val bundle = state?.let(PageState::toBundle)
        if (bundle != null && web.restoreState(bundle) != null) {
            restoredUrl = address
            url = address
            canGoBack = web.canGoBack()
            loading = true
        } else {
            restoredUrl = address
            load(address)
        }
    }

    /** In place of a page that crashed: nothing is loaded until the user asks. */
    fun showCrash(address: String, oldTitle: String) {
        title = oldTitle
        restoredUrl = address
        fail(PageError.crash(address))
    }

    fun saveState(): ByteArray? {
        if (isBlank) return null
        val bundle = Bundle()
        web.saveState(bundle) ?: return null
        return PageState.toBytes(bundle)
    }

    fun reload() {
        val failed = error
        showPanel()
        if (failed != null && web.url != failed.url) load(failed.url) else {
            startLoading(address)
            web.reload()
        }
    }

    fun stop() {
        web.stopLoading()
        finishLoading()
    }

    fun back() {
        if (error != null && web.url != error?.url) {
            // The page that failed never took the place of the previous one.
            stop()
            error = null
            return
        }
        if (web.canGoBack()) web.goBack()
    }

    /** The user decided to open a site with a bad certificate. Until the app is restarted. */
    fun openInsecure() {
        val failed = error ?: return
        badCertificate?.let { Certificates.allow(it) }
        load(failed.url)
    }

    private var badCertificate: String? = null

    fun showPanel() {
        panel.show()
        panelShown = true
    }

    /** Looks from time to time whether the page scrolls: it can change at any moment. */
    fun checkHeight(fullHeight: Int) {
        if (fullHeight <= 0 || error != null) return
        val must = PanelRules.mustShorten(shortened, web.contentRange, fullHeight)
        if (!must) {
            short = 0
            shortened = false
        } else if (!loading && !shortened && ++short >= 2) {
            // Twice in a row: right after loading a page may be still empty.
            shortened = true
            showPanel()
        }
    }

    private fun startLoading(address: String) {
        pending = address
        loading = true
        progress = 0
        showPanel()
    }

    private fun finishLoading() {
        loading = false
        refreshing = false
        pending = null
        opening = null
    }

    private fun fail(why: PageError) {
        error = why
        finishLoading()
        showPanel()
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            // Links to apps (intent:, tg:, tel:) are stage 5; WebView would show an error instead of the site.
            if (scheme !in OPENED) return true
            if (request.isForMainFrame) pending = request.url.toString()
            return false
        }

        /** On the engine's thread. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) pending = request.url.toString()
            return null
        }

        override fun onPageStarted(view: WebView, newUrl: String, favicon: Bitmap?) {
            loading = true
            if (error?.url != newUrl) error = null
            showPanel()
        }

        /** The new page is on the screen instead of the old one. */
        override fun onPageCommitVisible(view: WebView, newUrl: String) {
            shortened = false
            short = 0
        }

        override fun doUpdateVisitedHistory(view: WebView, newUrl: String, isReload: Boolean) {
            canGoBack = view.canGoBack()
            pending = null
            opening = null
            val changed = url != newUrl
            url = newUrl
            if (changed) title = view.title.orEmpty().takeIf { error == null && isRealTitle(it, newUrl) }.orEmpty()
            events.onAddress(this@Page)
            val restored = restoredUrl
            restoredUrl = null
            if (error == null && !isReload && restored != newUrl && isWebUrl(newUrl)) events.onVisit(this@Page)
        }

        override fun onPageFinished(view: WebView, newUrl: String) {
            canGoBack = view.canGoBack()
            finishLoading()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, why: WebResourceError) {
            if (!request.isForMainFrame || error?.kind == PageError.Kind.Certificate) return
            fail(PageError.network(request.url.toString(), why.errorCode, why.description?.toString().orEmpty()))
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, why: SslError) {
            val key = Certificates.key(why)
            if (Certificates.isAllowed(key)) return handler.proceed()
            handler.cancel()
            // A picture or a frame with a bad certificate just doesn't load; the page itself — explain.
            val main = pending?.takeIf { hostOf(it) == hostOf(why.url) } ?: return
            badCertificate = key
            fail(PageError.certificate(main, why.primaryError))
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            events.onEngineGone(this@Page, detail.didCrash())
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, percent: Int) {
            progress = percent
            if (percent >= 100) finishLoading()
        }

        override fun onReceivedTitle(view: WebView, newTitle: String?) {
            if (error != null || newTitle == null || !isRealTitle(newTitle, view.url.orEmpty())) return
            title = newTitle
            events.onAddress(this@Page)
            events.onTitle(this@Page)
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (error == null && icon != null) events.onIcon(this@Page, icon)
        }

        override fun onReceivedTouchIconUrl(view: WebView, address: String?, precomposed: Boolean) {
            if (error == null && address != null) events.onIconAddress(this@Page, address)
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, result: Message): Boolean {
            if (!isUserGesture) return false
            val page = events.onNewWindow(this@Page) ?: return false
            (result.obj as WebView.WebViewTransport).webView = page.web
            result.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) = events.onCloseWindow(this@Page)
    }

    companion object {
        /** Let go after this many dp — the page is reloaded. */
        const val PULL_DP = 90f
        private val OPENED = setOf("http", "https", "about", "blob", "data", "javascript")
    }
}

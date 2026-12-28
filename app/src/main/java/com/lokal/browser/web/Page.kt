package com.lokal.browser.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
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
import androidx.compose.ui.graphics.ImageBitmap
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.PageStore
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SavedPages
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.ext.ExtFiles
import com.lokal.browser.ext.Extensions
import com.lokal.browser.ext.PageExtensions
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.web.Question.Kind
import com.lokal.browser.web.Question.ScriptType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** A tab's page that is in memory: its WebView and what the screen shows about it. Main thread only. */
class Page(context: Context, val tabId: String, val openerId: String?, desktop: Boolean, /** Where everything it leaves goes. */ val store: PageStore, private val events: Events) {
    /** A file instead of a page. */
    class OfferedFile(val url: String, val disposition: String?, val mime: String, val size: Long?)

    /** What is under the finger; at least one of [link] and [image] is there. */
    class PressTarget(val link: String?, val text: String, val image: String?)

    /** A video (or anything else) over the whole screen. */
    class FullScreen(val view: View, private val callback: WebChromeClient.CustomViewCallback) {
        /** The video is wider than the screen is: turn it. */
        var wide by mutableStateOf(false)
        fun leave() = callback.onCustomViewHidden()
    }

    interface Events {
        /** The address or the title changed. */
        fun onAddress(page: Page)
        /** A page to put into the history. */
        fun onVisit(page: Page)
        fun onTitle(page: Page)
        /** `window.open` and `target=_blank`: the page for the new window; null — not allowed. */
        fun onNewWindow(opener: Page): Page?
        fun onCloseWindow(page: Page)
        fun onDownload(page: Page, file: OfferedFile)
        /** A long press on a link or a picture. */
        fun onPress(page: Page, target: PressTarget)
        /** There is no app for a link. */
        fun onNoApp()
        /** The icon of the page [url]; may come several times, the last is the right one. */
        fun onIcon(page: Page, url: String, icon: Bitmap)
        /** The page named a big one. */
        fun onIconAddress(page: Page, address: String)
        fun onEngineGone(page: Page, crashed: Boolean)
        fun onMessage(page: Page, text: String)
        /** The page is shown from a saved copy ([saved]) or from the internet again (null). */
        fun onCopy(page: Page, saved: SavedPage?)
        /** The site didn't answer. True — the saved copy opens instead. */
        fun onUnreachable(page: Page, address: String, noInternet: Boolean): Boolean
        fun onVideo(page: Page)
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
    /** The height of the page without the panel, pixels; the screen tells it. */
    var fullHeight = 0
    /** How far the page is pulled down, dp. */
    var pull by mutableFloatStateOf(0f)
        private set
    /** Reloading after a pull: the round icon turns until the page is loaded. */
    var refreshing by mutableStateOf(false)
        private set

    var fullScreen by mutableStateOf<FullScreen?>(null)
        private set

    val incognito: Boolean get() = store.incognito
    /** Kept: a page never moves to another one. */
    private val profile = store.profile
    val web = BrowserWebView(context).also { WebProfiles.use(it, profile) }
    private val cookies = WebProfiles.cookies(profile)
    val files = PageFiles(web)
    /** Null — none of them works here: in incognito they need the user's permission (stage 15). */
    val extensions: PageExtensions? = if (incognito) null else PageExtensions(web, tabId).also(Extensions::addPage)
    private var closed = false
    val translation = PageTranslation(web) { events.onMessage(this, it) }
    val saver = PageSaver(web, cookies, object : PageSaver.Events {
        override val url get() = this@Page.url
        override val title get() = this@Page.title
        override val from get() = askedAs
        override fun onMessage(text: String) = events.onMessage(this@Page, text)
    })
    val video = PageVideo(web) { events.onVideo(this) }
    /** The saved page this tab was opened with; its files answer for their addresses until another address is asked for. */
    @Volatile
    private var copy: SavedCopy? = null
    var isCopy by mutableStateOf(false)
        private set
    private val scope = MainScope()

    /** The site doesn't answer, and the page is shown as it was [at] (null — from the engine's cache, nobody knows when). */
    class Offline(val at: Long?, val noInternet: Boolean)
    var offline by mutableStateOf<Offline?>(null)
        private set
    /** Between the site's silence and what is shown instead: the engine's own page of the error is covered. */
    var recovering by mutableStateOf(false)
        private set
    private var recoveryLoads = false
    /** The engine has put its page of the error; what is asked for before that may be lost. */
    private var errorCame = CompletableDeferred<Unit>()
    /** Already looked for in the engine's cache. */
    private var triedCache: String? = null
    /** Nothing but the cache is asked until this page is there. */
    private var onlyCache = false
    /** What this tab came back with, and for which address: a kept copy has no "back" list of its own. */
    private var restored: Pair<String, ByteArray>? = null
    /** The page changed its address without loading anything. */
    private var moved = false
    private var keeping: Job? = null
    /** Copies were shown here instead of pages: each has left two entries in the "back" list. */
    private var hadStandIn = false
    /** The address the site sent us from to [url]; empty — it didn't. */
    private val askedAs get() = web.originalUrl.orEmpty().takeIf { !moved && isWebUrl(it) && !SavedPages.isSame(it, url) }.orEmpty()
    private val desktopView = DesktopView(web)
    /** The "version for PC" was asked for. */
    var desktop by mutableStateOf(desktop)
        private set
    /** A picture of the whole page is being taken: the page is stretched and scrolls by itself, [cover] is seen instead of it. */
    var shooting = false
    var cover by mutableStateOf<ImageBitmap?>(null)
    /** A picture on its way to a search engine; null — its results are here, or it was never there. */
    private var photo: PhotoSearch? = null
    private val panelWay = (24 * context.resources.displayMetrics.density).toInt()
    private val panel = PanelRules(panelWay)
    /** A restored page is not a new visit. */
    private var restoredUrl: String? = null
    private var tooShort = 0
    /** Until then the page scrolls by itself (Yandex Video hides its banner so), the panel has nothing to do with that. */
    private var touched = false
    /** While the panel moves, the page changes its height and may scroll by itself. */
    private var panelMovesTill = 0L

    /** The main page that is being asked for and hasn't answered yet; written from the engine's thread too. */
    @Volatile
    private var pending: String? = null
    /** [url] for the engine's thread. */
    @Volatile
    private var shownUrl = ""

    /** What the address field shows. */
    val address: String get() = error?.url ?: opening ?: url
    val hasBack: Boolean get() = canGoBack || (error != null && url.isNotEmpty() && error?.url != url)
    val isBlank: Boolean get() = url.isEmpty() || url == "about:blank"

    init {
        configure()
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.onScrolled = { dy, y ->
            // While a picture is on its way, the page scrolls by itself.
            if (photo == null && !shooting && (y <= 0 || SystemClock.uptimeMillis() >= panelMovesTill)) {
                val content = web.contentRange
                panel.onScroll(dy, y, y + web.height >= content, !touched || PanelRules.mustStay(content, fullHeight, panelWay))
                if (panelShown != panel.shown) panelMovesTill = SystemClock.uptimeMillis() + PANEL_MOVES_MS
                panelShown = panel.shown
            }
        }
        web.onPull = { dp, released ->
            pull = if (released) 0f else dp
            if (released && dp >= PULL_DP) {
                refreshing = true
                reload()
            }
        }
        web.setDownloadListener { address, _, disposition, mime, size ->
            // No page comes for this address.
            finishLoading()
            events.onDownload(this, OfferedFile(address, disposition, mime.orEmpty(), size.takeIf { it > 0 }))
        }
        web.onTouched = { offersRefused = false; touched = true }
        web.setOnLongClickListener { onLongPress() }
        web.setFindListener { at, total, done -> if (done && finding != null) found = Found(if (total == 0) 0 else at + 1, total) }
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
        cookies.setAcceptThirdPartyCookies(web, true)
        web.secret = incognito
        desktopView.set(desktop)
    }

    /** Opens the site again, as for a computer or as for a phone. */
    fun switchDesktop(on: Boolean) {
        desktop = on
        desktopView.set(on)
        // Asked as a phone, the site could have sent us to its version for phones: ask from the beginning.
        val first = web.originalUrl
        when {
            error != null -> reload()
            on && isWebUrl(first) && hostOf(first!!) != hostOf(url) -> load(first)
            // Not a reload: it would bring back the zoom of the other version. Except where loading would only move to `#place`.
            '#' in url -> reload()
            else -> load(url)
        }
    }

    /** What is being looked for on the page; null — nothing. */
    var finding by mutableStateOf<String?>(null)
        private set
    var found by mutableStateOf<Found?>(null)
        private set

    /** The match shown, from 1, and how many there are. */
    class Found(val at: Int, val total: Int)

    fun find(text: String) {
        finding = text
        if (text.isEmpty()) {
            found = null
            web.clearMatches()
        } else web.findAllAsync(text)
    }

    fun findNext(forward: Boolean) { if ((found?.total ?: 0) > 0) web.findNext(forward) }

    fun closeFind() {
        if (finding == null) return
        finding = null
        found = null
        web.clearMatches()
    }

    fun searchPhoto(search: PhotoSearch) {
        startLoading(search.start)
        error = null
        opening = search.start
        photo = search
        if (search.engine == SearchEngine.Google) web.loadDataWithBaseURL(PhotoSearch.GOOGLE, search.googlePage(System.currentTimeMillis()), "text/html", "utf-8", null)
        else {
            web.loadUrl(PhotoSearch.YANDEX)
            web.postDelayed({ giveToYandex(search, 0, 0) }, YANDEX_STEP_MS)
        }
    }

    /** The page of Yandex draws itself for a while, and may ask first whether we are a robot. [given] — steps since it first got the picture. */
    private fun giveToYandex(search: PhotoSearch, step: Int, given: Int) {
        if (photo !== search) return
        if (step * YANDEX_STEP_MS > (if ("captcha" in url) 300_000 else 60_000)) {
            photo = null
            finishLoading()
            return events.onMessage(this, L.t("photo_search.yandex_refused"))
        }
        fun next(given: Int) { web.postDelayed({ giveToYandex(search, step + 1, given) }, YANDEX_STEP_MS) }
        if (given % YANDEX_PATIENCE != 0) return next(given + 1)
        web.evaluateJavascript(PhotoSearch.YANDEX_READY) { ready ->
            if (photo !== search) return@evaluateJavascript
            if (ready != "true" || !url.startsWith(PhotoSearch.YANDEX)) return@evaluateJavascript next(given)
            // It is there, but its page may still be waking up. Not taken — the other way, then the first one again.
            web.postDelayed({
                if (photo === search) web.evaluateJavascript(search.yandexScript(paste = given / YANDEX_PATIENCE % 2 == 0), null)
            }, 600)
            next(given + 1)
        }
    }

    /** The results have opened: "Back" must not send the picture again. */
    private fun photoFound(newUrl: String) {
        val search = photo ?: return
        val there = if (search.engine == SearchEngine.Yandex) PhotoSearch.isYandexResult(newUrl) else isWebUrl(newUrl) && newUrl != PhotoSearch.GOOGLE
        if (!there) return
        photo = null
        web.clearHistory()
    }

    fun load(given: String) {
        reading = null
        goOnline()
        setCopy(null)
        val address = Detours.past(given) ?: given
        photo = null
        startLoading(address)
        error = null
        opening = address
        whenReady { if (opening == address) web.loadUrl(address) }
    }

    /** The saved page being read from the disk; another address asked for meanwhile wins. */
    private var reading: SavedPage? = null

    private fun setCopy(new: SavedCopy?) {
        val old = copy
        if (old === new) return
        copy = new
        isCopy = new != null
        old?.let(SavedCopy.shown::remove)
        new?.let(SavedCopy.shown::add)
        // A copy kept by itself is only for now: next time the tab asks the site again.
        events.onCopy(this, new?.page.takeIf { offline == null })
    }

    private fun goOnline() {
        offline = null
        endRecovery()
        triedCache = null
        onlyCache = false
        web.settings.cacheMode = WebSettings.LOAD_DEFAULT
    }

    private fun beginRecovery() {
        recovering = true
        recoveryLoads = false
        errorCame = CompletableDeferred()
    }

    private fun endRecovery() {
        recovering = false
        recoveryLoads = false
    }

    /** The site didn't answer and there is no copy: maybe the engine still has the page, though an old one. */
    private fun openFromCache(address: String, noInternet: Boolean) {
        beginRecovery()
        startLoading(address)
        error = null
        opening = address
        triedCache = address
        scope.launch {
            withTimeoutOrNull(ERROR_COMES_MS) { errorCame.await() }
            if (triedCache != address) return@launch
            restoredUrl = address
            offline = Offline(null, noInternet)
            onlyCache = true
            web.settings.cacheMode = WebSettings.LOAD_CACHE_ONLY
            recoveryLoads = true
            web.loadUrl(address)
        }
    }

    /** Opens a saved page: all it needs is on the phone. [silent] — it is shown because the site doesn't answer; [instead] — and it was kept by itself. */
    fun openCopy(saved: SavedPage, instead: Offline? = null, silent: Boolean = instead != null) {
        goOnline()
        if (silent) beginRecovery()
        photo = null
        url = saved.url
        title = saved.title
        startLoading(saved.url)
        error = null
        opening = saved.url
        reading = saved
        val folder = if (instead != null) AppData.recentFolder(saved.id) else AppData.savedFolder(saved.id)
        scope.launch {
            val (found, html) = try {
                withContext(Dispatchers.IO) { SavedCopy.load(saved, folder).let { it to if (saved.app) null else it.html() } }
            } catch (_: IOException) {
                if (reading !== saved) return@launch
                if (instead != null) {
                    AppData.changeRecent { it.without(saved.id) }
                    reading = null
                    openFromCache(saved.url, instead.noInternet)
                } else fail(PageError(saved.url, L.t("page_error.saved_page_title"), L.t("page_error.saved_page_text")))
                return@launch
            }
            if (silent) withTimeoutOrNull(ERROR_COMES_MS) { errorCame.await() }
            whenReady {
                if (reading !== saved) return@whenReady
                reading = null
                // Opened in place of a site that didn't answer, its error could have come meanwhile.
                startLoading(saved.url)
                error = null
                opening = saved.url
                restoredUrl = saved.url
                offline = instead
                setCopy(found)
                if (instead != null) {
                    // Pictures that weren't worth asking for twice may still be there.
                    web.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                }
                if (silent) {
                    recoveryLoads = true
                    hadStandIn = true
                }
                if (html == null) web.loadUrl(saved.url)
                // Not by its address: a service worker of the site would answer with the live page.
                else web.loadDataWithBaseURL(saved.url, html, "text/html", "utf-8", saved.url)
            }
        }
    }

    /** The saved page again, but from its site. */
    fun openLive() {
        val address = url
        val same = copy?.page?.app == true && error == null
        setCopy(null)
        if (!same) return load(address)
        // Loading the same address with `#…` would only move inside the page.
        startLoading(address)
        web.reload()
    }

    /** Scripts of extensions must be there before the page; right after the profile is opened they are still being read. */
    private fun whenReady(action: () -> Unit) = if (extensions == null) action() else Extensions.whenReady { if (!closed) action() }

    /** [state] — from [saveState]; if it doesn't fit (another WebView version), the address is opened anew. */
    fun restore(state: ByteArray?, address: String, oldTitle: String) {
        title = oldTitle
        url = address
        loading = true
        whenReady { restoreNow(state, address) }
    }

    private fun restoreNow(state: ByteArray?, address: String) {
        val bundle = state?.let(PageState::toBundle)
        if (bundle != null && web.restoreState(bundle) != null) {
            restored = address to state
            restoredUrl = address
            url = address
            canGoBack = stepsBack() != 0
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

    fun isCopyOf(address: String) = copy?.page?.let { SavedPages.isSame(it.url, address) } == true

    /** A copy instead of the page is on the screen: what [saveState] gives then may be nothing at all. */
    val isStandIn: Boolean get() = isCopy && offline != null

    fun saveState(): ByteArray? {
        if (isBlank || photo != null) return null
        if (isStandIn) return restored?.takeIf { it.first == url }?.second
        val bundle = Bundle()
        web.saveState(bundle) ?: return null
        return PageState.toBytes(bundle)
    }

    fun reload() {
        val failed = error
        showPanel()
        photo?.let { return searchPhoto(it) }
        if (offline != null) return load(url)
        goOnline()
        copy?.page?.let { if (!it.app && SavedPages.isSame(it.url, url)) return openCopy(it) }
        if (failed != null && web.url != failed.url) load(failed.url) else {
            startLoading(address)
            web.reload()
        }
    }

    fun stop() {
        reading = null
        photo = null
        endRecovery()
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
        val steps = stepsBack()
        if (steps == 0) return
        if (offline != null || hadStandIn && copy != null) {
            goOnline()
            setCopy(null)
        }
        web.goBackOrForward(steps)
    }

    /** 0 — nowhere. */
    private fun stepsBack(): Int {
        if (!web.canGoBack()) return 0
        if (!hadStandIn) return -1
        val list = web.copyBackForwardList()
        return BackSteps.of((0..list.currentIndex).map { list.getItemAtIndex(it).url })
    }

    /** Some time after the page has come (or moved to another address by itself) a copy of it is kept for the time without the internet. */
    private fun keepSoon(after: Long) {
        keeping?.cancel()
        if (incognito) return
        keeping = scope.launch {
            delay(after)
            if (!AppData.settings.keepPages || error != null || copy != null || offline != null || photo != null || !isWebUrl(url) || !Browser.isShown(this@Page)) return@launch
            val last = AppData.recent.find(url)
            if (last == null || !SavedPages.isSame(last.url, url) || System.currentTimeMillis() - last.at > KEEP_AGAIN_MS) saver.keep()
            // The same page by another address.
            else askedAs.let { from -> if (from.isNotEmpty() && from != last.from) AppData.changeRecent { all -> SavedPages(all.items.map { if (it.id == last.id) it.copy(from = from) else it }) } }
        }
    }

    /** The user decided to open a site with a bad certificate. Until the app is restarted. */
    fun openInsecure() {
        val failed = error ?: return
        badCertificate?.let(store.certificates::allow)
        load(failed.url)
    }

    /** The user refused a file: this page doesn't offer others until it is touched. */
    var offersRefused = false

    /** Windows shown by the page in a row; the user can stop them until the next page. */
    private var windowClosedAt = 0L
    private var windowsMuted = false
    /** This document has already tried to open an app by itself. */
    private var askedApp = false
    /** The site the last login was given to: asked again — it was wrong. */
    private var loginGiven: String? = null

    private fun ask(kind: Kind, onAnswer: (Answer?) -> Unit) = Questions.ask(Question(this, kind, onAnswer))

    private fun askScript(address: String, text: String, type: ScriptType, default: String, onAnswer: (Answer?) -> Unit) {
        if (windowsMuted) return onAnswer(null)
        ask(Kind.Script(shortAddress(siteOf(address) ?: address).take(80), text.take(5000), type, default, canMute = SystemClock.uptimeMillis() - windowClosedAt < IN_A_ROW_MS)) { answer ->
            windowClosedAt = SystemClock.uptimeMillis()
            if (answer?.other == true) windowsMuted = true
            onAnswer(answer?.takeIf { !it.other })
        }
    }

    private fun onLongPress(): Boolean {
        val hit = web.hitTestResult
        val extra = hit.extra
        when (hit.type) {
            WebView.HitTestResult.IMAGE_TYPE -> if (extra != null) press(null, "", extra) else return false
            WebView.HitTestResult.PHONE_TYPE -> press("tel:$extra", "", null)
            WebView.HitTestResult.EMAIL_TYPE -> press("mailto:$extra", "", null)
            WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                // For a picture inside a link the hit gives only the picture.
                val image = extra.takeIf { hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE }
                web.requestFocusNodeHref(Handler(Looper.getMainLooper()) { m ->
                    val link = m.data.getString("url")?.takeUnless { it.startsWith("javascript:", true) }
                    if (link != null || image != null) press(link, m.data.getString("title").orEmpty().trim(), image ?: m.data.getString("src"))
                    true
                }.obtainMessage())
            }
            else -> return false
        }
        return true
    }

    private fun press(link: String?, text: String, image: String?) = events.onPress(this, PressTarget(link, text, image?.ifEmpty { null }))

    /** A link to another app. By itself a page may ask only once: maps and shops do it on every visit. */
    private fun openApp(address: String, byUser: Boolean, main: Boolean) {
        val link = AppLinks.parse(address)
        if (link == null || (!byUser && (!main || askedApp))) return closeIfEmpty()
        val intent = link.intent
        if (intent == null) {
            link.web?.let(web::loadUrl)
            return
        }
        if (!byUser) askedApp = true
        ask(link.kind) { answer ->
            if (answer != null && !AppLinks.open(web.context, intent)) {
                if (link.web != null) return@ask web.loadUrl(link.web)
                events.onNoApp()
            }
            closeIfEmpty()
        }
    }

    /** A window opened only for a file or another app. */
    private fun closeIfEmpty() {
        if (isBlank && openerId != null && error == null) web.post { events.onCloseWindow(this) }
    }

    fun leaveFullScreen() {
        val shown = fullScreen ?: return
        fullScreen = null
        shown.leave()
    }

    /** The WebView is about to be destroyed. */
    fun close() {
        closed = true
        extensions?.close()
        leaveFullScreen()
        Questions.drop(this)
        files.close()
        translation.close()
        saver.close()
        scope.cancel()
        copy?.let(SavedCopy.shown::remove)
    }

    /** What icons the page named when the best one came, and its width. */
    private var iconCame: Pair<String, Int>? = null

    /** The engine gives all the icons a page names, in any order: the largest is taken. Names others (Notion, a counter) — starts over. */
    private fun iconCame(icon: Bitmap) {
        val asked = url
        web.evaluateJavascript(NAMED_ICONS) { named ->
            // Another page is there already: it would get a foreign icon.
            if (closed || url != asked || iconCame?.let { it.first == named && it.second > icon.width } == true) return@evaluateJavascript
            iconCame = named to icon.width
            events.onIcon(this, asked, icon)
        }
    }

    /** A page without an icon gets one from its main domain or a logo on it, and that comes as an ordinary one (assets/site-icon.js, PC DomainIcon.cs). */
    private fun findIcon() {
        val asked = url
        val key = siteKey(asked) ?: return
        if (error != null || isCopy || offline != null) return
        scope.launch {
            val script = withContext(Dispatchers.IO) { BrowserApp.instance.assets.open("site-icon.js").use { it.readBytes() }.toString(Charsets.UTF_8).trim() }
            if (!closed && url == asked) web.evaluateJavascript("$script('${key.replace("'", "")}')", null)
        }
    }

    /** The page learns that it is on the whole screen a bit later than we do. */
    private fun findOutWide(shown: FullScreen, tries: Int = 8) {
        if (fullScreen !== shown) return
        web.evaluateJavascript(IS_WIDE) {
            if (it != "null") shown.wide = it == "true" else if (tries > 0) web.postDelayed({ findOutWide(shown, tries - 1) }, 100)
        }
    }

    private var badCertificate: String? = null

    fun showPanel() {
        panel.show()
        panelShown = true
    }

    /** Looks from time to time whether the page still scrolls: with nothing to scroll the panel couldn't be brought back. */
    fun checkHeight() {
        if (panelShown || fullHeight <= 0 || !PanelRules.mustStay(web.contentRange, fullHeight, panelWay)) tooShort = 0
        // Twice in a row: a page may be empty for a moment.
        else if (++tooShort >= 2) showPanel()
    }

    private fun startLoading(address: String) {
        pending = address
        loading = true
        progress = 0
        showPanel()
    }

    private fun finishLoading() {
        // One page has loaded, but it is only on the way to the results.
        if (photo != null && error == null) return
        loading = false
        refreshing = false
        pending = null
        opening = null
    }

    private fun fail(why: PageError) {
        error = why
        offline = null
        onlyCache = false
        endRecovery()
        web.settings.cacheMode = WebSettings.LOAD_DEFAULT
        finishLoading()
        showPanel()
    }

    /** Why the site didn't answer: the cache has only its own reasons. */
    private var unanswered: PageError? = null
    private fun failAgain() { unanswered?.let(::fail) }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            // WebView would show an error instead of the site.
            if (scheme !in OPENED) {
                openApp(request.url.toString(), request.hasGesture(), request.isForMainFrame)
                return true
            }
            if (request.isForMainFrame) {
                Detours.past(request.url.toString())?.let { load(it); return true }
                // From an old page — to the site again, not to another old one.
                if (offline != null && !onlyCache) { load(request.url.toString()); return true }
                pending = request.url.toString()
            }
            return false
        }

        /** On the engine's thread. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) pending = request.url.toString()
            copy?.answer(request)?.let { return it }
            // The files of extensions aren't there for a site they don't work on.
            if (extensions == null) return if (ExtFiles.isOurs(request.url)) ExtFiles.refused() else null
            return Extensions.intercept(request, shownUrl, pending, extensions.tab)
        }

        override fun onPageStarted(view: WebView, newUrl: String, favicon: Bitmap?) {
            loading = true
            shownUrl = newUrl
            iconCame = null
            moved = false
            if (extensions != null) Extensions.tabLoading(tabId, newUrl, true)
            if (error?.url != newUrl) error = null
            showPanel()
            touched = false
            windowsMuted = false
            askedApp = false
            Questions.drop(this@Page) { it is Kind.Access }
            closeFind()
        }

        override fun doUpdateVisitedHistory(view: WebView, newUrl: String, isReload: Boolean) {
            // The engine's page of the error: nobody sees it.
            if (recovering && !recoveryLoads) { errorCame.complete(Unit); return }
            photoFound(newUrl)
            val passing = photo != null
            canGoBack = stepsBack() != 0 && !passing
            pending = null
            // The page has changed its address by itself, nothing was loaded.
            if (newUrl.substringBefore('#') != shownUrl.substringBefore('#')) { shownUrl = newUrl; moved = true; extensions?.moved(newUrl) }
            if (!passing) opening = null
            loginGiven = null
            val changed = url != newUrl
            url = newUrl
            if (changed) title = view.title.orEmpty().takeIf { error == null && isRealTitle(it, newUrl) }.orEmpty()
            if (passing) return
            events.onAddress(this@Page)
            val restored = restoredUrl
            restoredUrl = null
            if (onlyCache && error == null) {
                onlyCache = false
                web.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
            }
            keepSoon(KEEP_SLOW_MS)
            if (error == null && !isReload && restored != newUrl && isWebUrl(newUrl)) events.onVisit(this@Page)
        }

        override fun onPageFinished(view: WebView, newUrl: String) {
            if (recovering && !recoveryLoads) return
            canGoBack = stepsBack() != 0
            finishLoading()
            if (recoveryLoads) endRecovery()
            keepSoon(KEEP_MS)
            findIcon()
            if (extensions != null) Extensions.tabLoading(tabId, newUrl, false)
            extensions?.loaded()
        }

        override fun onPageCommitVisible(view: WebView, newUrl: String) { if (recoveryLoads) endRecovery() }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, why: WebResourceError) {
            if (!request.isForMainFrame || error?.kind == PageError.Kind.Certificate) return
            // A tab restored on a counter.
            Detours.past(request.url.toString())?.let { return load(it) }
            val address = request.url.toString()
            val noInternet = "INTERNET_DISCONNECTED" in why.description?.toString().orEmpty()
            if (why.errorCode != ERROR_UNSAFE_RESOURCE) {
                if (triedCache == address) return failAgain()
                if (events.onUnreachable(this@Page, address, noInternet)) return
                if (request.method == "GET" && isWebUrl(address)) {
                    unanswered = PageError.network(address, why.errorCode, why.description?.toString().orEmpty())
                    return openFromCache(address, noInternet)
                }
            }
            fail(PageError.network(request.url.toString(), why.errorCode, why.description?.toString().orEmpty()))
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, why: SslError) {
            val key = Certificates.key(why)
            if (store.certificates.isAllowed(key)) return handler.proceed()
            handler.cancel()
            // A picture or a frame with a bad certificate just doesn't load; the page itself — explain.
            val main = pending?.takeIf { hostOf(it) == hostOf(why.url) } ?: return
            badCertificate = key
            fail(PageError.certificate(main, why.primaryError))
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
            // A picture from another site must not ask for a password over this one.
            val address = pending ?: url
            if (hostOf(address) != host.lowercase().removePrefix("www.")) return handler.cancel()
            val site = siteOf(address) ?: return handler.cancel()
            ask(Kind.Login(shortAddress(site), address.startsWith("https:", true), again = loginGiven == site)) { answer ->
                if (answer == null) handler.cancel() else {
                    loginGiven = site
                    handler.proceed(answer.text, answer.password)
                }
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            events.onEngineGone(this@Page, detail.didCrash())
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        /** Otherwise WebView writes it to the phone's log, with addresses of pages. DevTools still shows it. */
        override fun onConsoleMessage(message: ConsoleMessage) = true

        override fun onProgressChanged(view: WebView, percent: Int) {
            progress = percent
            if (percent >= 100 && !(recovering && !recoveryLoads)) finishLoading()
        }

        override fun onReceivedTitle(view: WebView, newTitle: String?) {
            if (error != null || recovering && !recoveryLoads || newTitle == null || !isRealTitle(newTitle, view.url.orEmpty())) return
            title = newTitle
            events.onAddress(this@Page)
            events.onTitle(this@Page)
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            // The engine may recycle its own.
            val copy = icon?.copy(Bitmap.Config.ARGB_8888, false)
            if (error == null && copy != null) iconCame(copy)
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

        override fun onJsAlert(view: WebView, address: String, text: String, result: JsResult): Boolean {
            askScript(address, text, ScriptType.Alert, "") { result.confirm() }
            return true
        }

        override fun onJsConfirm(view: WebView, address: String, text: String, result: JsResult): Boolean {
            askScript(address, text, ScriptType.Confirm, "") { if (it != null) result.confirm() else result.cancel() }
            return true
        }

        override fun onJsPrompt(view: WebView, address: String, text: String, default: String?, result: JsPromptResult): Boolean {
            askScript(address, text, ScriptType.Prompt, default.orEmpty()) { if (it != null) result.confirm(it.text) else result.cancel() }
            return true
        }

        override fun onJsBeforeUnload(view: WebView, address: String, text: String, result: JsResult): Boolean {
            // Not on the screen — nobody to ask, and nothing should hold the page.
            if (!Browser.isShown(this@Page)) result.confirm()
            else ask(Kind.Leave) { if (it != null) result.confirm() else { result.cancel(); finishLoading() } }
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) = SiteRequests.camera(this@Page, request)

        override fun onPermissionRequestCanceled(request: PermissionRequest) = Questions.drop(this@Page) { it is Kind.Access && SiteAccess.Location !in it.wanted }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) =
            // Not kept by the engine: the answer is ours, in the profile.
            SiteRequests.ask(this@Page, origin, setOf(SiteAccess.Location)) { callback.invoke(origin, it, false) }

        override fun onGeolocationPermissionsHidePrompt() = Questions.drop(this@Page) { it is Kind.Access && SiteAccess.Location in it.wanted }

        override fun onShowFileChooser(view: WebView, done: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            if (Browser.isShown(this@Page)) FileChooser.open(params, incognito, done::onReceiveValue) else done.onReceiveValue(null)
            return true
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            leaveFullScreen()
            if (!Browser.isShown(this@Page)) return callback.onCustomViewHidden()
            val shown = FullScreen(view, callback)
            fullScreen = shown
            findOutWide(shown)
        }

        /** Instead of WebView's own grey picture, stretched over the video. */
        override fun getDefaultVideoPoster(): Bitmap = EMPTY

        override fun onHideCustomView() { fullScreen = null }

        override fun onCloseWindow(window: WebView) = events.onCloseWindow(this@Page)
    }

    companion object {
        /** Let go after this many dp — the page is reloaded. */
        const val PULL_DP = 90f
        /** The panel's animation and a bit for the engine to catch up. */
        private const val PANEL_MOVES_MS = 500L

        /** Inside a frame of another site nothing is seen: players there are nearly always wide. */
        private const val NAMED_ICONS = "[...document.querySelectorAll('link[rel*=\"icon\" i]')].map(e=>e.href.slice(0,500)).join(' ')"
        private const val IS_WIDE = "(()=>{let e=document.fullscreenElement;while(e&&e.shadowRoot&&e.shadowRoot.fullscreenElement)e=e.shadowRoot.fullscreenElement;" +
            "if(!e)return null;if(e.tagName==='IFRAME')return true;const v=e.tagName==='VIDEO'?e:e.querySelector('video');return v?(v.videoWidth?v.videoWidth>v.videoHeight:null):false})()"
        private val EMPTY by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
        /** Pictures and texts come a bit after the page has loaded. */
        private const val KEEP_MS = 2_500L
        /** For a page that never finishes loading. */
        private const val KEEP_SLOW_MS = 8_000L
        private const val KEEP_AGAIN_MS = 5 * 60_000L
        private const val ERROR_COMES_MS = 700L
        private const val IN_A_ROW_MS = 1_500L
        private const val YANDEX_STEP_MS = 400L
        /** In steps: the picture is on its way for 6–8 seconds; after so many it is given again. */
        private const val YANDEX_PATIENCE = 50
        private val OPENED = setOf("http", "https", "about", "blob", "data", "javascript")
    }
}

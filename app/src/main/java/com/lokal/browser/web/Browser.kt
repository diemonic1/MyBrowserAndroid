package com.lokal.browser.web

import android.graphics.Bitmap
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.IncognitoSession
import com.lokal.browser.data.OpenProfile
import com.lokal.browser.data.PageStore
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SavedPages
import com.lokal.browser.data.TabState
import com.lokal.browser.downloads.DataUrl
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.downloads.FileNames
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.profiles.WebProfiles
import java.io.IOException

/**
 * Tabs and their pages. A tab is an entry of the open profile's [Tabs] or of the incognito session's ([PageStore.tabs]); its [Page] (WebView) exists only while it is needed: the
 * [maxLive] last used ones stay in memory, the others are unloaded and come back when opened. Main thread only.
 */
object Browser : Page.Events {
    private const val MAX_LIVE = 6
    private const val MAX_LIVE_ECO = 2
    private val maxLive get() = if (Eco.isOn) MAX_LIVE_ECO else MAX_LIVE

    /** In the order of use, the last used is the last. */
    private val pages = LinkedHashMap<String, Page>(16, 0.75f, true)
    /** WebView needs an activity for its lists and dialogs, but lives longer than one. */
    private val context by lazy { MutableContextWrapper(BrowserApp.instance) }
    /** The one the pages are in now. */
    val activity: Activity? get() = context.baseContext as? Activity

    /** The page of the current tab; null — no tab is open on the screen. */
    var current by mutableStateOf<Page?>(null)
        private set

    /** The current tab was closed by its page; the arguments — the tab to show instead (its opener) or null, and whether it was incognito. */
    var onClosedByPage: (String?, Boolean) -> Unit = { _, _ -> }
    var onPress: (Page.PressTarget) -> Unit = {}
    /** The video of the page on the screen has started, stopped or changed, or another page is there. */
    var onVideo: () -> Unit = {}
    /** Something to tell the user in passing. */
    var onMessage: (String) -> Unit = {}

    /** Whose tab it is; one that is nowhere counts as the profile's. */
    fun storeOf(tabId: String): PageStore = Incognito.session?.takeIf { it.has(tabId) } ?: OpenProfile

    /** Null — incognito can't begin, the user is told why. */
    private fun storeFor(incognito: Boolean): PageStore? {
        if (!incognito) return OpenProfile
        if (!WebProfiles.supported) onMessage(L.t("incognito.webview_too_old"))
        else try {
            return Incognito.begin()
        } catch (_: IOException) {
            onMessage(L.t("incognito.not_started"))
        }
        return null
    }

    /** All open tabs: the profile's, then those of incognito, each oldest first. */
    val tabs: List<TabState> get() = AppData.tabs.items + Incognito.session?.tabs?.items.orEmpty()

    /** The one last looked at. */
    val activeId: String? get() = current?.tabId ?: AppData.tabs.activeId

    private val later = Handler(Looper.getMainLooper())
    private var started = false
    private var onScreen = false

    fun attach(activity: Activity) {
        val another = context.baseContext !== activity
        context.baseContext = activity
        // The engine keeps the activity it was created in, and with another one password managers don't work in it.
        // Unless the page waits for a file chosen in another window.
        if (another && pages.isNotEmpty() && !SystemAsk.waiting) {
            openAnew()
        }
    }

    /** Two activities may live side by side for a moment; the pages belong to the newer one. */
    fun isIn(activity: Context?) = context.baseContext === activity

    /** The page of a tab, if it is in memory. */
    fun pageOf(tabId: String): Page? = pages.entries.firstOrNull { it.key == tabId }?.value

    /** The user sees this very page. */
    fun isShown(page: Page) = onScreen && current === page

    fun detach(activity: Activity) { if (context.baseContext === activity) context.baseContext = BrowserApp.instance }

    /**
     * [opener] — the tab with the link, "Back" closes the new one and returns to it. From an incognito tab — always incognito again.
     * False — nothing has opened, the user is told why.
     */
    fun openTab(url: String, opener: String? = null, incognito: Boolean = false): Boolean {
        val store = storeFor(incognito || opener != null && storeOf(opener).incognito) ?: return false
        val page = newPage(null, store)
        store.changeTabs { it.plus(TabState(page.tabId, url, "", opener = opener)) }
        makeCurrent(page)
        page.load(url)
        return true
    }

    /** In the tab where it is already open, or in a new one. */
    fun openSaved(saved: SavedPage) {
        AppData.tabs.items.firstOrNull { it.saved == saved.id && SavedPages.isSame(it.url, saved.url) }?.let { return showTab(it.id) }
        val page = newPage(null, OpenProfile)
        AppData.changeTabs { it.plus(TabState(page.tabId, saved.url, saved.title, saved = saved.id)) }
        makeCurrent(page)
        page.openCopy(saved)
    }

    private fun restore(page: Page, tab: TabState) {
        val saved = if (page.incognito) null else AppData.saved.of(tab.saved)
        if (saved != null && SavedPages.isSame(saved.url, tab.url)) page.openCopy(saved) else page.restore(page.store.tabState(tab.id), tab.url, tab.title)
    }

    override fun onCopy(page: Page, saved: SavedPage?) = page.store.changeTabs { it.saved(page.tabId, saved?.id) }

    override fun onUnreachable(page: Page, address: String, noInternet: Boolean): Boolean {
        // Copies are the profile's, and showing one would tell that the page was opened there. The engine's own cache is still asked.
        if (page.incognito || page.isCopyOf(address)) return false
        val saved = AppData.saved.find(address)
        if (saved == null) {
            val kept = AppData.recent.find(address) ?: return false
            page.openCopy(kept, Page.Offline(kept.at, noInternet))
            return true
        }
        page.openCopy(saved, silent = true)
        onMessage(page, L.t("browser.saved_copy_opened"))
        return true
    }

    override fun onVideo(page: Page) { if (current === page) onVideo() }

    /** The page whose video may go on in a small window when the user leaves the app. */
    val withVideo: Page? get() = current?.takeIf { onScreen && started && it.video.now?.going == true }

    /** The app is a small window with a video over other apps. */
    var small by mutableStateOf(false)
        private set
    private var smallPage: Page? = null

    fun shrink(on: Boolean) {
        small = on
        smallPage?.video?.setSmall(false)
        smallPage = if (on) current else null
        smallPage?.video?.setSmall(true)
    }

    /** False — nothing has opened, the user is told why. */
    fun openPhotoSearch(search: PhotoSearch, incognito: Boolean = false): Boolean {
        val store = storeFor(incognito) ?: return false
        val page = newPage(null, store)
        store.changeTabs { it.plus(TabState(page.tabId, search.start, "")) }
        makeCurrent(page)
        page.searchPhoto(search)
        return true
    }

    /** "Version for PC" of the current tab; the tab remembers it. */
    fun switchDesktop() {
        val page = current ?: return
        val on = !page.desktop
        page.store.changeTabs { it.desktop(page.tabId, on) }
        page.switchDesktop(on)
    }

    /** Cookies and storages ([data]), the [cache] of the open profile. Open pages would go on with what they remember, so they are opened anew. */
    fun clearSiteData(data: Boolean, cache: Boolean, done: () -> Unit) {
        val web = WebView(context).also { WebProfiles.use(it, AppData.profile.id) }
        SiteData.clear(web, data, cache) {
            later.post { web.destroy() }
            AppData.changeRecent { SavedPages() }
            if (data) openAnew { !it.incognito }
            done()
        }
    }

    /** The profile is about to be closed: its tabs stay in its files, no page of it goes on. Incognito goes on, but leaves the screen too. */
    fun closeAll() {
        forgetClosed()
        refuseOffers()
        current?.leaveFullScreen()
        pages.values.toList().forEach {
            Questions.drop(it)
            // A page being saved goes into the profile it was asked for in.
            if (it.incognito) { it.saver.cancel(); it.web.onPause() } else unload(it)
        }
        current = null
        WebProfiles.cookies(AppData.profile.id).flush()
    }

    /** What is kept in memory of the profile that was open. */
    fun forgetProfile() {
        Snapshots.reset()
        SiteIcons.reset()
        BookmarkIcons.reset()
        OpenProfile.certificates.reset()
    }

    private fun openAnew(which: (Page) -> Boolean = { true }) {
        val shown = current?.takeIf(which)?.tabId
        pages.values.filter(which).forEach(::unload)
        if (shown == null) return
        current = null
        showTab(shown)
    }

    /** Shows a tab, loading its page if it was unloaded. */
    fun showTab(id: String) {
        val store = storeOf(id)
        val tab = store.tabs.items.firstOrNull { it.id == id } ?: return
        store.changeTabs { it.select(id) }
        makeCurrent(pages[id] ?: newPage(null, store, id, tab.desktop).also { restore(it, tab) })
    }

    /** Tabs that can still be brought back, the last closed is the last. */
    var closed by mutableStateOf(emptyList<ClosedTab>())
        private set

    /** [index] — its place among the tabs of [store]. */
    class ClosedTab(val tab: TabState, val index: Int, val store: PageStore)

    /** Closed by the user: [undoClosing] brings it back until [forgetClosed]. */
    fun closeTab(id: String) {
        val store = storeOf(id)
        val index = store.tabs.items.indexOfFirst { it.id == id }
        if (index < 0) return
        val tab = store.tabs.items[index]
        pages[id]?.let(::saveState)
        remove(id, store)
        closed = closed + ClosedTab(tab, index, store)
    }

    fun undoClosing() {
        // Backwards: each index was right after the closings before it.
        val ids = closed.associate { it.tab.id to HistoryEntry.newId() }
        for (c in closed.asReversed()) {
            val tab = c.tab.copy(id = ids.getValue(c.tab.id))
            Snapshots.rename(c.tab.id, tab.id, c.store)
            c.store.changeTabs { it.restore(tab, c.index) }
        }
        for (store in closed.map { it.store }.distinct()) store.changeTabs { it.renamedOpeners(ids) }
        closed = emptyList()
    }

    /** For good. The last incognito tab takes everything its sites have kept with it. */
    fun forgetClosed() {
        for (c in closed) deleteFiles(c.tab.id, c.store)
        closed = emptyList()
        endIncognitoIfEmpty()
    }

    /** "Close all incognito": the user may still change their mind, as with any closed tab. */
    fun closeIncognito() = Incognito.session?.tabs?.items.orEmpty().forEach { closeTab(it.id) }

    /** At once and for good: the app is closed. */
    fun endIncognito() {
        val session = Incognito.session ?: return
        closeIncognito()
        for (c in closed) if (c.store === session) deleteFiles(c.tab.id, session)
        closed = closed.filter { it.store !== session }
        endIncognitoIfEmpty()
    }

    private fun endIncognitoIfEmpty() {
        val session = Incognito.session ?: return
        if (session.tabs.items.isEmpty() && closed.none { it.store === session }) Incognito.end()
    }

    /** Closed from another device: at once and for good. */
    fun closeAsked(id: String) {
        val shown = current?.tabId == id
        closeForGood(id)
        if (shown) onClosedByPage(null, false)
    }

    /** "Back" from a tab opened by a link: it closes for good, the tab with the link is shown. */
    fun returnToOpener() {
        val id = current?.tabId ?: return
        val opener = openerOf(id) ?: return
        closeForGood(id)
        showTab(opener)
    }

    /** The tab "Back" returns to from this one; an incognito one may have been opened from a tab of the profile. */
    fun openerOf(id: String): String? {
        val store = storeOf(id)
        store.tabs.openerOf(id)?.let { return it }
        return if (store.incognito) store.tabs.items.firstOrNull { it.id == id }?.opener?.takeIf { o -> AppData.tabs.items.any { it.id == o } } else null
    }

    private fun closeForGood(id: String) {
        val store = storeOf(id)
        remove(id, store)
        deleteFiles(id, store)
        endIncognitoIfEmpty()
    }

    private fun deleteFiles(id: String, store: PageStore) {
        Snapshots.forget(id)
        store.deleteTabFiles(id)
    }

    private fun remove(id: String, store: PageStore) {
        val page = pages.remove(id)
        if (current?.tabId == id) current = null
        store.changeTabs { it.without(id) }
        page?.let(::destroy)
        Extensions.tabClosed(id)
    }

    /** The page is seen (its screen is open). */
    fun setOnScreen(value: Boolean) {
        if (!value) {
            snapshot()
            current?.leaveFullScreen()
            current?.let { Questions.drop(it) }
        }
        onScreen = value
        updateActive()
    }

    /** Something of ours lies over the page: a menu, the address field. */
    var covered = false
        set(value) {
            if (value && !field) snapshot()
            field = value
        }

    /** The page is about to leave the screen: its picture for the tabs. */
    fun snapshot() {
        val page = current ?: return
        if (onScreen && started && !covered) (context.baseContext as? Activity)?.let { Snapshots.take(page, it) }
    }

    fun onStart() {
        started = true
        updateActive()
    }

    /** The app may be killed after this. */
    fun onStop() {
        started = false
        updateActive()
        pages.values.forEach(::saveState)
        AppData.flush()
        WebProfiles.cookies(AppData.profile.id).flush()
    }

    /** The system is short of memory: only the current page stays. */
    fun onLowMemory() {
        Snapshots.trim()
        pages.values.filter { it !== current }.forEach(::unload)
    }

    private fun newPage(opener: Page?, store: PageStore, id: String = HistoryEntry.newId(), desktop: Boolean = opener?.desktop == true): Page {
        val page = Page(context, id, opener?.tabId, desktop, store, this)
        pages[id] = page
        return page
    }

    private fun makeCurrent(page: Page) {
        val old = current
        if (old !== page) {
            snapshot()
            old?.leaveFullScreen()
            old?.let { Questions.drop(it) }
            old?.closeFind()
            old?.web?.onPause()
            old?.let(::saveState)
            current = page
            Extensions.tabShown(page.tabId, page.incognito)
        }
        pages[page.tabId] // marks as the last used
        page.showPanel()
        updateActive()
        unloadOld()
    }

    private fun unloadOld() = pages.values.toList().dropLast(maxLive).filter { it !== current }.forEach(::unload)

    /** The power saving mode was switched. */
    fun ecoChanged() {
        pages.values.forEach { it.eco.update() }
        unloadOld()
    }

    fun darkPagesChanged() = pages.values.forEach { it.eco.update() }

    private fun updateActive() {
        val web = current?.web
        if (started && onScreen) web?.onResume() else web?.onPause()
        onVideo()
    }

    private fun saveState(page: Page) {
        val state = page.saveState()
        if (state != null) page.store.saveTabState(page.tabId, state) else if (page.isStandIn) page.store.forgetTabState(page.tabId)
    }

    private fun unload(page: Page) {
        saveState(page)
        pages.remove(page.tabId)
        destroy(page)
    }

    private fun destroy(page: Page) {
        page.close()
        val web = page.web
        (web.parent as? ViewGroup)?.removeView(web)
        // Not inside a call from this very WebView; its own `post` does nothing any more, once it is off the screen.
        later.post { web.destroy() }
    }

    override fun onAddress(page: Page) {
        if (!page.isBlank) page.store.changeTabs { it.update(page.tabId, page.url, page.title) }
    }

    override fun onVisit(page: Page) = page.store.visited(page.url, page.title)

    override fun onTitle(page: Page) = page.store.titled(page.url, page.title)

    override fun onNewWindow(opener: Page): Page {
        val page = newPage(opener, opener.store)
        opener.store.changeTabs { it.plus(TabState(page.tabId, "about:blank", "", page.desktop, opener = opener.tabId)) }
        makeCurrent(page)
        return page
    }

    override fun onCloseWindow(page: Page) {
        val shown = current === page
        val opener = page.openerId?.takeIf { id -> page.store.tabs.items.any { it.id == id } }
        closeForGood(page.tabId)
        if (shown) onClosedByPage(opener, page.incognito)
    }

    override fun onDownload(page: Page, file: Page.OfferedFile) {
        // The page may have been opened only for the file by another one.
        val opener = page.openerId?.let(pages::get)
        if (!page.offersRefused && opener?.offersRefused != true) offer(listOfNotNull(page, opener), file)
        if (page.isBlank && page.openerId != null) page.web.post { onCloseWindow(page) }
    }

    /** [from] — the page and the one that opened it. */
    private fun offer(from: List<Page>, file: Page.OfferedFile) {
        val address = from.first().url.takeIf(::isWebUrl) ?: from.last().url
        val given = from.firstNotNullOfOrNull { it.files.nameOf(file.url) }
        fun offer(mime: String, size: Long?, source: Downloads.Source = Downloads.Source.Web) = Downloads.offer(
            Downloads.Offer(file.url, address, FileNames.guess(file.url, file.disposition, given, mime, Downloads::extensionOf), mime, size, source, from.first().store),
        )
        when (file.url.substringBefore(':').lowercase()) {
            "data" -> DataUrl.parse(file.url)?.let { offer(it.mime, it.bytes.size.toLong(), Downloads.Source.Bytes(it.bytes)) } ?: onMessage(L.t("downloads.not_downloaded"))
            "blob" -> findBlob(from, file.url) { blob ->
                if (blob != null) offer(blob.mime, blob.size, Downloads.Source.Page(blob))
                else onMessage(if (PageFiles.isSupported) L.t("downloads.page_deleted_file") else L.t("downloads.webview_too_old"))
            }
            else -> offer(file.mime, file.size)
        }
    }

    private fun findBlob(from: List<Page>, url: String, done: (PageFiles.Blob?) -> Unit) {
        val page = from.firstOrNull() ?: return done(null)
        page.files.find(url) { if (it != null) done(it) else findBlob(from.drop(1), url, done) }
    }

    /** The user refused the offered files. */
    fun refuseOffers() {
        pages.values.forEach { it.offersRefused = true }
        Downloads.answerOffers(false)
    }

    override fun onPress(page: Page, target: Page.PressTarget) { if (isShown(page)) onPress(target) }

    override fun onMessage(page: Page, text: String) { if (current === page) onMessage(text) }

    override fun onNoApp() = onMessage(L.t("browser.no_app_for_link"))

    override fun onIcon(page: Page, url: String, icon: Bitmap) {
        (page.store as? IncognitoSession)?.let { return it.keepIcon(page.tabId, url, IconFetch.shrink(icon).asImageBitmap()) }
        SiteIcons.fromPage(url, icon)
        BookmarkIcons.fromPage(url, icon)
    }

    /** Asked for by the app itself and not by the page, so not for incognito. */
    override fun onIconAddress(page: Page, address: String) { if (!page.incognito) SiteIcons.fromPage(page.url, address) }

    /** One engine process serves all pages, so usually all of them go, each with its own call. */
    override fun onEngineGone(page: Page, crashed: Boolean) {
        saveState(page)
        val shown = current === page
        pages.remove(page.tabId)
        if (shown) current = null
        destroy(page)
        if (!shown) return
        val tab = page.store.tabs.items.firstOrNull { it.id == page.tabId } ?: return
        val fresh = newPage(null, page.store, page.tabId, tab.desktop)
        // Killed for memory — just load again; crashed — it could crash again, so let the user decide.
        if (crashed) {
            fresh.showCrash(tab.url, tab.title)
            ErrorReports.report(IllegalStateException("Render process crashed"), kind = "RenderProcessCrash")
        } else restore(fresh, tab)
        makeCurrent(fresh)
    }
}

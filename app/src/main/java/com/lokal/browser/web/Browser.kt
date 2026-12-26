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
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.History
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SavedPages
import com.lokal.browser.data.TabState
import com.lokal.browser.downloads.DataUrl
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.downloads.FileNames
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.Extensions
import com.lokal.browser.profiles.WebProfiles

/**
 * Tabs and their pages. A tab is an entry of [AppData.tabs]; its [Page] (WebView) exists only while it is needed: the
 * [MAX_LIVE] last used ones stay in memory, the others are unloaded and come back when opened. Main thread only.
 */
object Browser : Page.Events {
    private const val MAX_LIVE = 6

    /** In the order of use, the last used is the last. */
    private val pages = LinkedHashMap<String, Page>(16, 0.75f, true)
    /** WebView needs an activity for its lists and dialogs, but lives longer than one. */
    private val context by lazy { MutableContextWrapper(BrowserApp.instance) }
    /** The one the pages are in now. */
    val activity: Activity? get() = context.baseContext as? Activity

    /** The page of the current tab; null — no tab is open on the screen. */
    var current by mutableStateOf<Page?>(null)
        private set

    /** The current tab was closed by its page; the argument — the tab to show instead (its opener) or null. */
    var onClosedByPage: (String?) -> Unit = {}
    var onPress: (Page.PressTarget) -> Unit = {}
    /** The video of the page on the screen has started, stopped or changed, or another page is there. */
    var onVideo: () -> Unit = {}
    /** Something to tell the user in passing. */
    var onMessage: (String) -> Unit = {}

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

    /** [opener] — the tab with the link, "Back" closes the new one and returns to it. */
    fun openTab(url: String, opener: String? = null) {
        val page = newPage(null)
        AppData.changeTabs { it.plus(TabState(page.tabId, url, "", opener = opener)) }
        makeCurrent(page)
        page.load(url)
    }

    /** In the tab where it is already open, or in a new one. */
    fun openSaved(saved: SavedPage) {
        AppData.tabs.items.firstOrNull { it.saved == saved.id && SavedPages.isSame(it.url, saved.url) }?.let { return showTab(it.id) }
        val page = newPage(null)
        AppData.changeTabs { it.plus(TabState(page.tabId, saved.url, saved.title, saved = saved.id)) }
        makeCurrent(page)
        page.openCopy(saved)
    }

    private fun restore(page: Page, tab: TabState) {
        val saved = AppData.saved.of(tab.saved)
        if (saved != null && SavedPages.isSame(saved.url, tab.url)) page.openCopy(saved) else page.restore(AppData.tabState(tab.id), tab.url, tab.title)
    }

    override fun onCopy(page: Page, saved: SavedPage?) = AppData.changeTabs { it.saved(page.tabId, saved?.id) }

    override fun onUnreachable(page: Page, address: String, noInternet: Boolean): Boolean {
        if (page.isCopyOf(address)) return false
        val saved = AppData.saved.find(address)
        if (saved == null) {
            val kept = AppData.recent.find(address) ?: return false
            page.openCopy(kept, Page.Offline(kept.at, noInternet))
            return true
        }
        page.openCopy(saved, silent = true)
        onMessage(page, "Сайт недоступен — открыта сохранённая страница")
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

    fun openPhotoSearch(search: PhotoSearch) {
        val page = newPage(null)
        AppData.changeTabs { it.plus(TabState(page.tabId, search.start, "")) }
        makeCurrent(page)
        page.searchPhoto(search)
    }

    /** "Version for PC" of the current tab; the tab remembers it. */
    fun switchDesktop() {
        val page = current ?: return
        val on = !page.desktop
        AppData.changeTabs { it.desktop(page.tabId, on) }
        page.switchDesktop(on)
    }

    /** Cookies and storages ([data]), the [cache]. Open pages would go on with what they remember, so they are opened anew. */
    fun clearSiteData(data: Boolean, cache: Boolean, done: () -> Unit) {
        val web = WebView(context).also { WebProfiles.use(it) }
        SiteData.clear(web, data, cache) {
            later.post { web.destroy() }
            AppData.changeRecent { SavedPages() }
            if (data) openAnew()
            done()
        }
    }

    /** The profile is about to be closed: its tabs stay in its files, no page of it goes on. */
    fun closeAll() {
        forgetClosed()
        refuseOffers()
        current?.leaveFullScreen()
        pages.values.toList().forEach { Questions.drop(it); unload(it) }
        current = null
        WebProfiles.cookies.flush()
    }

    /** What is kept in memory of the profile that was open. */
    fun forgetProfile() {
        Snapshots.reset()
        SiteIcons.reset()
        BookmarkIcons.reset()
        Certificates.reset()
    }

    private fun openAnew() {
        val shown = current?.tabId
        pages.values.toList().forEach(::unload)
        current = null
        shown?.let(::showTab)
    }

    /** Shows a tab, loading its page if it was unloaded. */
    fun showTab(id: String) {
        val tab = AppData.tabs.items.firstOrNull { it.id == id } ?: return
        AppData.changeTabs { it.select(id) }
        makeCurrent(pages[id] ?: newPage(null, id, tab.desktop).also { restore(it, tab) })
    }

    /** Tabs that can still be brought back, the last closed is the last. */
    var closed by mutableStateOf(emptyList<ClosedTab>())
        private set

    class ClosedTab(val tab: TabState, val index: Int)

    /** Closed by the user: [undoClosing] brings it back until [forgetClosed]. */
    fun closeTab(id: String) {
        val index = AppData.tabs.items.indexOfFirst { it.id == id }
        if (index < 0) return
        val tab = AppData.tabs.items[index]
        pages[id]?.let(::saveState)
        remove(id)
        closed = closed + ClosedTab(tab, index)
    }

    fun undoClosing() {
        // Backwards: each index was right after the closings before it.
        val ids = closed.associate { it.tab.id to HistoryEntry.newId() }
        for (c in closed.asReversed()) {
            val tab = c.tab.copy(id = ids.getValue(c.tab.id))
            Snapshots.rename(c.tab.id, tab.id)
            AppData.changeTabs { it.restore(tab, c.index) }
        }
        AppData.changeTabs { it.renamedOpeners(ids) }
        closed = emptyList()
    }

    fun forgetClosed() {
        for (c in closed) deleteFiles(c.tab.id)
        closed = emptyList()
    }

    /** Closed from another device: at once and for good. */
    fun closeAsked(id: String) {
        val shown = current?.tabId == id
        remove(id)
        deleteFiles(id)
        if (shown) onClosedByPage(null)
    }

    /** "Back" from a tab opened by a link: it closes for good, the tab with the link is shown. */
    fun returnToOpener() {
        val id = current?.tabId ?: return
        val opener = AppData.tabs.openerOf(id) ?: return
        remove(id)
        deleteFiles(id)
        showTab(opener)
    }

    private fun deleteFiles(id: String) {
        Snapshots.forget(id)
        AppData.deleteTabFiles(id)
    }

    private fun remove(id: String) {
        val page = pages.remove(id)
        if (current?.tabId == id) current = null
        AppData.changeTabs { it.without(id) }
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
        WebProfiles.cookies.flush()
    }

    /** The system is short of memory: only the current page stays. */
    fun onLowMemory() {
        Snapshots.trim()
        pages.values.filter { it !== current }.forEach(::unload)
    }

    private fun newPage(opener: Page?, id: String = HistoryEntry.newId(), desktop: Boolean = opener?.desktop == true): Page {
        val page = Page(context, id, opener?.tabId, desktop, this)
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
            Extensions.tabShown(page.tabId)
        }
        pages[page.tabId] // marks as the last used
        page.showPanel()
        updateActive()
        pages.values.toList().dropLast(MAX_LIVE).filter { it !== page }.forEach(::unload)
    }

    private fun updateActive() {
        val web = current?.web
        if (started && onScreen) web?.onResume() else web?.onPause()
        onVideo()
    }

    private fun saveState(page: Page) {
        val state = page.saveState()
        if (state != null) AppData.saveTabState(page.tabId, state) else if (page.isStandIn) AppData.forgetTabState(page.tabId)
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
        if (!page.isBlank) AppData.changeTabs { it.update(page.tabId, page.url, page.title) }
    }

    override fun onVisit(page: Page) = AppData.changeHistory { History.record(it, page.url, page.title, System.currentTimeMillis()) }

    override fun onTitle(page: Page) = AppData.changeHistory { History.updateTitle(it, page.url, page.title) }

    override fun onNewWindow(opener: Page): Page {
        val page = newPage(opener)
        AppData.changeTabs { it.plus(TabState(page.tabId, "about:blank", "", page.desktop, opener = opener.tabId)) }
        makeCurrent(page)
        return page
    }

    override fun onCloseWindow(page: Page) {
        val shown = current === page
        val opener = page.openerId?.takeIf { id -> AppData.tabs.items.any { it.id == id } }
        remove(page.tabId)
        deleteFiles(page.tabId)
        if (shown) onClosedByPage(opener)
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
            Downloads.Offer(file.url, address, FileNames.guess(file.url, file.disposition, given, mime, Downloads::extensionOf), mime, size, source),
        )
        when (file.url.substringBefore(':').lowercase()) {
            "data" -> DataUrl.parse(file.url)?.let { offer(it.mime, it.bytes.size.toLong(), Downloads.Source.Bytes(it.bytes)) } ?: onMessage("Не получилось скачать файл")
            "blob" -> findBlob(from, file.url) { blob ->
                if (blob != null) offer(blob.mime, blob.size, Downloads.Source.Page(blob))
                else onMessage(if (PageFiles.isSupported) "Страница уже удалила этот файл" else "Обновите Android System WebView, чтобы скачивать такие файлы")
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

    override fun onNoApp() = onMessage("На телефоне нет программы для такой ссылки")

    override fun onIcon(page: Page, url: String, icon: Bitmap) {
        SiteIcons.fromPage(url, icon)
        BookmarkIcons.fromPage(url, icon)
    }

    override fun onIconAddress(page: Page, address: String) = SiteIcons.fromPage(page.url, address)

    /** One engine process serves all pages, so usually all of them go, each with its own call. */
    override fun onEngineGone(page: Page, crashed: Boolean) {
        saveState(page)
        val shown = current === page
        pages.remove(page.tabId)
        if (shown) current = null
        destroy(page)
        if (!shown) return
        val tab = AppData.tabs.items.firstOrNull { it.id == page.tabId } ?: return
        val fresh = newPage(null, page.tabId, tab.desktop)
        // Killed for memory — just load again; crashed — it could crash again, so let the user decide.
        if (crashed) {
            fresh.showCrash(tab.url, tab.title)
            ErrorReports.report(IllegalStateException("Render process crashed"), kind = "RenderProcessCrash")
        } else restore(fresh, tab)
        makeCurrent(fresh)
    }
}

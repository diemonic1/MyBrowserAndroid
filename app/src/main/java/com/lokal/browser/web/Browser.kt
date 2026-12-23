package com.lokal.browser.web

import android.graphics.Bitmap
import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.view.ViewGroup
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.History
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.TabState
import com.lokal.browser.errors.ErrorReports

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

    /** The page of the current tab; null — no tab is open on the screen. */
    var current by mutableStateOf<Page?>(null)
        private set

    /** The current tab was closed by its page; the argument — the tab to show instead (its opener) or null. */
    var onClosedByPage: (String?) -> Unit = {}
    var onNotReady: () -> Unit = {}

    private var started = false
    private var onScreen = false

    fun attach(activity: Activity) { context.baseContext = activity }
    fun detach(activity: Activity) { if (context.baseContext === activity) context.baseContext = BrowserApp.instance }

    fun openTab(url: String) {
        val page = newPage(null)
        AppData.changeTabs { it.plus(TabState(page.tabId, url, "")) }
        makeCurrent(page)
        page.load(url)
    }

    /** Shows a tab, loading its page if it was unloaded. */
    fun showTab(id: String) {
        val tab = AppData.tabs.items.firstOrNull { it.id == id } ?: return
        AppData.changeTabs { it.select(id) }
        makeCurrent(pages[id] ?: newPage(null, id).also { it.restore(AppData.tabState(id), tab.url, tab.title) })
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
        for (c in closed.asReversed()) AppData.changeTabs { it.restore(c.tab, c.index) }
        closed = emptyList()
    }

    fun forgetClosed() {
        for (c in closed) deleteFiles(c.tab.id)
        closed = emptyList()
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
    }

    /** The page is seen (its screen is open). */
    fun setOnScreen(value: Boolean) {
        if (!value) snapshot()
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
        CookieManager.getInstance().flush()
    }

    /** The system is short of memory: only the current page stays. */
    fun onLowMemory() {
        Snapshots.trim()
        pages.values.filter { it !== current }.forEach(::unload)
    }

    private fun newPage(opener: Page?, id: String = HistoryEntry.newId()): Page {
        val page = Page(context, id, opener?.tabId, this)
        pages[id] = page
        return page
    }

    private fun makeCurrent(page: Page) {
        val old = current
        if (old !== page) {
            snapshot()
            old?.web?.onPause()
            old?.let(::saveState)
            current = page
        }
        pages[page.tabId] // marks as the last used
        page.showPanel()
        updateActive()
        pages.values.toList().dropLast(MAX_LIVE).filter { it !== page }.forEach(::unload)
    }

    private fun updateActive() {
        val web = current?.web ?: return
        if (started && onScreen) web.onResume() else web.onPause()
    }

    private fun saveState(page: Page) {
        page.saveState()?.let { AppData.saveTabState(page.tabId, it) }
    }

    private fun unload(page: Page) {
        saveState(page)
        pages.remove(page.tabId)
        destroy(page)
    }

    private fun destroy(page: Page) {
        val web = page.web
        (web.parent as? ViewGroup)?.removeView(web)
        // Not inside a call from this very WebView.
        web.post { web.destroy() }
    }

    override fun onAddress(page: Page) {
        if (!page.isBlank) AppData.changeTabs { it.update(page.tabId, page.url, page.title) }
    }

    override fun onVisit(page: Page) = AppData.changeHistory { History.record(it, page.url, page.title, System.currentTimeMillis()) }

    override fun onTitle(page: Page) = AppData.changeHistory { History.updateTitle(it, page.url, page.title) }

    override fun onNewWindow(opener: Page): Page {
        val page = newPage(opener)
        AppData.changeTabs { it.plus(TabState(page.tabId, "about:blank", "")) }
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

    override fun onDownload(page: Page) {
        onNotReady()
        // A window opened only for the file.
        if (page.isBlank && page.openerId != null) onCloseWindow(page)
    }

    override fun onIcon(page: Page, icon: Bitmap) = SiteIcons.fromPage(page.url, icon)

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
        val fresh = newPage(null, page.tabId)
        // Killed for memory — just load again; crashed — it could crash again, so let the user decide.
        if (crashed) {
            fresh.showCrash(tab.url, tab.title)
            ErrorReports.report(IllegalStateException("Render process crashed"), kind = "RenderProcessCrash")
        } else fresh.restore(AppData.tabState(tab.id), tab.url, tab.title)
        makeCurrent(fresh)
    }
}

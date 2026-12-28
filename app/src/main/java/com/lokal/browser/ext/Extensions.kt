package com.lokal.browser.ext

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.Session
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.profiles.OpenTrace
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.web.SavedCopy
import com.lokal.browser.web.Browser
import com.lokal.browser.web.IconFetch
import com.lokal.browser.web.PageFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Extensions of the open profile (docs/agents/EXTENSIONS.md): which are on, their windows, installing and updating. Nothing is turned on by
 * itself (docs/PLAN.md, decision 23). Main thread, unless said otherwise.
 */
object Extensions {
    val main = Handler(Looper.getMainLooper())
    internal val io = Executors.newCachedThreadPool { Thread(it, "extensions").apply { isDaemon = true } }
    /** Rules for requests are made ready here, one change after another. */
    internal val rulesWork = Executors.newSingleThreadExecutor { Thread(it, "extension rules").apply { isDaemon = true } }
    private val scope = MainScope()
    /** Installing, updating, deleting: one at a time. */
    private val work = Mutex()

    /** An old WebView has no isolated worlds: a site could reach what belongs to an extension. */
    val isSupported: Boolean get() = PageFiles.isSupported

    // ───────────────────────────── what the screen shows ─────────────────────────────

    data class View(
        val id: String, val name: String, val description: String, val version: String, val fromStore: Boolean, val icon: Bitmap?,
        val enabled: Boolean, val hasWindow: Boolean, val hasOptions: Boolean, /** Its author lets it work in incognito, the user does. */ val mayIncognito: Boolean, val incognito: Boolean,
    )
    /** On other devices, but not here. */
    class Offered(val id: String, val name: String, val icon: Bitmap?, val possible: Boolean)

    var installed by mutableStateOf(emptyList<View>())
        private set
    var offered by mutableStateOf(emptyList<Offered>())
        private set
    var loaded by mutableStateOf(false)
        private set
    /** Id → what is being done with it. */
    var busy by mutableStateOf(emptyMap<String, String>())
        private set

    sealed interface Question {
        class Install(val name: String, val icon: Bitmap?, val version: String, val abilities: List<String>, val answer: (Boolean) -> Unit) : Question
        /** Its settings on other devices couldn't be read. */
        class WithoutData(val id: String, val name: String, val why: String) : Question
    }
    var question by mutableStateOf<Question?>(null)
        private set

    /** A page of an extension on the screen. */
    var window by mutableStateOf<ExtWeb?>(null)
        private set

    var onMessage: (String) -> Unit = {}
    /** The address and whether to open it in incognito; null — as the user browses now. */
    var onOpenTab: (String, Boolean?) -> Unit = { _, _ -> }
    var onShowTab: (String) -> Unit = {}
    /** The user is in incognito now. */
    var isIncognito: () -> Boolean = { false }
    var onCloseTab: (String) -> Unit = {}

    // ───────────────────────────── the open profile ─────────────────────────────

    private val running = LinkedHashMap<String, RunningExtension>()
    /** The same for the engine's thread. */
    @Volatile private var files: Map<String, RunningExtension> = emptyMap()
    private var session: Session? = null
    private var states: Map<String, ProfileExtension> = emptyMap()
    private var ready = false
    private val waiting = ArrayList<() -> Unit>()
    internal val pages = LinkedHashSet<PageExtensions>()
    var onScreen = false
        private set

    /** Pages wait for this: scripts of extensions have to be there before the site's own. */
    fun whenReady(action: () -> Unit) { if (ready) action() else waiting += action }

    /** Right after the profile is shown. */
    fun open(s: Session) {
        session = s
        ready = false
        scope.launch {
            val opened = ArrayList<Pair<RunningExtension, ProfileExtension>>()
            try {
                withContext(Dispatchers.IO) {
                    val known = ProfileExtension.fromJson(JsonStore(s.files, ProfileExtension.FILE).read())
                    val library = AppData.extensions
                    // Deleted, maybe installed anew: what the former one kept isn't for the new one.
                    val (fresh, stale) = known.entries.partition { (id, e) -> library.installed.any { it.id == id && it.stamp == e.stamp } }
                    cleanRules(library)
                    if (isSupported) for ((id, e) in fresh) if (e.enabled) library.installed.first { it.id == id }.let { x -> openOrNull(x, s)?.let { opened += it to e } }
                    withContext(Dispatchers.Main) {
                        if (session !== s) return@withContext
                        states = fresh.associate { it.key to it.value }
                        for ((id, _) in stale) forgetData(s, id)
                        if (stale.isNotEmpty()) saveStates()
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                ErrorReports.report(e, unhandled = false)
            }
            if (session !== s) return@launch opened.forEach { it.first.close() }
            for ((ext, _) in opened) begin(ext)
            ready = true
            val all = waiting.toList()
            waiting.clear()
            all.forEach { it() }
            for ((ext, state) in opened) greet(ext, state, start = true)
            alarmsChanged()
            refresh()
            OpenTrace.step("extensions are ready")
        }
    }

    /** The profile is about to be closed: everything stops, nothing stays in memory. What has changed is written with the profile's files. */
    fun close() {
        session = null
        // What waits stays: a page of incognito goes on, those of the profile are closed and won't do anything.
        ready = false
        question = null
        closeWindow()
        // Pages of incognito outlive the profile, but not its extensions.
        pages.toList().forEach { if (it.incognito) it.detachAll() else it.close() }
        running.values.toList().forEach(RunningExtension::close)
        running.clear()
        files = emptyMap()
        lastFrames.evictAll()
        states = emptyMap()
        known.forgetProfile()
        main.removeCallbacks(ring)
        installed = emptyList()
        loaded = false
    }

    private fun openOrNull(e: InstalledExtension, s: Session): RunningExtension? = try {
        RunningExtension.open(e, AppData.extensions.packageOf(e), s, rulesOf(e)).also { ext -> ext.rules?.let { if (it.isBuilt) prepare(it) else rulesWork.execute { prepare(it) } } }
    } catch (x: IOException) {
        ErrorReports.report(x, unhandled = false)
        null
    }

    /** Without its rules the extension still does the rest. */
    private fun prepare(rules: ExtRules) = try { rules.prepare() } catch (x: IOException) { ErrorReports.report(x, unhandled = false) }

    /** Ready rules are the same for all profiles and can always be made anew from the package, so they live in the cache. */
    private val rulesRoot: File get() = File(BrowserApp.instance.cacheDir, "ext-rules")
    private fun rulesOf(e: InstalledExtension) = File(rulesRoot, e.file.removeSuffix(".zip"))
    private fun cleanRules(library: ExtensionLibrary) {
        val used = library.installed.map { rulesOf(it).name }.toSet()
        rulesRoot.listFiles()?.forEach { if (it.name !in used) it.deleteRecursively() }
    }

    private fun begin(ext: RunningExtension) {
        ext.incognito = ext.manifest.mayIncognito && states[ext.id]?.incognito == true
        // Otherwise the return from incognito would look like a change of tabs.
        if (!ext.incognito && Browser.current?.incognito == true) ext.shownTab = tabs(ext).firstOrNull { it.active }?.number
        if (ext.rules != null) WebProfiles.watchWorkers(AppData.profile.id, workers)
        running[ext.id] = ext
        files = running.toMap()
        pages.forEach { it.attach(ext) }
    }

    /** Tells the extension that it has just been installed, updated or started. */
    private fun greet(ext: RunningExtension, state: ProfileExtension, start: Boolean) {
        val was = state.version
        val now = ext.installed.version
        if (was != now) {
            setState(ext.id, (states[ext.id] ?: state).copy(version = now))
            ext.event("runtime.onInstalled", if (was.isEmpty()) "[{\"reason\":\"install\"}]" else "[{\"reason\":\"update\",\"previousVersion\":\"$was\"}]", wake = true)
        }
        if (start) ext.event("runtime.onStartup", "[]", wake = true)
        else ext.withBackground {}
    }

    private fun end(id: String) {
        val ext = running.remove(id) ?: return
        files = running.toMap()
        if (window?.ext === ext) closeWindow()
        pages.forEach { it.detach(id) }
        ext.close()
        alarmsChanged()
    }

    private fun setState(id: String, state: ProfileExtension) { states = states + (id to state); saveStates() }
    private fun saveStates() { states.let { all -> session?.saveExtension(ProfileExtension.FILE) { ProfileExtension.toJson(all) } } }

    /** What an extension has kept in this profile: in our files, and what its pages have put into the engine's storages. */
    @SuppressLint("RequiresFeature")
    private fun forgetData(s: Session, id: String) {
        s.deleteExtension(id)
        try { WebProfiles.storage(s.id).deleteOrigin(RunningExtension.baseOf(id).trimEnd('/')) } catch (_: IllegalStateException) { }
    }

    // ───────────────────────────── on and off ─────────────────────────────

    fun setEnabled(id: String, on: Boolean, withoutData: Boolean = false) {
        val s = session ?: return
        if (!ready || id in busy) return
        val e = AppData.extensions.installed.firstOrNull { it.id == id } ?: return
        val state = states[id] ?: ProfileExtension(false, e.stamp, "")
        if (!on) {
            end(id)
            setState(id, state.copy(enabled = false))
            return refresh()
        }
        if (!isSupported) return onMessage(L.t("extensions.webview_too_old"))
        if (id in running) return
        scope.launch {
            work.withLock {
                val ext = doing(id, L.t("extensions.busy.enabling")) {
                    withContext(Dispatchers.IO) { openOrNull(e, s) }?.also { x -> if (x.rules != null) withContext(rulesWork.asCoroutineDispatcher()) { } }
                } ?: return@launch onMessage(L.t("extensions.not_enabled_broken"))
                val next = state.copy(enabled = true, seeded = true)
                // Settings made on another device come once, before the first start (SYNC.md, 5.4); never over what is already here.
                if (!state.seeded && !withoutData && SyncHub.isEnabled && !AppData.profile.hasPassword && ext.storage.all("local").isEmpty() && ext.storage.all("sync").isEmpty()) {
                    try {
                        doing(id, L.t("extensions.busy.getting_settings")) {
                            val found = SyncHub.extensionData(s.id, id)?.let { withContext(Dispatchers.Default) { ProfileExtension.readShared(it) } }
                            for ((area, items) in found.orEmpty()) { ext.storage.load(area, items); ext.saveStorage(area) }
                        }
                    } catch (x: IOException) {
                        ext.close()
                        if (session === s) question = Question.WithoutData(id, ext.manifest.name, x.message.orEmpty())
                        return@launch
                    }
                }
                if (session !== s || id in running) return@launch ext.close()
                // It may have been let into incognito meanwhile.
                setState(id, next.copy(incognito = states[id]?.incognito == true))
                begin(ext)
                greet(ext, next, start = false)
                alarmsChanged()
            }
            refresh()
        }
    }

    /**
     * Lets the extension into incognito or out of it, for this profile on this phone only. Off — at once: its scripts there are cut off, it hears of
     * nothing more. On — from the next page, as when it is turned on.
     */
    fun setIncognito(id: String, on: Boolean) {
        if (session == null) return
        val e = AppData.extensions.installed.firstOrNull { it.id == id } ?: return
        val view = installed.firstOrNull { it.id == id }
        if (on && view?.mayIncognito != true) return
        setState(id, (states[id] ?: ProfileExtension(false, e.stamp, "")).copy(incognito = on))
        installed = installed.map { if (it.id == id) it.copy(incognito = on) else it }
        val ext = running[id] ?: return
        ext.incognito = on && ext.manifest.mayIncognito
        val secret = pages.filter { it.incognito }
        if (ext.incognito) secret.forEach { it.attach(ext) }
        else {
            secret.forEach { it.detach(id) }
            ext.forgetTabs(ExtTabs::isIncognito)
            if (Browser.current?.incognito == true) ext.shownTab = tabs(ext).firstOrNull { it.active }?.number
        }
    }

    fun answerWithoutData(q: Question.WithoutData, yes: Boolean) {
        question = null
        if (yes) setEnabled(q.id, on = true, withoutData = true)
    }

    /** `runtime.reload`, and after an update. */
    fun restart(ext: RunningExtension) {
        val s = session ?: return
        if (running[ext.id] !== ext) return
        end(ext.id)
        scope.launch {
            val e = AppData.extensions.installed.firstOrNull { it.id == ext.id } ?: return@launch
            // Its last changes are read from the disk.
            val fresh = withContext(Dispatchers.IO) { AppData.flush(); openOrNull(e, s) } ?: return@launch
            val state = states[e.id]
            if (session !== s || state?.enabled != true || e.id in running) return@launch fresh.close()
            begin(fresh)
            greet(fresh, state, start = false)
            alarmsChanged()
            refresh()
        }
    }

    fun scriptsChanged(ext: RunningExtension) = pages.forEach { it.attach(ext) }

    // ───────────────────────────── the list ─────────────────────────────

    private class Info(val name: String, val description: String, val icon: Bitmap?, val hasWindow: Boolean, val hasOptions: Boolean, val mayIncognito: Boolean, val broken: Boolean = false)
    /** By the file of the package. */
    private val infos = ConcurrentHashMap<String, Info>()

    fun refresh() {
        val s = session ?: return
        scope.launch {
            val library = withContext(Dispatchers.IO) {
                AppData.extensions.also { l -> for (e in l.installed) if (!infos.containsKey(e.file)) infos[e.file] = infoOf(l.packageOf(e), e) }
            }
            val described = withContext(Dispatchers.IO) {
                try { library.installed.count { e -> infos[e.file]?.takeIf { !it.broken }?.let { library.describe(e.id, it.name, it.icon?.let(::sharedIcon)) } == true } > 0 }
                catch (x: IOException) { ErrorReports.report(x, unhandled = false); false }
            }
            if (described) AppData.onEdit(false)
            val others = withContext(Dispatchers.IO) {
                library.known.filterKeys { id -> library.installed.none { it.id == id } }.map { (id, v) ->
                    Offered(id, SharedExtension.nameIn(v) ?: KNOWN[id] ?: L.t("extensions.unnamed_with_id", "id" to id), SharedExtension.iconIn(v)?.let(IconFetch::decode), SharedExtension.parse(id, v) != null)
                }.sortedBy { it.name.lowercase() }
            }
            if (session !== s) return@launch
            installed = library.installed.mapNotNull { e -> infos[e.file]?.let { i ->
                View(e.id, i.name, i.description, e.version, e.fromStore, i.icon, states[e.id].let { it?.enabled == true && it.stamp == e.stamp }, i.hasWindow, i.hasOptions, i.mayIncognito, i.mayIncognito && states[e.id].let { it?.incognito == true && it.stamp == e.stamp })
            } }.sortedBy { it.name.lowercase() }
            offered = others
            loaded = true
        }
    }

    /** Names and descriptions in the list; a running extension takes the new language when it starts next. */
    fun languageChanged() {
        infos.clear()
        refresh()
    }

    private fun infoOf(pack: File, e: InstalledExtension): Info = try {
        ExtPackage(pack).use { p -> ExtManifest.parse(p::read).let { Info(it.name, it.description, RunningExtension.iconOf(p, it), it.hasAction, it.options != null, it.mayIncognito) } }
    } catch (_: IOException) {
        Info(KNOWN[e.id] ?: L.t("extensions.unnamed"), L.t("extensions.broken_reinstall"), null, false, false, false, broken = true)
    }

    /** Small enough for the shared list; null — couldn't make it so. */
    private fun sharedIcon(icon: Bitmap): ByteArray? = listOf(64, 48, 32).firstNotNullOfOrNull { side ->
        val small = if (maxOf(icon.width, icon.height) <= side) icon
        else Bitmap.createScaledBitmap(icon, (icon.width * side / maxOf(icon.width, icon.height)).coerceAtLeast(1), (icon.height * side / maxOf(icon.width, icon.height)).coerceAtLeast(1), true)
        IconFetch.png(small).takeIf { it.size <= SharedExtension.ICON_BYTES }
    }

    // ───────────────────────────── installing ─────────────────────────────

    private inline fun <T> doing(id: String, what: String, action: () -> T): T {
        busy = busy + (id to what)
        try { return action() } finally { busy = busy - id }
    }

    /** The user has pressed "Установить". */
    fun install(id: String) {
        if (id in busy || AppData.extensions.installed.any { it.id == id }) return
        if (!isSupported) return onMessage(L.t("extensions.webview_too_old"))
        scope.launch {
            try {
                val got = doing(id, L.t("extensions.busy.downloading")) { withContext(Dispatchers.IO) { AppData.extensions }; get(id, AppData.extensions.known[id]) }
                question = Question.Install(got.name, got.icon, got.version, got.abilities) { yes ->
                    question = null
                    if (!yes) got.zip.delete() else scope.launch { try { put(id, got); onMessage(L.t("extensions.installed_hint")) } catch (e: IOException) { failed(e) } }
                }
            } catch (e: IOException) {
                failed(e)
            }
        }
    }

    private fun failed(e: IOException) = onMessage((e as? ExtensionError)?.message ?: (e as? com.lokal.browser.sync.SyncException)?.message ?: L.t("extensions.error.not_written_to_phone"))

    /** A checked package that waits to be installed. */
    private class Got(val zip: File, val fromStore: Boolean, val version: String, val hash: String?, val name: String, val icon: Bitmap?, val abilities: List<String>)

    /** [record] — of the shared list; null — from the store. */
    private suspend fun get(id: String, record: String?): Got {
        val shared = if (record == null) SharedExtension(id, true, null, null) else SharedExtension.parse(id, record) ?: throw ExtensionError(L.t("extensions.error.not_for_phone"))
        val zip = File.createTempFile("ext", ".zip", BrowserApp.instance.cacheDir)
        try {
            if (!shared.fromStore) {
                val data = SyncHub.commonFile(shared.hash!!) ?: throw ExtensionError(if (SyncHub.isEnabled) L.t("extensions.error.not_in_cloud") else L.t("extensions.error.needs_sync"))
                withContext(Dispatchers.IO) { zip.writeBytes(data) }
            } else withContext(Dispatchers.IO) {
                val crx = File.createTempFile("ext", ".crx", BrowserApp.instance.cacheDir)
                try {
                    WebStore.download(id, engine, com.lokal.browser.web.BrowserIdentity.userAgent, crx) { got, size -> size?.takeIf { it > 0 }?.let { all -> main.post { if (id in busy) busy = busy + (id to L.t("extensions.busy.downloading_percent", "percent" to (got * 100 / all))) } } }
                    CrxFile.check(crx, id).writeZip(zip)
                    val slim = File(zip.path + ".slim")
                    try { if (SlimPackage.make(zip, slim) && !slim.renameTo(zip)) throw IOException("Can't keep the package") } finally { slim.delete() }
                } finally {
                    crx.delete()
                }
            }
            return withContext(Dispatchers.IO) {
                ExtPackage(zip).use { p ->
                    val m = ExtManifest.parse(p::read)
                    Got(zip, shared.fromStore, m.version, shared.hash, m.name, RunningExtension.iconOf(p, m), PermissionText.describe(m))
                }
            }
        } catch (e: Exception) {
            zip.delete()
            throw e
        }
    }

    /** A new extension or a new version of one that is here; if it is on, it starts anew. */
    private suspend fun put(id: String, got: Got) = work.withLock {
        val old = AppData.extensions.installed.firstOrNull { it.id == id }
        withContext(Dispatchers.IO) { AppData.extensions.install(id, got.fromStore, got.version, got.hash, got.zip) }
        running[id]?.let(::restart)
        if (old != null) withContext(Dispatchers.IO) { AppData.extensions.deleteOld(old); cleanRules(AppData.extensions) }
        else AppData.onEdit(false)
        refresh()
    }

    /** [everywhere] — from other devices too, otherwise it stays in the list of those that can be installed. */
    fun uninstall(id: String, everywhere: Boolean) {
        scope.launch {
            work.withLock {
                end(id)
                states = states - id
                saveStates()
                session?.let { forgetData(it, id) }
                try {
                    withContext(Dispatchers.IO) { AppData.extensions.uninstall(id, everywhere); cleanRules(AppData.extensions) }
                } catch (e: IOException) {
                    ErrorReports.report(e, unhandled = false)
                    onMessage(L.t("extensions.error.not_deleted"))
                }
            }
            if (everywhere) AppData.onEdit(false)
            refresh()
        }
    }

    /** From the sync: the list has changed; [gone] were deleted on another device. */
    fun sharedChanged(gone: Set<String>) {
        for (id in gone) uninstall(id, everywhere = false)
        refresh()
        scope.launch { updateShared() }
    }

    /** Own extensions of the user: another package in the cloud is a new version. */
    private suspend fun updateShared() {
        val library = withContext(Dispatchers.IO) { AppData.extensions }
        for (e in library.installed) {
            val record = library.known[e.id] ?: continue
            val new = SharedExtension.parse(e.id, record) ?: continue
            if (new.fromStore || new.hash == e.hash || e.id in busy) continue
            try { doing(e.id, L.t("extensions.busy.updating")) { put(e.id, get(e.id, record)) } } catch (_: IOException) { } // the next time
        }
    }

    private val engine: String get() = Regex("Chrome/([\\d.]+)").find(com.lokal.browser.web.BrowserIdentity.userAgent)?.groupValues?.get(1) ?: "120.0.0.0"

    /** From the store, once a day by itself or [asked] by the user. */
    fun update(asked: Boolean) {
        scope.launch {
            val library = withContext(Dispatchers.IO) { AppData.extensions }
            val mine = library.installed.filter { it.fromStore }.associate { it.id to it.version }
            if (!asked && (mine.isEmpty() || System.currentTimeMillis() - library.checkedAt in 0 until DAY_MS)) return@launch
            try {
                if (asked) updateShared()
                val newer = if (mine.isEmpty()) emptySet() else withContext(Dispatchers.IO) { WebStore.newer(mine, engine, com.lokal.browser.web.BrowserIdentity.userAgent) }
                for (id in newer) if (id !in busy) doing(id, L.t("extensions.busy.updating")) { put(id, get(id, null)) }
                withContext(Dispatchers.IO) { library.checked() }
                if (asked) onMessage(if (newer.isEmpty()) L.t("extensions.no_updates") else L.t("extensions.updated"))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (e !is IOException && e !is org.xml.sax.SAXException) throw e
                if (asked) onMessage((e as? ExtensionError)?.message ?: L.t("extensions.error.updates_not_checked"))
            }
        }
    }

    // ───────────────────────────── windows ─────────────────────────────

    /** WebView needs an activity for its lists; the last one that was on the screen. */
    var context: Context? = null

    /** The user has pressed the extension: its window, or what it does instead of it. In [incognito] — only if it is allowed there: it would work with the page under it. */
    fun press(id: String, incognito: Boolean) {
        val ext = running[id] ?: return
        if (incognito && !ext.incognito) return onMessage(L.t("extensions.incognito.not_allowed_now"))
        val tab = tabs(ext).firstOrNull { it.active }
        ext.activeTab = tab?.let { it.number to it.url }
        val popup = ext.popup(tab?.number)
        if (popup != null) return show(ExtWeb(context ?: return, ext, ExtContext.Kind.Page, popup, popup = true, incognito))
        ext.event("action.onClicked", "[${tab?.let(ext.api::tabJson) ?: "{}"}]", wake = true)
    }

    fun openOptions(id: String) { running[id]?.let { ext -> ext.manifest.options?.let { openPage(ext, it) } } }
    fun openPage(ext: RunningExtension, path: String) { if (onScreen && !ext.closed) show(ExtWeb(context ?: return, ext, ExtContext.Kind.Page, path, incognito = isIncognito())) }

    /** For whatever the extension opens. One that isn't allowed into incognito opens only usual tabs. */
    fun openTab(ext: RunningExtension, url: String, incognito: Boolean? = null) = onOpenTab(url, if (ext.incognito) incognito else false)

    private fun show(new: ExtWeb) { closeWindow(); window = new }
    fun closePage(w: ExtWeb) { if (window === w) closeWindow() }
    fun closeWindow() { window?.close(); window = null }

    // ───────────────────────────── tabs ─────────────────────────────

    class Tab(val id: String, val number: Int, val index: Int, val url: String, val title: String, val active: Boolean, val live: Boolean, val loading: Boolean, val incognito: Boolean)

    /** Extensions know tabs by numbers. */
    private val known = ExtTabs()
    fun numberOf(tabId: String, incognito: Boolean): Int = known.numberOf(tabId, incognito)

    /** What [ext] may know of. */
    fun tabs(ext: RunningExtension): List<Tab> {
        val shown = Browser.current?.takeIf { it.incognito }?.tabId
        return known.seen(AppData.tabs.items, AppData.tabs.activeId, Incognito.session?.tabs?.items.orEmpty(), shown, ext.incognito).map { s ->
            val page = Browser.pageOf(s.tab.id)
            Tab(s.tab.id, s.number, s.index, page?.url?.ifEmpty { null } ?: s.tab.url, s.tab.title, s.active, page != null, page?.loading == true, s.incognito)
        }
    }

    /** Those that may hear of a tab. */
    private fun hearing(incognito: Boolean) = running.values.filter { !incognito || it.incognito }

    /** Whose service workers are already watched. */
    private var watched: String? = null

    /** [profile] — of the WebView the page lives in. */
    fun addPage(page: PageExtensions, profile: String) {
        pages += page
        if (page.incognito && watched != profile) { watched = profile; WebProfiles.watchWorkers(profile, Workers(incognito = true)) }
        whenReady { if (page in pages) running.values.forEach(page::attach) }
    }

    fun tabLoading(tabId: String, url: String, loading: Boolean) {
        for (ext in running.values.toList()) {
            // Not there — it is of incognito, and this one isn't allowed to know of it.
            val t = tabs(ext).firstOrNull { it.id == tabId } ?: continue
            if (loading && ext.activeTab?.first == t.number && ext.activeTab?.second != url) ext.activeTab = null
            val change = org.json.JSONObject().put("status", if (loading) "loading" else "complete")
            if (loading && ("tabs" in ext.manifest.permissions || ext.manifest.mayReach(url))) change.put("url", url)
            ext.event("tabs.onUpdated", "[${t.number},$change,${ext.api.tabJson(t)}]")
        }
    }
    fun tabShown(tabId: String, incognito: Boolean) {
        val number = numberOf(tabId, incognito)
        for (ext in hearing(incognito)) {
            // For one that doesn't know of incognito, the user has never left this tab.
            if (ext.shownTab == number) continue
            ext.shownTab = number
            ext.event("tabs.onActivated", "[{\"tabId\":$number,\"windowId\":1}]")
        }
    }
    fun tabClosed(tabId: String) {
        val number = known.remove(tabId) ?: return
        running.values.forEach { ext -> ext.forgetTabs { it == number } }
        hearing(ExtTabs.isIncognito(number)).forEach { it.event("tabs.onRemoved", "[$number,{\"windowId\":1,\"isWindowClosing\":false}]") }
    }

    /** The session is over: its addresses are forgotten here too. */
    fun incognitoEnded() = lastFrames.evictAll()

    // ───────────────────────────── requests of pages ─────────────────────────────

    /**
     * On the engine's thread: a file of an extension that a site asks for, or a request that one of them stops; null — let it go. [top] — the
     * page of the tab, [next] — the one that is being opened in it. From [incognito] only those allowed there see it. Whatever breaks here, the page must open.
     */
    fun intercept(request: WebResourceRequest, top: String, next: String?, tab: Int, incognito: Boolean): WebResourceResponse? {
        val here = if (incognito) files.filterValues { it.incognito } else files
        if (ExtFiles.isOurs(request.url)) return ExtFiles.forSite(here, request, top)
        return try { decide(here, request, top, next, tab) } catch (e: Exception) { broken(e) } catch (e: StackOverflowError) { broken(e) }
    }

    private fun broken(e: Throwable): WebResourceResponse? {
        if (!rulesFailed) { rulesFailed = true; ErrorReports.report(e, unhandled = false, kind = "ExtensionRules") }
        return null
    }
    @Volatile private var rulesFailed = false

    private fun decide(here: Map<String, RunningExtension>, request: WebResourceRequest, top: String, next: String?, tab: Int): WebResourceResponse? {
        val blockers = here.values.filter { it.rules?.isEmpty == false }
        if (blockers.isEmpty()) return null
        val url = request.url.toString()
        if (!url.startsWith("http")) return null
        fun header(name: String) = request.requestHeaders.let { h -> h[name] ?: h.entries.firstOrNull { it.key.equals(name, true) }?.value }
        val referer = header("Referer") ?: header("Origin")?.takeIf { it != "null" }
        // The first requests of a new page come before the app hears that it has opened.
        val page = if (next != null && (request.isForMainFrame || ExtManifest.originOf(next).let { it != null && it == referer?.let(ExtManifest::originOf) })) next else top
        val topPage = if (tab < 0) null else frameOf(page, NetType.MAIN, null, tab)
        val from = if (request.isForMainFrame) referer?.let(ExtManifest::hostOf) else referer?.let(ExtManifest::hostOf) ?: topPage?.host
        val asked = NetRequest(url, NetType.guess(url, request.method, request.isForMainFrame, from != ExtManifest.hostOf(url), ::header), request.method, from, topPage?.host ?: from, tab)
        val frames = if (request.isForMainFrame) listOf(asked) else listOfNotNull(topPage, referer?.takeIf { from != topPage?.host }?.let { frameOf(it, NetType.FRAME, topPage?.host, tab) })
        val (ext, match) = Verdict.of(blockers.mapNotNull { e -> e.rules!!.decide(asked, frames)?.let { e to it } }) ?: return null
        return when {
            request.isForMainFrame -> if (match.action == RuleAction.Block) ExtFiles.blockedPage(ext) else null
            match.action == RuleAction.Redirect -> ExtFiles.instead(ext, match.redirect.orEmpty(), request)
            else -> ExtFiles.blocked(request)
        }
    }

    /** The same few pages are asked about with every request. */
    private val lastFrames = android.util.LruCache<String, NetRequest>(24)
    private fun frameOf(url: String, type: Int, parent: String?, tab: Int): NetRequest {
        val key = "$type $tab $parent $url"
        return lastFrames.get(key) ?: NetRequest(url, type, "GET", parent, if (type == NetType.MAIN) ExtManifest.hostOf(url) else parent, tab).also { lastFrames.put(key, it) }
    }

    /** What sites load in their service workers belongs to no tab. */
    private class Workers(private val incognito: Boolean) : android.webkit.ServiceWorkerClient() {
        override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
            if (ExtFiles.isOurs(request.url)) ExtFiles.refused() else SavedCopy.shown.takeIf { !incognito }?.firstNotNullOfOrNull { it.answer(request) } ?: intercept(request, "", null, -1, incognito)
    }
    private val workers = Workers(incognito = false)

    // ───────────────────────────── time ─────────────────────────────

    private val ring = Runnable(::alarmsChanged)

    /** Those whose time has come go off, then the timer is set for the next one. Only while the browser is on the screen. */
    fun alarmsChanged() {
        main.removeCallbacks(ring)
        if (!onScreen || !ready) return
        val now = System.currentTimeMillis()
        for (ext in running.values.toList()) {
            val due = ext.alarms.values.filter { it.at <= now }
            if (due.isEmpty()) continue
            val left = ext.alarms.toMutableMap()
            for (a in due) { val next = a.after(now); if (next == null) left -= a.name else left[a.name] = next }
            ext.alarms = left // comes back here
            due.forEach(ext.api::ring)
            return
        }
        val next = running.values.flatMap { it.alarms.values }.minOfOrNull { it.at } ?: return
        main.removeCallbacks(ring)
        main.postDelayed(ring, (next - now).coerceIn(50, DAY_MS))
    }

    private val sleep = Runnable { if (!onScreen) running.values.forEach { if (it.manifest.version3) it.stopBackground() } }

    fun onStart() {
        onScreen = true
        main.removeCallbacks(sleep)
        alarmsChanged()
        update(asked = false)
    }

    /** Nothing works in the background: what is needed starts again. */
    fun onStop() {
        onScreen = false
        main.removeCallbacks(ring)
        main.postDelayed(sleep, 30_000)
    }

    /** The system is short of memory. */
    fun onLowMemory() { if (!onScreen) sleep.run() }

    private const val DAY_MS = 24 * 3_600_000L

    /** Names for the list before a package is here; the ids are those of docs/PLAN.md, 1.13. */
    private val KNOWN = mapOf(
        "fgcfdfgdgdpdhifofollnaabpfafjmcb" to "D!EMONIC Ads Block", "ocabaebkfcojookdnihccpcngaaigfan" to "Steam Currency Converter",
        "ddkjiahejlhfcafbddmgiahcphecmpfh" to "uBlock Origin Lite", "gighmmpiobklfepjocnamgkkbiglidom" to "AdBlock",
    )
}

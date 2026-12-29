package com.lokal.browser.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.ExtensionLibrary
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.OpenTrace
import com.lokal.browser.profiles.ProfileSealing
import com.lokal.browser.profiles.VaultFiles
import com.lokal.browser.sync.OtherTabs
import com.lokal.browser.sync.PhoneRecords
import com.lokal.browser.sync.SharedTab
import com.lokal.browser.sync.SyncEngine
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The app's data (docs/agents/APPDATA.md): common files in `files/data/`, each profile's own in `files/data/profiles/<id>/`.
 * What the screens show is Compose state; change it only through the functions here, on the main thread.
 */
object AppData {
    private lateinit var root: File
    private lateinit var settingsStore: JsonStore
    private lateinit var profilesStore: JsonStore
    /** One thread for all delayed writes, so that they never overtake each other. */
    private val writer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { Thread(it, "app-data") }

    /** The open profile; there always is one. */
    var session by mutableStateOf<Session?>(null)
        private set
    private val open: Session get() = session!!

    var settings by mutableStateOf(Settings())
        private set
    var profiles by mutableStateOf(Profiles.fromJson(JSONObject()))
        private set
    /** The open profile. */
    val profile: ProfileInfo get() = profiles.of(open.id) ?: profiles.items.first()
    /** Tabs of the open profile. */
    var tabs by mutableStateOf(Tabs())
        private set

    /** Tabs of other devices in the open profile. */
    var otherTabs by mutableStateOf(OtherTabs())
        private set

    /** History of the open profile, newest first. */
    var history by mutableStateOf(emptyList<HistoryEntry>())
        private set
    var bookmarks by mutableStateOf(Bookmarks())
        private set

    /** Site buttons of the main screen. */
    var home by mutableStateOf(emptyList<HomeButton>())
        private set

    /** What sites were allowed and refused. */
    var siteAnswers by mutableStateOf(SiteAnswers())
        private set
    /** Pages that open without the internet. */
    var saved by mutableStateOf(SavedPages())
        private set
    /** Pages kept by themselves while they were opened: shown when their site doesn't answer. */
    var recent by mutableStateOf(SavedPages())
        private set
    /** Newest first. How far the running ones are — `downloads/Downloads`. */
    var downloads by mutableStateOf(emptyList<Download>())
        private set

    /** Something of what is synced has changed here; [quiet] — it changes all the time and may wait (history, tabs). Any thread. */
    var onEdit: (quiet: Boolean) -> Unit = {}

    /** The sync's own files, not of any profile. */
    val syncFiles: ProfileFiles by lazy { FolderFiles(File(root, "sync")) }

    /** Packages of extensions, the same for all profiles. Reads the disk at first. */
    val extensions: ExtensionLibrary by lazy { ExtensionLibrary(File(root, "extensions"), { syncFiles.delete(SyncEngine.COMMON) }) }

    /** Files common for all profiles. */
    val common: ProfileFiles get() = FolderFiles(root)

    fun init(filesDir: File) {
        root = File(filesDir, "data")
        // As with bookmarks (Session): what is lost here isn't deleted from other devices.
        val forget = { syncFiles.delete(SyncEngine.COMMON) }
        settingsStore = JsonStore(common, Settings.FILE, onBroken = forget)
        profilesStore = JsonStore(common, Profiles.FILE, onBroken = forget)
        settings = Settings.fromJson(settingsStore.read())
        // Before the first text: the name of the first profile is one.
        L.choose(settings.language)
        if (common.read(Settings.FILE) == null && common.read(Profiles.FILE) == null) Settings.first(L.base).let { if (it != settings) { settings = it; settingsStore.write(it.toJson()) } }
        profiles = Profiles.fromJson(profilesStore.read())
        if (common.read(Profiles.FILE) == null) profilesStore.write(profiles.toJson())
        // What a break in the middle has left.
        for (id in profiles.deleted) if (profiles.of(id) == null) deleteFolder(id)
        for (p in profiles.items) if (!p.isDefault) try {
            ProfileSealing.recover(filesOf(p.id), p.crypto)
        } catch (e: IOException) {
            ErrorReports.report(e, unhandled = false)
        }
    }

    /** The folder of a profile as it is on the disk: for one with a password — only its picture and the encrypted data. */
    fun filesOf(id: String): FolderFiles {
        require(ProfileInfo.isValidId(id)) { "Bad profile id" }
        return FolderFiles(File(root, "profiles/$id"))
    }

    /** Files of the open profile. */
    val files: ProfileFiles get() = open.files

    /** Runs [action] after all writes ordered before it and waits; not from the writer itself. */
    fun <T> inOrder(action: () -> T): T = try {
        writer.submit(Callable { action() }).get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    /** Reads a profile to [show] it; [key] — the private key of one with a password. Takes a while. */
    fun prepare(id: String, key: ByteArray? = null): Session = inOrder {
        OpenTrace.step("writes before it are done")
        val info = profiles.of(id) ?: throw IOException("No such profile")
        val disk = filesOf(id)
        val files = info.crypto?.let { crypto ->
            VaultFiles.open(disk, crypto.publicKey, key ?: throw IOException("The profile is locked")) { delay, action -> writer.schedule(action, delay, TimeUnit.MILLISECONDS) }
        } ?: disk
        OpenTrace.step("files are open")
        Session(id, files, writer, key).also { OpenTrace.step("data are read") }
    }

    /** From now on [next] is the open profile. Returns the former one, to be closed with [close]. Main thread. */
    fun show(next: Session): Session? {
        val start = next.start ?: throw IllegalStateException("Shown twice")
        next.start = null
        val old = session
        session = next
        tabs = start.tabs
        history = start.history
        bookmarks = start.bookmarks
        home = start.home
        siteAnswers = start.answers
        downloads = start.downloads
        otherTabs = start.otherTabs
        saved = start.saved
        recent = start.recent
        val known = tabs.items.map { it.id }.toSet()
        val files = next.files
        // Closed just before the app was.
        writer.execute { for (folder in listOf(TAB_STATES, TAB_SHOTS)) files.list(folder.trimEnd('/')).filter { it.removePrefix(folder) !in known }.forEach(files::delete) }
        // The same with a page whose saving broke off.
        for ((pages, list) in listOf(File(root, SAVED + next.id) to saved, File(root, RECENT + next.id) to recent)) {
            val kept = list.items.map { it.id }.toSet()
            writer.execute { pages.listFiles()?.filter { it.name !in kept }?.forEach { it.deleteRecursively() } }
        }
        changeRecent { it }
        return old
    }

    /** Everything is written; of a profile with a password nothing stays in memory, the key neither. */
    fun close(old: Session) = inOrder { old.close() }

    /** Writes the list at once; couldn't — throws [IOException] and nothing has changed. */
    fun changeProfiles(update: (Profiles) -> Profiles) {
        if (putProfiles(update)) onEdit(false)
    }

    /** What the WebView keeps for [id] goes at the next start of the app, whatever becomes of this one. Nothing the sync should know. Throws [IOException]. */
    fun deleteAtNextStart(id: String) {
        require(ProfileInfo.isValidId(id) && id != ProfileInfo.DEFAULT_ID && profiles.of(id) == null) { "The profile is in use" }
        putProfiles { it.copy(deleted = it.deleted + id) }
    }

    /** [folder] — where the WebView keeps it. */
    fun rememberFolder(id: String, folder: String) { putProfiles { it.keptIn(id, folder) } }

    /** The WebView has written them down, or has nothing of theirs. */
    fun forgetFresh(ids: Set<String>) { putProfiles { it.copy(fresh = it.fresh - ids) } }

    /** The WebView keeps nothing of them any more. */
    fun forgetDeleted(ids: Set<String>) { putProfiles { it.forget(ids) } }

    @Synchronized
    private fun putProfiles(update: (Profiles) -> Profiles): Boolean {
        val new = update(profiles)
        if (new == profiles) return false
        profilesStore.write(new.toJson())
        profiles = new
        return true
    }

    /** What is left of a deleted profile. */
    fun deleteFolder(id: String) {
        require(id != ProfileInfo.DEFAULT_ID && profiles.of(id) == null) { "The profile is in use" }
        filesOf(id).root.deleteRecursively()
        File(root, SAVED + id).deleteRecursively()
        File(root, RECENT + id).deleteRecursively()
    }

    fun change(update: (Settings) -> Settings) {
        settings = update(settings)
        saveSettings()
        onEdit(false)
    }

    private fun saveSettings() {
        settingsSaved = false
        settingsStore.write(settings.toJson().keepingUnknown(settingsStore))
        settingsSaved = true
    }
    @Volatile private var settingsSaved = true

    // What has come from other devices (sync/AppSyncHost).

    /** Not on the main thread. */
    fun syncProfiles(update: (Profiles) -> Profiles) { putProfiles(update) }

    fun syncSettings(update: (Settings) -> Settings) {
        val new = update(settings)
        if (new == settings) return
        settings = new
        saveSettings()
    }

    /** False — the user got there first, or another profile is open: nothing is done. */
    fun syncMain(of: Session, old: PhoneRecords, new: PhoneRecords): Boolean {
        if (session !== of || bookmarks !== old.bookmarks || home !== old.home) return false
        if (new.bookmarks !== old.bookmarks) { bookmarks = new.bookmarks; of.bookmarksSave.put(new.bookmarks::toJson) }
        if (new.home !== old.home) { home = new.home; of.homeSave.put { Home.toJson(new.home) } }
        return true
    }

    fun syncHistory(of: Session, old: List<HistoryEntry>, new: List<HistoryEntry>): Boolean {
        if (session !== of || history !== old) return false
        history = new
        of.historySave.put { History.toJson(new) }
        return true
    }

    fun syncOtherTabs(of: Session, old: OtherTabs, new: OtherTabs): Boolean {
        if (session !== of || otherTabs !== old) return false
        putOtherTabs(new)
        return true
    }

    private fun putOtherTabs(new: OtherTabs) {
        otherTabs = new
        open.otherTabsSave.put(new::toJson)
    }

    /** Asks another device to close its tab; here it is gone at once. */
    fun closeOtherTab(device: String, tab: SharedTab) {
        val new = otherTabs.ask(device, tab, System.currentTimeMillis())
        if (new === otherTabs) return
        putOtherTabs(new)
        onEdit(false)
    }

    /** The sync is off: nobody tells about other devices any more. */
    fun forgetOtherTabs() { if (otherTabs != OtherTabs()) putOtherTabs(OtherTabs()) }

    /** Everything that is synced is on the disk after this; if not, it throws. Not on the main thread. */
    fun save() {
        if (!settingsSaved) saveSettings()
        inOrder { open.save() }
    }

    fun changeTabs(update: (Tabs) -> Tabs) {
        val new = update(tabs)
        if (new == tabs) return
        tabs = new
        open.tabsSave.put(new::toJson)
        onEdit(true)
    }

    /** A tab is closed for good. */
    fun deleteTabFiles(id: String) {
        open.tabStates.remove(id)
        val files = open.files
        writer.execute {
            files.delete(TAB_STATES + id)
            files.delete(TAB_SHOTS + id)
        }
    }

    /** A closed tab is back under another id: its files go along. */
    fun renameTabFiles(old: String, new: String, done: () -> Unit) {
        val files = open.files
        val state = open.tabStates.remove(old)
        if (state != null) open.tabStates[new] = state
        writer.execute {
            (state ?: files.read(TAB_STATES + old))?.let { files.write(TAB_STATES + new, it) }
            files.read(TAB_SHOTS + old)?.let { files.write(TAB_SHOTS + new, it) }
            files.delete(TAB_STATES + old)
            files.delete(TAB_SHOTS + old)
            done()
        }
    }

    /** The picture of a tab's page, WebP. */
    fun saveTabShot(id: String, picture: ByteArray) {
        if (tabs.items.none { it.id == id }) return
        val files = open.files
        writer.execute { files.write(TAB_SHOTS + id, picture) }
    }

    fun tabShot(id: String): ByteArray? = files.read(TAB_SHOTS + id)

    fun changeHome(update: (List<HomeButton>) -> List<HomeButton>) {
        val new = update(home)
        if (new == home) return
        home = new
        open.homeSave.put { Home.toJson(new) }
        onEdit(false)
    }

    fun changeHistory(update: (List<HistoryEntry>) -> List<HistoryEntry>) {
        val new = update(history)
        if (new === history) return
        history = new
        open.historySave.put { History.toJson(new) }
        onEdit(true)
    }

    /** The user deleted it: this doesn't wait for the usual delay. The kept copies of these pages go too. */
    fun deleteHistory(update: (List<HistoryEntry>) -> List<HistoryEntry>) {
        val old = history
        changeHistory(update)
        val left = history.map { it.url }.toSet()
        changeRecent { r -> if (left.isEmpty()) SavedPages() else r.withoutUrls(old.map { it.url }.filterNot(left::contains).toSet()) }
        val save = open.historySave
        writer.execute(save::flush)
    }

    fun changeBookmarks(update: (Bookmarks) -> Bookmarks) {
        val new = update(bookmarks)
        if (new === bookmarks) return
        bookmarks = new
        open.bookmarksSave.put(new::toJson)
        onEdit(false)
    }

    fun changeSiteAnswers(update: (SiteAnswers) -> SiteAnswers) {
        val new = update(siteAnswers)
        if (new == siteAnswers) return
        siteAnswers = new
        open.answersSave.put(new::toJson)
    }

    /** What is no longer in the list is deleted from the disk. */
    fun changeSaved(update: (SavedPages) -> SavedPages) {
        val new = update(saved)
        if (new == saved) return
        val gone = saved.items.map { it.id } - new.items.map { it.id }.toSet()
        saved = new
        open.savedSave.put(new::toJson)
        val folders = gone.map(::savedFolder)
        writer.execute { folders.forEach { it.deleteRecursively() } }
    }

    /** Files of a saved page: not among the profile's, they are too big for a vault; encrypted by themselves. */
    fun savedFolder(id: String): File {
        require(ProfileInfo.isValidId(id)) { "Bad id" }
        return File(root, "$SAVED${open.id}/$id")
    }

    /** The same for pages kept by themselves; old ones make room for new. */
    fun changeRecent(update: (SavedPages) -> SavedPages) {
        val new = update(recent).within(SavedPages.RECENT_SIZE, System.currentTimeMillis() - SavedPages.RECENT_MS)
        if (new == recent) return
        val gone = recent.items.map { it.id } - new.items.map { it.id }.toSet()
        recent = new
        open.recentSave.put(new::toJson)
        val folders = gone.map(::recentFolder)
        writer.execute { folders.forEach { it.deleteRecursively() } }
    }

    fun recentFolder(id: String): File {
        require(ProfileInfo.isValidId(id)) { "Bad id" }
        return File(root, "$RECENT${open.id}/$id")
    }

    fun changeDownloads(update: (List<Download>) -> List<Download>) {
        val new = update(downloads)
        if (new == downloads) return
        downloads = new
        open.downloadsSave.put { Download.listToJson(new) }
    }

    /** The same for any profile without a password: a file started in it may still be on its way. */
    fun changeDownloadsOf(profileId: String, update: (List<Download>) -> List<Download>) {
        if (profileId == open.id) return changeDownloads(update)
        writer.execute {
            if (profiles.of(profileId)?.hasPassword != false) return@execute
            try {
                val store = JsonStore(filesOf(profileId), Download.FILE)
                store.write(Download.listToJson(update(Download.listFromJson(store.read()))))
            } catch (e: IOException) {
                ErrorReports.report(e, unhandled = false)
            }
        }
    }

    /** The WebView's own "back" list of a tab: lets an unloaded tab come back as it was. */
    fun saveTabState(id: String, state: ByteArray) {
        if (tabs.items.none { it.id == id }) return
        val session = open
        session.tabStates[id] = state
        writer.execute { if (session.tabStates[id] === state) session.files.write(TAB_STATES + id, state) }
    }

    /** The kept "back" list doesn't fit what the tab shows any more. */
    fun forgetTabState(id: String) {
        val session = open
        session.tabStates.remove(id)
        writer.execute { session.files.delete(TAB_STATES + id) }
    }

    fun tabState(id: String): ByteArray? = open.tabStates[id] ?: files.read(TAB_STATES + id)

    /** The app goes to the background and may be killed there: write what waits. */
    fun flush() {
        inOrder { open.flush() }
        VaultFiles.retryUnsaved()
    }

    private const val TAB_STATES = "tab-state/"
    private const val TAB_SHOTS = "tab-shots/"
    private const val SAVED = "saved/"
    private const val RECENT = "recent/"

    /** Settings this version doesn't know (a newer build was here) stay in the file. */
    private fun JSONObject.keepingUnknown(store: JsonStore): JSONObject {
        val old = store.read()
        for (key in old.keys()) if (!has(key) && key !in Settings.OPTIONAL) put(key, old.get(key))
        return this
    }
}

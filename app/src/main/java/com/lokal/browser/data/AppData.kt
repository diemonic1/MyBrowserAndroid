package com.lokal.browser.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.errors.ErrorReports
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

/**
 * The app's data (docs/agents/APPDATA.md): common files in `files/data/`, each profile's own in `files/data/profiles/<id>/`.
 * What the screens show is Compose state; change it only through the functions here, on the main thread.
 */
object AppData {
    private lateinit var root: File
    private lateinit var settingsStore: JsonStore
    private lateinit var profilesStore: JsonStore
    private lateinit var tabsSave: DelayedSave
    private lateinit var historySave: DelayedSave
    private lateinit var bookmarksSave: DelayedSave
    private lateinit var homeSave: DelayedSave
    private lateinit var siteAnswersSave: DelayedSave
    private lateinit var downloadsSave: DelayedSave
    /** One thread for all delayed writes, so that they never overtake each other. */
    private val writer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { Thread(it, "app-data") }
    private val tabStates = ConcurrentHashMap<String, ByteArray>()

    var settings by mutableStateOf(Settings())
        private set
    var profiles by mutableStateOf(emptyList<ProfileInfo>())
        private set
    /** The open profile. */
    var profile by mutableStateOf(ProfileInfo(ProfileInfo.DEFAULT_ID, ""))
        private set
    /** Tabs of the open profile. */
    var tabs by mutableStateOf(Tabs())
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
    /** Newest first. How far the running ones are — `downloads/Downloads`. */
    var downloads by mutableStateOf(emptyList<Download>())
        private set

    /** Files common for all profiles. */
    val common: ProfileFiles get() = FolderFiles(root)

    fun init(filesDir: File) {
        root = File(filesDir, "data")
        settingsStore = JsonStore(common, Settings.FILE)
        profilesStore = JsonStore(common, Profiles.FILE)
        settings = Settings.fromJson(settingsStore.read())
        profiles = Profiles.fromJson(profilesStore.read())
        if (common.read(Profiles.FILE) == null) profilesStore.write(Profiles.toJson(profiles))
        openProfile(profiles.first())
    }

    /** Files of a profile without a password. */
    fun filesOf(id: String): ProfileFiles {
        require(ProfileInfo.isValidId(id)) { "Bad profile id" }
        return FolderFiles(File(root, "profiles/$id"))
    }

    private fun openProfile(info: ProfileInfo) {
        profile = info
        val files = filesOf(info.id)
        val tabsStore = JsonStore(files, Tabs.FILE)
        val historyStore = JsonStore(files, History.FILE)
        tabs = Tabs.fromJson(tabsStore.read())
        history = History.fromJson(historyStore.read())
        val bookmarksStore = JsonStore(files, Bookmarks.FILE)
        bookmarks = Bookmarks.fromJson(bookmarksStore.read())
        bookmarksSave = DelayedSave(bookmarksStore, 500, writer)
        val homeStore = JsonStore(files, Home.FILE)
        home = Home.fromJson(homeStore.read())
        homeSave = DelayedSave(homeStore, 1_000, writer)
        tabsSave = DelayedSave(tabsStore, 1_000, writer)
        historySave = DelayedSave(historyStore, 10_000, writer)
        val answersStore = JsonStore(files, SiteAnswers.FILE)
        siteAnswers = SiteAnswers.fromJson(answersStore.read())
        siteAnswersSave = DelayedSave(answersStore, 100, writer)
        val downloadsStore = JsonStore(files, Download.FILE)
        downloads = Download.listFromJson(downloadsStore.read())
        downloadsSave = DelayedSave(downloadsStore, 100, writer)
        val known = tabs.items.map { it.id }.toSet()
        // Closed just before the app was.
        writer.execute { for (folder in listOf(TAB_STATES, TAB_SHOTS)) files.list(folder.trimEnd('/')).filter { it.removePrefix(folder) !in known }.forEach(files::delete) }
    }

    fun change(update: (Settings) -> Settings) {
        settings = update(settings)
        settingsStore.write(settings.toJson().keepingUnknown(settingsStore))
    }

    fun changeTabs(update: (Tabs) -> Tabs) {
        val new = update(tabs)
        if (new == tabs) return
        tabs = new
        tabsSave.put(new::toJson)
    }

    /** A tab is closed for good. */
    fun deleteTabFiles(id: String) {
        tabStates.remove(id)
        val files = filesOf(profile.id)
        writer.execute {
            files.delete(TAB_STATES + id)
            files.delete(TAB_SHOTS + id)
        }
    }

    /** The picture of a tab's page, WebP. */
    fun saveTabShot(id: String, picture: ByteArray) {
        if (tabs.items.none { it.id == id }) return
        val files = filesOf(profile.id)
        writer.execute { files.write(TAB_SHOTS + id, picture) }
    }

    fun tabShot(id: String): ByteArray? = filesOf(profile.id).read(TAB_SHOTS + id)

    fun changeHome(update: (List<HomeButton>) -> List<HomeButton>) {
        val new = update(home)
        if (new == home) return
        home = new
        homeSave.put { Home.toJson(new) }
    }

    fun changeHistory(update: (List<HistoryEntry>) -> List<HistoryEntry>) {
        val new = update(history)
        if (new === history) return
        history = new
        historySave.put { History.toJson(new) }
    }

    /** The user deleted it: this doesn't wait for the usual delay. */
    fun deleteHistory(update: (List<HistoryEntry>) -> List<HistoryEntry>) {
        changeHistory(update)
        val save = historySave
        writer.execute(save::flush)
    }

    fun changeBookmarks(update: (Bookmarks) -> Bookmarks) {
        val new = update(bookmarks)
        if (new === bookmarks) return
        bookmarks = new
        bookmarksSave.put(new::toJson)
    }

    fun changeSiteAnswers(update: (SiteAnswers) -> SiteAnswers) {
        val new = update(siteAnswers)
        if (new == siteAnswers) return
        siteAnswers = new
        siteAnswersSave.put(new::toJson)
    }

    fun changeDownloads(update: (List<Download>) -> List<Download>) {
        val new = update(downloads)
        if (new == downloads) return
        downloads = new
        downloadsSave.put { Download.listToJson(new) }
    }

    /** The WebView's own "back" list of a tab: lets an unloaded tab come back as it was. */
    fun saveTabState(id: String, state: ByteArray) {
        if (tabs.items.none { it.id == id }) return
        tabStates[id] = state
        val files = filesOf(profile.id)
        writer.execute { if (tabStates[id] === state) files.write(TAB_STATES + id, state) }
    }

    fun tabState(id: String): ByteArray? = tabStates[id] ?: filesOf(profile.id).read(TAB_STATES + id)

    /** The app goes to the background and may be killed there: write what waits. */
    fun flush() {
        for (save in listOf(tabsSave, historySave, bookmarksSave, homeSave, siteAnswersSave, downloadsSave)) {
            try {
                save.flush()
            } catch (e: IOException) {
                ErrorReports.report(e, unhandled = false)
            }
        }
    }

    private const val TAB_STATES = "tab-state/"
    private const val TAB_SHOTS = "tab-shots/"

    /** Settings this version doesn't know (a newer build was here) stay in the file. */
    private fun JSONObject.keepingUnknown(store: JsonStore): JSONObject {
        val old = store.read()
        for (key in old.keys()) if (!has(key) && key !in Settings.OPTIONAL) put(key, old.get(key))
        return this
    }
}

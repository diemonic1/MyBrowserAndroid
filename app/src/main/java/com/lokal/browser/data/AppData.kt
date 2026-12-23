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

    fun init(filesDir: File) {
        root = File(filesDir, "data")
        val common = FolderFiles(root)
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
        bookmarks = Bookmarks.fromJson(JsonStore(files, Bookmarks.FILE).read())
        tabsSave = DelayedSave(tabsStore, 1_000, writer)
        historySave = DelayedSave(historyStore, 10_000, writer)
        val known = tabs.items.map { TAB_STATES + it.id }
        writer.execute { (files.list(TAB_STATES.trimEnd('/')) - known.toSet()).forEach(files::delete) }
    }

    fun change(update: (Settings) -> Settings) {
        settings = update(settings)
        settingsStore.write(settings.toJson().keepingUnknown(settingsStore))
    }

    fun changeTabs(update: (Tabs) -> Tabs) {
        val new = update(tabs)
        if (new == tabs) return
        for (id in tabs.items.map { it.id } - new.items.map { it.id }.toSet()) {
            tabStates.remove(id)
            val files = filesOf(profile.id)
            writer.execute { files.delete(TAB_STATES + id) }
        }
        tabs = new
        tabsSave.put(new::toJson)
    }

    fun changeHistory(update: (List<HistoryEntry>) -> List<HistoryEntry>) {
        val new = update(history)
        if (new === history) return
        history = new
        historySave.put { History.toJson(new) }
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
        for (save in listOf(tabsSave, historySave)) {
            try {
                save.flush()
            } catch (e: IOException) {
                ErrorReports.report(e, unhandled = false)
            }
        }
    }

    private const val TAB_STATES = "tab-state/"

    /** Settings this version doesn't know (a newer build was here) stay in the file. */
    private fun JSONObject.keepingUnknown(store: JsonStore): JSONObject {
        val old = store.read()
        for (key in old.keys()) if (!has(key) && key != "ErrorReports") put(key, old.get(key))
        return this
    }
}

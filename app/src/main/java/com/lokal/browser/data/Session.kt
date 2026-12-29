package com.lokal.browser.data

import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.sync.OtherTabs
import com.lokal.browser.sync.SyncEngine
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledExecutorService

/**
 * An open profile: its files, what was read from them and what waits to be written. Reading takes a while, so it is made off
 * the main thread and then shown by [AppData.show].
 */
class Session internal constructor(
    val id: String, val files: ProfileFiles, private val writer: ScheduledExecutorService,
    /** Only of a profile with a password (the sync reads others' files with it); wiped by [close]. */
    val privateKey: ByteArray? = null,
) {
    private val tabsStore = JsonStore(files, Tabs.FILE)
    private val historyStore = historyStore(files)
    private val bookmarksStore = bookmarksStore(files)
    private val homeStore = homeStore(files)
    private val answersStore = JsonStore(files, SiteAnswers.FILE)
    private val savedStore = JsonStore(files, SavedPages.FILE)
    private val recentStore = JsonStore(files, SavedPages.RECENT)
    private val otherTabsStore = JsonStore(files, OtherTabs.FILE)
    private val downloadsStore = JsonStore(files, Download.FILE)

    // As they were when the profile was opened; let go once they are shown.
    internal var start: Start? = Start(
        Tabs.fromJson(tabsStore.read()), History.fromJson(historyStore.read()), Bookmarks.fromJson(bookmarksStore.read()),
        Home.fromJson(homeStore.read()), SiteAnswers.fromJson(answersStore.read()), Download.listFromJson(downloadsStore.read()),
        OtherTabs.fromJson(otherTabsStore.read()), SavedPages.fromJson(savedStore.read()), SavedPages.fromJson(recentStore.read()),
    )

    internal class Start(
        val tabs: Tabs, val history: List<HistoryEntry>, val bookmarks: Bookmarks, val home: List<HomeButton>,
        val answers: SiteAnswers, val downloads: List<Download>, val otherTabs: OtherTabs, val saved: SavedPages, val recent: SavedPages,
    )

    internal val tabsSave = DelayedSave(tabsStore, 1_000, writer)
    internal val historySave = DelayedSave(historyStore, 10_000, writer)
    internal val bookmarksSave = DelayedSave(bookmarksStore, 500, writer)
    internal val homeSave = DelayedSave(homeStore, 1_000, writer)
    internal val answersSave = DelayedSave(answersStore, 100, writer)
    internal val savedSave = DelayedSave(savedStore, 100, writer)
    internal val recentSave = DelayedSave(recentStore, 100, writer)
    internal val downloadsSave = DelayedSave(downloadsStore, 100, writer)

    internal val otherTabsSave = DelayedSave(otherTabsStore, 300, writer)

    /** Files of extensions, by their paths. */
    private val extensionSaves = ConcurrentHashMap<String, DelayedSave>()

    internal fun saveExtension(path: String, make: () -> JSONObject) =
        extensionSaves.getOrPut(path) { DelayedSave(JsonStore(files, path), 300, writer) }.put(make)

    /** Its data in this profile; what waits to be written there isn't written any more. */
    internal fun deleteExtension(id: String) {
        val folder = "ext/$id"
        for ((path, save) in extensionSaves) if (path.startsWith("$folder/")) { save.drop(); extensionSaves.remove(path) }
        writer.execute { files.list(folder).forEach(files::delete) }
    }

    /** Those not yet written. */
    internal val tabStates = ConcurrentHashMap<String, ByteArray>()

    internal fun flush() {
        for (write in listOf<() -> Unit>(tabsSave::flush, historySave::flush, bookmarksSave::flush, homeSave::flush, answersSave::flush, savedSave::flush, recentSave::flush, downloadsSave::flush, otherTabsSave::flush) + extensionSaves.values.map { it::flush } + listOf(files::flush)) {
            try {
                write()
            } catch (e: IOException) {
                ErrorReports.report(e, unhandled = false)
            }
        }
    }

    /** The same for what is synced, but it throws if something can't be written. */
    internal fun save() {
        historySave.flush()
        bookmarksSave.flush()
        homeSave.flush()
        files.flush()
    }

    /** Nothing can be written after this. */
    internal fun close() {
        flush()
        files.close()
        privateKey?.fill(0)
        tabStates.clear()
        start = null
    }

    companion object {
        // A broken file means an empty list, and to the sync that would look like everything deleted: it has to start over too.
        internal fun historyStore(files: ProfileFiles) = JsonStore(files, History.FILE, onBroken = { files.delete(SyncEngine.HISTORY) })
        internal fun bookmarksStore(files: ProfileFiles) = JsonStore(files, Bookmarks.FILE, onBroken = { files.delete(SyncEngine.MAIN) })
        internal fun homeStore(files: ProfileFiles) = JsonStore(files, Home.FILE, onBroken = { files.delete(SyncEngine.MAIN) })
    }
}

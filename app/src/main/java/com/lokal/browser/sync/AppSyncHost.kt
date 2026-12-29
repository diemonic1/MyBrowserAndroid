package com.lokal.browser.sync

import android.os.Handler
import android.os.Looper
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.History
import com.lokal.browser.data.Home
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Session
import com.lokal.browser.ext.ExtensionLibrary
import com.lokal.browser.ext.Extensions
import com.lokal.browser.profiles.ProfileSealing
import com.lokal.browser.ui.Avatars
import com.lokal.browser.web.Browser
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.SiteIcons
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The app's data for [SyncEngine]. The open profile is what the screens show, so it is read and changed on the main thread; a closed one
 * without a password — in its files. [isCancelled] — a profile is about to be closed: from then on nothing here changes.
 */
class AppSyncHost(
    private val isCancelled: () -> Boolean,
    private val massDelete: (ProfileInfo, Int) -> Boolean? = { _, _ -> null },
) : SyncHost {
    private val main = Handler(Looper.getMainLooper())

    override val stateFiles: ProfileFiles get() = AppData.syncFiles

    override fun supports(key: String) = CommonRecords.supports(key)

    /** The main thread itself may be waiting for the pass to end ([SyncHub.cut]): then this gives up. */
    private fun <T> onMain(action: () -> T): T {
        val task = FutureTask(action)
        main.post(task)
        while (true) {
            try {
                return task.get(50, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                if (isCancelled()) { task.cancel(false); throw CancellationException() }
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }

    // ───────────────────────────── common ─────────────────────────────

    override fun captureCommon(blobs: MutableMap<String, () -> ByteArray?>): Map<String, String> {
        val profiles = AppData.profiles
        val map = CommonRecords.capture(AppData.settings, profiles).toMutableMap()
        for (p in profiles.items) {
            val png = AppData.filesOf(p.id).read(ProfileSealing.AVATAR) ?: continue
            val hash = SyncCrypto.hash(png)
            map["avatar/${p.id}"] = "\"b:$hash\""
            blobs[hash] = { png }
        }
        return map + AppData.extensions.capture()
    }

    override fun applyCommon(changes: Map<String, String?>, shared: (key: String) -> String?, blob: (hash: String) -> ByteArray?): Set<String> {
        if (changes.keys.any { key -> key == CommonRecords.TYPED_NAME || CommonRecords.OF_PROFILE.any(key::startsWith) }) AppData.syncProfiles { CommonRecords.applyColors(CommonRecords.apply(it, changes), changes, shared) }
        if (changes.keys.any { it.startsWith("ui/") }) onMain { AppData.syncSettings { CommonRecords.apply(it, changes) } }
        if (changes.keys.any { it.startsWith(ExtensionLibrary.KEY) }) AppData.extensions.apply(changes).let { gone -> main.post { Extensions.sharedChanged(gone) } }
        val profiles = AppData.profiles
        val done = changes.keys.filterTo(HashSet()) { CommonRecords.isDone(profiles, it, changes[it]) }
        for ((key, value) in changes) {
            val id = key.removePrefix("avatar/")
            if (id == key || profiles.of(id) == null || CommonRecords.keeps(key, value, shared)) continue
            val png = value?.let { SyncEngine.hashOf(it)?.let(blob) }
            if (value != null && png == null) { done -= key; continue } // the next time
            AppData.inOrder {
                if (isCancelled()) throw CancellationException()
                AppData.filesOf(id).run { if (png == null) delete(ProfileSealing.AVATAR) else write(ProfileSealing.AVATAR, png) }
            }
            main.post { Avatars.changed(id) }
        }
        return done
    }

    // ───────────────────────────── profiles ─────────────────────────────

    /** The same objects every time: by them the engine knows that the profile is the same. */
    private val closedFiles = HashMap<String, FolderFiles>()
    /** As last read, only during one pass: nobody else changes a closed profile. */
    private val closed = HashMap<String, PhoneRecords>()

    fun passEnded() = closed.clear()

    private fun session(id: String): Session? = AppData.session?.takeIf { it.id == id }

    override fun profiles(): List<ProfileInfo> = AppData.profiles.items

    override fun read(profile: ProfileInfo): ProfileRecords? {
        val id = profile.id
        onMain { session(id)?.let { PhoneRecords(it.files, AppData.bookmarks, AppData.history, AppData.home) } }?.let { return it }
        if (AppData.profiles.of(id)?.hasPassword != false) return null
        return closed.getOrPut(id) {
            val files = closedFiles.getOrPut(id) { AppData.filesOf(id) }
            AppData.inOrder { PhoneRecords(files, Bookmarks.fromJson(Session.bookmarksStore(files).read()), History.fromJson(Session.historyStore(files).read()), Home.fromJson(Session.homeStore(files).read())) }
        }
    }

    override fun commit(profile: ProfileInfo, old: ProfileRecords, new: ProfileRecords, history: Boolean): Boolean {
        val id = profile.id
        old as PhoneRecords
        new as PhoneRecords
        if (closed[id] !== old) return onMain {
            val open = session(id)?.takeIf { it.files === old.files }
            if (open == null) false
            else if (history) AppData.syncHistory(open, old.history, new.history)
            else AppData.syncMain(open, old, new)
        }
        AppData.inOrder {
            // In line with the opening of the profile, which reads it from the disk: either before that or not at all.
            if (isCancelled()) throw CancellationException()
            if (history) Session.historyStore(old.files).write(History.toJson(new.history)) else {
                if (new.bookmarks !== old.bookmarks) Session.bookmarksStore(old.files).write(new.bookmarks.toJson())
                if (new.home !== old.home) Session.homeStore(old.files).write(Home.toJson(new.home))
            }
        }
        closed[id] = new
        return true
    }

    override fun filesChanged(profile: ProfileInfo, paths: List<String>) {
        main.post { if (session(profile.id) != null) paths.toSet().let { SiteIcons.changed(it); BookmarkIcons.changed(it) } }
    }

    override fun flush() = AppData.save()

    override fun privateKey(profileId: String): ByteArray? = session(profileId)?.privateKey?.copyOf()

    override fun tabs(profile: ProfileInfo): List<SharedTab>? =
        onMain { if (session(profile.id) == null) null else AppData.tabs.items }?.map { SharedTab(it.id, it.url, it.title) }

    override fun closeTabs(profile: ProfileInfo, requests: List<CloseRequest>): Int = onMain {
        if (session(profile.id) == null || isCancelled()) 0
        else AppData.tabs.items.filter { t -> requests.any { it.id == t.id && it.url == t.url } }.onEach { Browser.closeAsked(it.id) }.size
    }

    override fun otherTabs(profile: ProfileInfo): OtherTabs? = onMain { if (session(profile.id) == null) null else AppData.otherTabs }

    override fun commitOtherTabs(profile: ProfileInfo, old: OtherTabs, new: OtherTabs): Boolean = onMain {
        val open = session(profile.id)
        open != null && !isCancelled() && AppData.syncOtherTabs(open, old, new)
    }

    override fun confirmMassDelete(profile: ProfileInfo, count: Int): Boolean? = massDelete(profile, count)
}

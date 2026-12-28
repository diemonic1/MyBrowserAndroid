package com.lokal.browser.profiles

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.errors.ErrorReports
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Cookies and storages of sites are kept by the WebView, in its own profile for each of ours (docs/agents/PROFILES.md).
 * The default profile stays in the WebView's default one, where the user has been signed in from the beginning. Main thread only.
 */
@SuppressLint("RequiresFeature")
object WebProfiles {
    /** An old WebView has only one: another profile would share all its cookies, so there it can't be opened. */
    val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    internal fun nameOf(id: String) = "p-$id"

    // [id] everywhere — of the profile the page lives in: of the open one or of the incognito session (data/PageStore), never guessed here.

    /** Right after [web] is created, before anything else is done with it. */
    fun use(web: WebView, id: String) {
        if (id != ProfileInfo.DEFAULT_ID) WebViewCompat.setProfile(web, nameOf(id))
    }

    /** The object itself may be used on any thread. */
    fun cookies(id: String): CookieManager =
        if (id == ProfileInfo.DEFAULT_ID) CookieManager.getInstance() else ProfileStore.getInstance().getOrCreateProfile(nameOf(id)).cookieManager

    /** Storages of sites. */
    fun storage(id: String): WebStorage =
        if (id == ProfileInfo.DEFAULT_ID) WebStorage.getInstance() else ProfileStore.getInstance().getOrCreateProfile(nameOf(id)).webStorage

    /** [client] sees what service workers of the profile's sites load. */
    fun watchWorkers(id: String, client: android.webkit.ServiceWorkerClient) {
        val all = if (id == ProfileInfo.DEFAULT_ID) android.webkit.ServiceWorkerController.getInstance() else ProfileStore.getInstance().getOrCreateProfile(nameOf(id)).serviceWorkerController
        all.setServiceWorkerClient(client)
    }

    /** Creates it, if there is none. Its folder, if it is new and nothing was in it. */
    fun create(id: String): String? {
        val folders = WebFolders(BrowserApp.instance)
        val before = folders.all()
        ProfileStore.getInstance().getOrCreateProfile(nameOf(id))
        return (folders.all() - before).singleOrNull()
    }

    /** Before an ordinary profile is used for the first time in this run: until the WebView has written it down, we remember where it is ([restoreFresh]). */
    fun prepare(id: String) {
        if (id == ProfileInfo.DEFAULT_ID || !supported) return
        val folder = create(id) ?: return
        saving { AppData.rememberFolder(id, folder) }
        watchFresh()
    }

    /** An id for a new profile of the user. The WebView may give it what an app killed too early has left; then that id stays unused, and another is taken. */
    fun newId(): String {
        lateinit var last: String
        repeat(5) {
            last = ProfileInfo.newId()
            val folder = create(last)
            if (folder != null) { made = last to folder; return last }
            // This WebView keeps its profiles in some other way.
            if (WebFolders(BrowserApp.instance).all().isEmpty()) return last
        }
        return last
    }

    /** The last one of [newId]: its folder can be remembered when it is on the list. */
    private var made: Pair<String, String>? = null

    fun created(id: String) {
        val (_, folder) = made?.takeIf { it.first == id } ?: return
        made = null
        saving { AppData.rememberFolder(id, folder) }
        watchFresh()
    }

    /** At the start, after [deleteMarked]: an app killed within some ten seconds after the first opening of a profile. */
    fun restoreFresh() {
        val fresh = AppData.profiles.fresh
        if (fresh.isEmpty() || !supported) return
        val done = WebFolders(BrowserApp.instance).restore(fresh) { ProfileStore.getInstance().getOrCreateProfile(nameOf(it)) }
        if (done.isNotEmpty()) saving { AppData.forgetFresh(done) }
        if (done.size < fresh.size) watchFresh()
    }

    private fun watchFresh() = Handler(Looper.getMainLooper()).postDelayed({
        val folders = WebFolders(BrowserApp.instance)
        val written = AppData.profiles.fresh.filterValues(folders::isListed).keys
        if (written.isNotEmpty()) saving { AppData.forgetFresh(written) }
    }, WRITTEN_MS)

    /**
     * Deletes what is left of deleted profiles and of incognito sessions. The WebView can do it only until a profile has been used in this run of the app,
     * so it is called at the start; what doesn't work now waits for the next one.
     */
    fun deleteMarked() {
        val folders = WebFolders(BrowserApp.instance)
        val marked = AppData.profiles.deletable
        val gone = HashSet<String>()
        // Of incognito: the WebView is deleting them now, but the app may be killed before it has finished.
        val going = HashSet<String>()
        for (id in marked) {
            val known = try { supported && ProfileStore.getInstance().deleteProfile(nameOf(id)) } catch (_: IllegalStateException) { continue }
            val folder = AppData.profiles.folders[id]
            if (known && folder != null) going += id
            else if (known || folder == null || folders.remove(folder)) gone += id
        }
        thread(name = "web folders") { folders.sweep(marked) }
        unmark(gone)
        if (going.isNotEmpty()) Handler(Looper.getMainLooper()).postDelayed({
            unmark(going.filterTo(HashSet()) { id -> AppData.profiles.folders[id].let { it == null || !folders.exists(it) } })
        }, WRITTEN_MS)
    }

    private fun unmark(ids: Set<String>) {
        if (ids.isNotEmpty()) saving { AppData.forgetDeleted(ids) }
    }

    private inline fun saving(action: () -> Unit) {
        try {
            action()
        } catch (e: IOException) {
            ErrorReports.report(e, unhandled = false)
        }
    }

    /** The WebView writes its list of profiles within ten seconds after a change. */
    private const val WRITTEN_MS = 20_000L
}

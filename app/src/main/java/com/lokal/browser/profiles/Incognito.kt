package com.lokal.browser.profiles

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.IncognitoSession
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.Extensions
import com.lokal.browser.web.SiteData
import java.io.File
import java.io.IOException

/**
 * The incognito session (docs/agents/INCOGNITO.md): one for the whole app, it begins with the first tab and ends with the last. WebView has no
 * private mode, so a session lives in a WebView profile of its own. That one is marked for deletion before it is used for the first time:
 * whatever happens to the app, the next start removes it ([WebProfiles.deleteMarked]). Main thread only.
 */
object Incognito {
    var session by mutableStateOf<IncognitoSession?>(null)
        private set

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** The one that goes on, or a new one. Throws [IOException] if it can't be marked: without that it must not begin. The WebView has to have profiles ([WebProfiles.supported]). */
    fun begin(): IncognitoSession {
        session?.let { return it }
        check(WebProfiles.supported) { "No profiles in this WebView" }
        val new = clean()
        ErrorReports.incognito = true
        session = new
        return new
    }

    /** With an empty folder of its own: a new profile of the WebView may get what an app killed too early has left. Those go at the next start, like the session itself. */
    private fun clean(): IncognitoSession {
        lateinit var last: IncognitoSession
        repeat(5) {
            last = IncognitoSession()
            AppData.deleteAtNextStart(last.profile)
            val folder = WebProfiles.create(last.profile) ?: return@repeat
            AppData.rememberFolder(last.profile, folder)
            return last
        }
        // This WebView keeps its profiles in some other way.
        return last
    }

    /** Its pages are already gone. What sites have kept is cleared at once, the profile itself goes at the next start of the app. */
    fun end() {
        val old = session ?: return
        session = null
        old.end()
        Downloads.forgetSession(old.profile)
        Extensions.incognitoEnded()
        File(BrowserApp.instance.cacheDir, PHOTOS).deleteRecursively()
        // After the pages: their WebViews are destroyed in the same queue.
        main.post { erase(old.profile) }
    }

    private fun erase(id: String) {
        val web = WebView(BrowserApp.instance)
        try {
            WebProfiles.use(web, id)
            // Clearing knows no way back: only the profile of this very session, whatever has gone wrong above.
            check(mayErase(WebViewCompat.getProfile(web).name, id, AppData.profiles.items.map { it.id }))
        } catch (e: Exception) {
            web.destroy()
            ErrorReports.incognito = session != null
            return ErrorReports.report(e, unhandled = false)
        }
        SiteData.clear(web, data = true, cache = true) {
            main.post { web.destroy() }
            ErrorReports.incognito = session != null
        }
    }

    internal fun mayErase(webProfile: String, id: String, profiles: List<String>) = IncognitoSession.isId(id) && id !in profiles && webProfile == WebProfiles.nameOf(id)

    /** At the start of the app: files for other programs that a killed app has left. */
    fun cleanFiles(cache: File) = FILES.forEach { File(cache, it).deleteRecursively() }

    /** In the cache: a photo taken for a site; a copied picture of a page (another program may still be asked to paste it, so it waits for the next start). */
    const val PHOTOS = "camera/incognito"
    const val SHOTS = "shots/incognito"
    private val FILES = listOf(PHOTOS, SHOTS)
}

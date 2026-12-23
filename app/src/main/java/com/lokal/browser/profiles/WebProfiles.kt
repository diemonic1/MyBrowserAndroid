package com.lokal.browser.profiles

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.errors.ErrorReports
import java.io.IOException

/**
 * Cookies and storages of sites are kept by the WebView, in its own profile for each of ours (docs/agents/PROFILES.md).
 * The default profile stays in the WebView's default one, where the user has been signed in from the beginning. Main thread only.
 */
@SuppressLint("RequiresFeature")
object WebProfiles {
    /** An old WebView has only one: another profile would share all its cookies, so there it can't be opened. */
    val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    private fun nameOf(id: String) = "p-$id"

    /** Right after [web] is created, before anything else is done with it. */
    fun use(web: WebView, id: String = AppData.profile.id) {
        if (id != ProfileInfo.DEFAULT_ID) WebViewCompat.setProfile(web, nameOf(id))
    }

    /** Of the open profile. */
    val cookies: CookieManager get() = AppData.profile.id.let { id ->
        if (id == ProfileInfo.DEFAULT_ID) CookieManager.getInstance() else ProfileStore.getInstance().getOrCreateProfile(nameOf(id)).cookieManager
    }

    /** Storages of sites of the open profile. */
    val storage: WebStorage get() = AppData.profile.id.let { id ->
        if (id == ProfileInfo.DEFAULT_ID) WebStorage.getInstance() else ProfileStore.getInstance().getOrCreateProfile(nameOf(id)).webStorage
    }

    /** [client] sees what service workers of the open profile's sites load. */
    fun watchWorkers(client: android.webkit.ServiceWorkerClient) {
        val id = AppData.profile.id
        val all = if (id == ProfileInfo.DEFAULT_ID) android.webkit.ServiceWorkerController.getInstance() else ProfileStore.getInstance().getOrCreateProfile(nameOf(id)).serviceWorkerController
        all.setServiceWorkerClient(client)
    }

    /**
     * Deletes what is left of deleted profiles. The WebView can do it only until a profile has been used in this run of the app,
     * so it is called at the start; what doesn't work now waits for the next one.
     */
    fun deleteMarked() {
        val marked = AppData.profiles.deleted
        if (marked.isEmpty()) return
        val gone = marked.filter { id ->
            try {
                if (supported) ProfileStore.getInstance().deleteProfile(nameOf(id))
                true
            } catch (_: IllegalStateException) {
                false
            }
        }
        try {
            AppData.changeProfiles { it.copy(deleted = it.deleted - gone.toSet()) }
        } catch (e: IOException) {
            ErrorReports.report(e, unhandled = false)
        }
    }
}

package com.lokal.browser.web

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** What sites keep on the phone, of one WebView profile. */
object SiteData {
    /**
     * Clears the data of the profile [web] belongs to; nothing of other profiles is touched. [data] — cookies, storages, service workers (the
     * cache goes with them), [cache] — downloaded pages and pictures. Main thread; [done] is called there too.
     */
    @SuppressLint("RequiresFeature")
    fun clear(web: WebView, data: Boolean, cache: Boolean, done: () -> Unit) {
        if (cache || data) web.clearCache(true)
        if (!data) return done()
        val profile = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) WebViewCompat.getProfile(web) else null
        val storage = profile?.webStorage ?: WebStorage.getInstance()
        val cookies = profile?.cookieManager ?: CookieManager.getInstance()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) return WebStorageCompat.deleteBrowsingData(storage) { done() }
        storage.deleteAllData()
        cookies.removeAllCookies {
            cookies.flush()
            done()
        }
    }
}

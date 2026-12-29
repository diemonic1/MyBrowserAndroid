package com.lokal.browser

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import com.lokal.browser.data.AppData
import com.lokal.browser.web.SiteData

/**
 * `adb shell am start -n com.daemonic.myBrowser/com.lokal.browser.TestSiteDataActivity`, the answer — `adb logcat -d -s MBCheck`: clearing the data of sites is checked on
 * a WebView profile of its own, the user's one must stay as it was. After a restart of the app `--ez delete true` removes that profile;
 * `--es name p-<id>` — what is left in the WebView of a profile that a check has made, if the data were put back before the app removed it.
 */
class TestSiteDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("delete", false)) {
            val name = intent.getStringExtra("name") ?: PROFILE
            // Only what no profile of the app stands behind.
            if (name != PROFILE && (!name.startsWith("p-") || AppData.profiles.items.any { "p-${it.id}" == name })) Log.w(TAG, "it is in use")
            else Log.i(TAG, "deleted: ${ProfileStore.getInstance().deleteProfile(name)}")
            return finish()
        }
        val web = WebView(this)
        WebViewCompat.setProfile(web, PROFILE)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        val cookies = WebViewCompat.getProfile(web).cookieManager
        val users = CookieManager.getInstance()
        cookies.setCookie(SITE, "check=1")
        users.setCookie(SITE, "check=1")
        look(web, "if(!localStorage.x)localStorage.x='1'") { before ->
            Log.i(TAG, "before: cookie=${cookies.getCookie(SITE)} storage=$before")
            SiteData.clear(web, data = true, cache = true) {
                look(web, "") { after ->
                    Log.i(TAG, "after: cookie=${cookies.getCookie(SITE)} storage=$after; the user's cookie=${users.getCookie(SITE)}")
                    users.setCookie(SITE, "check=; Max-Age=0")
                    web.destroy()
                    finish()
                }
            }
        }
    }

    /** Nothing is loaded from the network: the page is ours, only its address is [SITE]. */
    private fun look(web: WebView, script: String, done: (String) -> Unit) {
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) = view.evaluateJavascript("$script;String(localStorage.x)", done)
        }
        web.loadDataWithBaseURL(SITE, "<p>", "text/html", "utf-8", null)
    }

    private companion object {
        const val TAG = "MBCheck"
        const val PROFILE = "check"
        const val SITE = "https://check.invalid/"
    }
}

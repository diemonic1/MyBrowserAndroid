package com.lokal.browser

import android.app.Activity
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.webkit.ProfileStore
import com.lokal.browser.data.AppData
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.ui.Screen
import com.lokal.browser.ui.Ui
import com.lokal.browser.ui.closeTab
import com.lokal.browser.ui.showTab
import com.lokal.browser.web.Browser

/**
 * The incognito session over adb while it has no buttons (docs/agents/INCOGNITO.md): `am start -n <package>/com.lokal.browser.TestIncognitoActivity
 * --es do <command> --es arg <value>`, answers — `adb logcat -d -s MBCheck`. Commands are at [run]. MainActivity must be running.
 * What changes profiles works only in the separate app `com.daemonic.myBrowser.probe`: in the user's one it would reach their cloud.
 */
class TestIncognitoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        run(intent.getStringExtra("do").orEmpty(), intent.getStringExtra("arg").orEmpty())
    }

    private val isProbe get() = packageName.endsWith(".probe")

    private fun run(command: String, arg: String) {
        val tabs = Incognito.session?.tabs?.items.orEmpty()
        when (command) {
            "open" -> { if (Browser.openTab(arg, incognito = true)) Ui.open(Screen.Page) }
            // From the page on the screen.
            "from" -> { if (Browser.openTab(arg, Browser.current?.tabId)) Ui.open(Screen.Page) }
            // As "Open in incognito" of the menu of a link will do.
            "away" -> { if (Browser.openTab(arg, Browser.current?.tabId, incognito = true)) Ui.open(Screen.Page) }
            "show" -> tabs.getOrNull(arg.toInt())?.let { showTab(it.id) }
            "close" -> tabs.getOrNull(arg.toInt())?.let { closeTab(it.id) }
            "closeall" -> { Browser.closeIncognito(); Ui.nav = Ui.nav.withoutPage() }
            "undo" -> Browser.undoClosing()
            "forget" -> Browser.forgetClosed()
            // As when the system is short of memory.
            "low" -> Browser.onLowMemory()
            // What the page says: the value of an expression.
            "js" -> Browser.current?.web?.evaluateJavascript(arg) { Log.i(TAG, "js $it") }
            "download" -> Browser.current?.let { Downloads.start(listOf(Downloads.Offer(arg, it.url, null, "", null, store = it.store))) }
            "crash" -> Process.killProcess(Process.myPid())
            "throw" -> throw IllegalStateException("incognito check")
            // What is in the clipboard and whether it is marked as sensitive. Another window has to be on the screen: Android shows it only to that app.
            "clip" -> if (isProbe) android.os.Handler(mainLooper).postDelayed({
                val clip = getSystemService(android.content.ClipboardManager::class.java).primaryClip
                Log.i(TAG, "clip ${clip?.getItemAt(0)?.text} html=${clip?.getItemAt(0)?.htmlText} extras=${clip?.description?.extras?.keySet()}")
            }, 500)
            "create" -> if (isProbe) ProfileManager.create(arg)
            "profile" -> if (isProbe) AppData.profiles.items.getOrNull(arg.toInt())?.let { ProfileManager.switchTo(it.id) }
        }
        if (command != "throw") state(command)
    }

    /** Addresses aren't logged: a log is one of the places where nothing of incognito may stay. */
    private fun state(command: String) {
        val s = Incognito.session
        Log.i(
            TAG,
            "$command: session=${s?.profile} tabs=${s?.tabs?.items?.map { t -> "${if (Browser.pageOf(t.id) != null) "live" else "asleep"}/state ${s.tabState(t.id)?.size}/shot ${s.tabShot(t.id)?.size}/icon ${s.iconOf(t) != null}" }}" +
                " current=${Browser.current?.incognito} closed=${Browser.closed.size} downloads=${Downloads.incognito.map { "${it.state} ${it.error.orEmpty()}" }}/${AppData.downloads.size}" +
                " profile tabs=${AppData.tabs.items.size} history=${AppData.history.size} open=${AppData.profile.id} marked=${AppData.profiles.deleted}" +
                " web profiles=${if (WebProfiles.supported) ProfileStore.getInstance().allProfileNames else null}",
        )
    }

    private companion object { const val TAG = "MBCheck" }
}

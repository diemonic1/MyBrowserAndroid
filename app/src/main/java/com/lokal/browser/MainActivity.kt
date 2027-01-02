package com.lokal.browser

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import com.lokal.browser.data.AppData
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.ui.App
import com.lokal.browser.ui.Screen
import com.lokal.browser.ui.Ui
import com.lokal.browser.ui.VideoWindow
import com.lokal.browser.ui.connectBrowser
import com.lokal.browser.ui.endIncognito
import com.lokal.browser.ui.openFromOutside
import com.lokal.browser.updates.Updates
import com.lokal.browser.web.Browser
import com.lokal.browser.web.Eco
import com.lokal.browser.web.SystemAsk
import com.lokal.browser.web.isWebUrl

class MainActivity : ComponentActivity() {
    private val video by lazy { VideoWindow(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light icons in the system bars: the app is always dark.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        ProfileManager.finishClosing()
        SystemAsk.attach(this)
        Browser.attach(this)
        Extensions.context = this
        connectBrowser()
        video.attach()
        // Not when the same activity comes back or is opened from the list of recent apps: that link was already opened.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) open(intent)
        setContent {
            LaunchedEffect(Eco.isOn) { Eco.applyTo(window) }
            App()
        }
        Updates.onStart()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // May come before onStart.
        ProfileManager.lockIfTime()
        open(intent)
    }

    private fun open(intent: Intent) {
        if (intent.action == OPEN_DOWNLOADS) return Ui.open(Screen.Downloads)
        val address = intent.dataString
        if (intent.action == Intent.ACTION_VIEW && isWebUrl(address)) openFromOutside(address!!)
    }

    override fun onStart() {
        super.onStart()
        // First of all: a profile with a password may have been away for too long.
        ProfileManager.onForeground()
        Browser.onStart()
        Extensions.onStart()
        SyncHub.onForeground()
    }

    override fun onResume() {
        super.onResume()
        // 12 or 24 hours: the phone doesn't tell of this change.
        L.systemChanged()
        SyncHub.onResume()
        // Only for the list of recent apps (see onPause): screenshots are allowed.
        if (Build.VERSION.SDK_INT < 33) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onPause() {
        super.onPause()
        SyncHub.onPause()
        // The app may be killed later, and its window is gone by onStop.
        Browser.snapshot()
        if (Build.VERSION.SDK_INT < 33 && Ui.isPrivate) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        video.onLeave()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        video.onChanged(isInPictureInPictureMode)
    }

    override fun onStop() {
        super.onStop()
        // The previous activity stops later than the new one starts: its word must not put out the new one's page.
        if (Browser.isIn(this)) {
            Browser.onStop()
            Extensions.onStop()
            ProfileManager.onBackground()
            // After the edits are on the disk.
            SyncHub.onBackground()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        video.detach()
        // The app is closed, though its process may live on for a download.
        if (isFinishing && Browser.isIn(this)) {
            endIncognito()
            ProfileManager.lockWhenSent()
        }
        Browser.detach(this)
        if (Extensions.context === this) { Extensions.closeWindow(); Extensions.context = null }
    }

    companion object {
        const val OPEN_DOWNLOADS = "com.lokal.browser.OPEN_DOWNLOADS"
    }
}

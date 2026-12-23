package com.lokal.browser

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lokal.browser.ui.App
import com.lokal.browser.ui.Screen
import com.lokal.browser.ui.Ui
import com.lokal.browser.ui.connectBrowser
import com.lokal.browser.ui.openFromOutside
import com.lokal.browser.web.Browser
import com.lokal.browser.web.SystemAsk
import com.lokal.browser.web.isWebUrl

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light icons in the system bars: the app is always dark.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        SystemAsk.attach(this)
        Browser.attach(this)
        connectBrowser()
        // Not when the same activity comes back or is opened from the list of recent apps: that link was already opened.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) open(intent)
        setContent { App() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        if (intent.action == OPEN_DOWNLOADS) return Ui.open(Screen.Downloads)
        val address = intent.dataString
        if (intent.action == Intent.ACTION_VIEW && isWebUrl(address)) openFromOutside(address!!)
    }

    override fun onStart() {
        super.onStart()
        Browser.onStart()
    }

    override fun onPause() {
        super.onPause()
        // The app may be killed later, and its window is gone by onStop.
        Browser.snapshot()
    }

    override fun onStop() {
        super.onStop()
        // The previous activity stops later than the new one starts: its word must not put out the new one's page.
        if (Browser.isIn(this)) Browser.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        Browser.detach(this)
    }

    companion object {
        const val OPEN_DOWNLOADS = "com.lokal.browser.OPEN_DOWNLOADS"
    }
}

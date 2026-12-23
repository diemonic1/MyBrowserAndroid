package com.lokal.browser

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lokal.browser.ui.App
import com.lokal.browser.ui.connectBrowser
import com.lokal.browser.web.Browser

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light icons in the system bars: the app is always dark.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        Browser.attach(this)
        connectBrowser()
        setContent { App() }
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
        Browser.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        Browser.detach(this)
    }
}

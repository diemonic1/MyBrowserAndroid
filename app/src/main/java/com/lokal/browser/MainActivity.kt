package com.lokal.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.lokal.browser.web.BrowserIdentity

private const val HOME_URL = "https://www.google.com/"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light icons in the system bars: they are drawn over the dark window background.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent { BrowserScreen() }
    }
}

@Composable
private fun BrowserScreen() {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    // "Back" goes through the page history; on the first page it leaves the app as usual.
    BackHandler(enabled = canGoBack) { webView?.goBack() }

    AndroidView(
        // Keeps the page clear of the system bars, the camera cutout and the keyboard.
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        factory = { context ->
            createWebView(context, onHistoryChanged = { canGoBack = it }).also {
                webView = it
                it.loadUrl(HOME_URL)
            }
        },
        onRelease = { it.destroy() },
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(context: Context, onHistoryChanged: (canGoBack: Boolean) -> Unit) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    BrowserIdentity.apply(this)
    webViewClient = object : WebViewClient() {
        // Web links open here; intent://, market:// and the like are ignored: WebView can't open them.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.url.scheme !in setOf("http", "https")

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) =
            onHistoryChanged(view.canGoBack())
    }
}

package com.lokal.browser.ui

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.lokal.browser.data.AppData
import com.lokal.browser.data.TabState
import com.lokal.browser.data.Tabs
import com.lokal.browser.web.BrowserIdentity
import com.lokal.browser.web.shortAddress

private const val START_URL = "https://www.google.com/"
private const val ONLY_TAB = "stub"

/** Until stage 2 there is one tab and it opens Google. */
fun openStartPage() {
    if (AppData.tabs.items.isEmpty()) AppData.changeTabs { Tabs(listOf(TabState(ONLY_TAB, START_URL, "Google")), ONLY_TAB) }
    Ui.open(Screen.Page)
}

/** A page with the panel under it. Real tabs, the address field and the hiding panel are stage 2. */
@Composable
fun PageScreen(visible: Boolean) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    val tab = AppData.tabs.items.firstOrNull() ?: return

    // First through the page's history, then to the main screen; the tab stays.
    BackHandler(enabled = visible && canGoBack) { webView?.goBack() }

    Column(Modifier.fillMaxSize().background(Lk.bg).statusBarsPadding().imePadding()) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { context ->
                createWebView(context) { view ->
                    canGoBack = view.canGoBack()
                    val url = view.url ?: return@createWebView
                    AppData.changeTabs { t -> t.copy(items = t.items.map { it.copy(url = url, title = view.title.orEmpty()) }) }
                }.also {
                    webView = it
                    it.loadUrl(tab.url)
                }
            },
            onRelease = { it.destroy() },
        )
        BottomPanel(
            address = shortAddress(tab.url), leftIcon = Lucide.RefreshCw, leftLabel = "Обновить",
            onLeft = { webView?.reload() }, onField = ::notReady,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(context: Context, onHistoryChanged: (WebView) -> Unit) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    BrowserIdentity.apply(this)
    webViewClient = object : WebViewClient() {
        // Web links open here; intent://, market:// and the like are ignored: WebView can't open them.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.url.scheme !in setOf("http", "https")

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = onHistoryChanged(view)
    }
}

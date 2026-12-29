package com.lokal.browser

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lokal.browser.data.OpenProfile
import com.lokal.browser.ui.Lk
import com.lokal.browser.ui.SiteIcon
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.Browser
import com.lokal.browser.web.Page
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.reflect.Proxy

/**
 * `am start -S -n com.daemonic.myBrowser/com.lokal.browser.TestIconsActivity --es urls "https://… https://…"`: opens the pages one after another, outside tabs and history,
 * and shows what icon each has then. The icons are kept in the profile as after an ordinary visit. The log — `logcat -s TestIcons`.
 */
class TestIconsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val urls = intent.getStringExtra("urls").orEmpty().split(' ').filter { it.isNotEmpty() }
        setContent { Column(Modifier.fillMaxSize().background(Lk.bg).safeDrawingPadding()) { for (url in urls) SiteIcon(url, url, 96.dp) } }
        val events = Proxy.newProxyInstance(classLoader, arrayOf(Page.Events::class.java)) { _, method, args ->
            when (method.name) {
                "onIcon" -> (args[2] as Bitmap).let { Log.i("TestIcons", "${args[1]} gives ${it.width}"); Browser.onIcon(args[0] as Page, args[1] as String, it) }
                "onIconAddress" -> { Log.i("TestIcons", "big ${args[1]}"); Browser.onIconAddress(args[0] as Page, args[1] as String) }
            }
            if (method.returnType == Boolean::class.java) false else null
        } as Page.Events
        MainScope().launch {
            for (url in urls) BookmarkIcons.request(url, fetch = false)
            for (url in urls) {
                val page = Page(this@TestIconsActivity, "test-icons", null, false, OpenProfile, events)
                page.load(url)
                delay(4000)
                page.close()
                page.web.destroy()
            }
            for (url in urls) Log.i("TestIcons", "$url has ${BookmarkIcons.of(url)?.width}, file ${BookmarkIcons.path(url)}")
            Log.i("TestIcons", "DONE")
        }
    }
}

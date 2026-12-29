package com.lokal.browser

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import com.lokal.browser.data.OpenProfile
import com.lokal.browser.ui.NavStack
import com.lokal.browser.ui.PageScreen
import com.lokal.browser.ui.PageShotView
import com.lokal.browser.ui.Screen
import com.lokal.browser.ui.Ui
import com.lokal.browser.ui.takePageShot
import com.lokal.browser.web.Browser
import com.lokal.browser.web.BrowserWebView
import com.lokal.browser.web.Page
import com.lokal.browser.web.PageShooter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.lang.reflect.Proxy

/**
 * The picture of a whole page on pages of our own, outside the user's tabs, also over a locked screen: `am start -S -n com.diemonic.myBrowser/com.lokal.browser.TestShotActivity`,
 * `--es url https://…` — a site instead. The log — `logcat -s TestShot`, the pictures — `cache/test-shots/` (take them by `run-as`).
 * `--ez screen true` — the real screen of a page (belonging to no tab), pictured as from the menu.
 */
class TestShotActivity : ComponentActivity() {
    private lateinit var web: BrowserWebView
    private var loaded = CompletableDeferred<Unit>()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (intent.getBooleanExtra("screen", false)) return screen()
        web = BrowserWebView(this)
        setContentView(FrameLayout(this).apply { addView(web) })
        web.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; useWideViewPort = true; loadWithOverviewMode = true }
        web.webViewClient = object : WebViewClient() { override fun onPageFinished(view: WebView, url: String) { loaded.complete(Unit) } }
        val url = intent.getStringExtra("url")
        MainScope().launch {
            try {
                if (url != null) shoot("site", 6000) { web.loadUrl(url) }
                else for ((name, page) in PAGES) shoot(name, 700) { web.loadDataWithBaseURL("https://test.invalid/$name", page, "text/html", "utf-8", null) }
            } catch (e: Throwable) { Log.i(TAG, "FAILED", e) }
            Log.i(TAG, "DONE")
        }
    }

    private fun screen() {
        enableEdgeToEdge()
        Browser.attach(this)
        Ui.nav = NavStack().open(Screen.Page)
        val events = Proxy.newProxyInstance(classLoader, arrayOf(Page.Events::class.java)) { _, method, _ -> if (method.returnType == Boolean::class.java) false else null } as Page.Events
        val page = Page(this, "test-shot", null, false, OpenProfile, events)
        web = page.web
        setContent {
            Box {
                PageScreen(page, visible = true, drawn = true)
                Ui.shot?.let { PageShotView(it) { Ui.shot = null } }
            }
        }
        web.loadDataWithBaseURL("https://test.invalid/feed", PAGES["feed"]!!, "text/html", "utf-8", null)
        MainScope().launch {
            delay(1500)
            web.evaluateJavascript("scrollTo(0,2500)", null)
            delay(700)
            Log.i(TAG, "screen before ${web.height} panel ${page.panelShown} ${state()}")
            val from = System.currentTimeMillis()
            takePageShot(page, this@TestShotActivity)
            while (page.shooting) { Log.i(TAG, "cover ${page.cover != null}"); delay(150) }
            Log.i(TAG, "screen ${System.currentTimeMillis() - from}ms shot ${Ui.shot?.run { "${width}x$height" }} after ${web.height} panel ${page.panelShown} ${state()}")
            Log.i(TAG, "DONE")
        }
    }

    override fun onDestroy() {
        Browser.detach(this)
        super.onDestroy()
    }

    private suspend fun shoot(name: String, wait: Long, open: () -> Unit) {
        loaded = CompletableDeferred()
        open()
        loaded.await()
        delay(wait)
        web.evaluateJavascript("(window.b||window).scrollTo(0,2500)", null)
        delay(500)
        val before = state()
        val from = System.currentTimeMillis()
        val shot = PageShooter.take(web)
        val took = System.currentTimeMillis() - from
        val file = File(cacheDir, "test-shots").apply { mkdirs() }.resolve("$name.png")
        val packing = System.currentTimeMillis()
        file.outputStream().buffered(1 shl 16).use(shot::writePng)
        Log.i(TAG, "$name ${shot.width}x${shot.height} cut=${shot.cut} ${took}ms, png ${System.currentTimeMillis() - packing}ms ${file.length() / 1024}KB\n  before $before\n  after  ${state()}")
        shot.bands.forEach(Bitmap::recycle)
    }

    private suspend fun state(): String {
        delay(300)
        val answer = CompletableDeferred<String>()
        web.evaluateJavascript("JSON.stringify({y:Math.round(scrollY),by:(window.b||{}).scrollTop,h:document.documentElement.scrollHeight,ih:innerHeight,adds:window.adds,styles:document.querySelectorAll('[style*=important]').length})") { answer.complete(it) }
        return answer.await()
    }

    private companion object {
        const val TAG = "TestShot"
        fun rows(count: Int) = (0 until count).joinToString("") { "<div style='height:100px;background:hsl(${it * 7},70%,60%)'>$it</div>" }
        const val HEAD = "<!doctype html><meta name=viewport content='width=device-width'><body style='margin:0'><script>var adds=0</script>"
        const val BARS = "<div style='position:sticky;top:0;height:50px;background:#000;color:#fff'>HEADER</div><div style='position:fixed;bottom:0;right:0;width:100px;height:60px;background:red'>FIXED</div>"
        fun feed(box: String) = "<script>function add(){adds++;for(let i=0;i<20;i++){const d=document.createElement('div');d.style.height='100px';d.textContent='new';$box.append(d)}$box.append(e)}" +
            "const e=document.createElement('i');e.textContent='.';$box.append(e);new IntersectionObserver(x=>{if(x[0].isIntersecting)add()}).observe(e)</script>"
        val PAGES = mapOf(
            "feed" to "$HEAD$BARS${rows(60)}${feed("document.body")}",
            "screens" to "$HEAD$BARS<div style='height:100vh;background:#fc0'>100VH</div><div style='min-height:50vh;background:#0cf'>50VH</div>${rows(40)}",
            "inner" to "$HEAD<div style='display:flex;flex-direction:column;height:100vh'><div style='height:50px'>TOP</div><div id=b style='flex:1;overflow:auto'>${rows(60)}</div><div style='height:40px;background:red'>BOTTOM</div></div>${feed("b")}",
            "long" to "$HEAD$BARS${rows(600)}",
        )
    }
}

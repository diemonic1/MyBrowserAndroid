package com.lokal.browser.web

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.webkit.WebView
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A picture of a whole page, cut into [bands] from top to bottom: a phone can't show one that is higher than 16384. [cut] — only the beginning of a very long page. */
class PageShot(val bands: List<Bitmap>, val width: Int, val height: Int, val cut: Boolean, taken: Date = Date()) {
    /** A copy of it on the disk goes at the next start of the app. */
    var incognito = false

    /** As on the PC: by the time it was taken. */
    val fileName: String = SimpleDateFormat("dd.MM.yyyy' - 'HH'h'mm'm'ss's'", Locale.ROOT).format(taken) + ".png"

    fun writePng(out: OutputStream) {
        PngWriter(out, width, height).use { png ->
            val row = IntArray(width)
            for (band in bands) for (y in 0 until band.height) {
                band.getPixels(row, 0, width, 0, y, width, 1)
                png.row(row)
            }
        }
    }
}

/** How much of a page gets into the picture and how much smaller it is made. */
internal data class ShotPlan(val source: Int, val scale: Float, val width: Int, val height: Int, val cut: Boolean) {
    companion object {
        /** CSS pixels, as on the PC. */
        const val MAX_PAGE = 50_000
        /** Higher pictures don't open in many programs. */
        const val MAX_HEIGHT = 65_000
        /** Four bytes each in memory. */
        const val MAX_PIXELS = 40_000_000

        /** [width] and [height] of the page in pixels of the screen, [density] of them in a CSS one. */
        fun of(width: Int, height: Int, density: Float): ShotPlan {
            val source = min(height, (MAX_PAGE * density).toInt()).coerceAtLeast(1)
            val scale = min(1f, min(MAX_HEIGHT / source.toFloat(), sqrt(MAX_PIXELS / (width.toFloat() * source))))
            return ShotPlan(source, scale, (width * scale).toInt().coerceAtLeast(1), (source * scale).toInt().coerceAtLeast(1), source < height)
        }
    }
}

/**
 * The picture of everything the page has loaded, without scrolling it (docs/agents/PAGE_MENU.md): for a moment the view becomes as high
 * as the page and draws itself. The page must be on the screen; the caller covers it meanwhile. Main thread only.
 */
object PageShooter {
    private const val BAND = 1024

    suspend fun take(web: BrowserWebView): PageShot {
        val info = JSONObject(web.ask(BEFORE) as? String ?: error("The page doesn't answer"))
        val scale = web.width / info.getDouble("width").toFloat()
        val old = web.height
        val full = if (info.getBoolean("inner")) old + ceil(info.getDouble("more") * scale).toInt() else maxOf(old, web.contentRange)
        val plan = ShotPlan.of(web.width, full, scale)
        val bars = web.isVerticalScrollBarEnabled
        try {
            web.isVerticalScrollBarEnabled = false
            if (plan.source > old) {
                web.stretch(plan.source)
                val want = plan.source / scale * 0.95
                val till = SystemClock.uptimeMillis() + 1500
                while ((web.ask("innerHeight") as? Number)?.toDouble().let { it == null || it < want } && SystemClock.uptimeMillis() < till) delay(16)
                web.ask("__mbShot.pin()")
                web.drawn()
            }
            return PageShot(draw(web, plan), plan.width, plan.height, plan.cut)
        } finally {
            withContext(NonCancellable) {
                web.stretch(0)
                val till = SystemClock.uptimeMillis() + 1000
                while (web.height != old && SystemClock.uptimeMillis() < till) delay(16)
                val seen = old / scale * 1.05
                while ((web.ask("innerHeight") as? Number)?.toDouble().let { it != null && it > seen } && SystemClock.uptimeMillis() < till) delay(16)
                web.ask("__mbShot.back()")
                web.drawn()
                web.isVerticalScrollBarEnabled = bars
            }
        }
    }

    private fun draw(web: WebView, plan: ShotPlan): List<Bitmap> {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        // The engine draws by squares, and on a reduced canvas light seams are left between them: first in full size, then smaller.
        val large = if (plan.scale == 1f) null else Bitmap.createBitmap(web.width, ceil(BAND / plan.scale).toInt() + 2, Bitmap.Config.ARGB_8888)
        return (0 until plan.height step BAND).map { top ->
            val band = Bitmap.createBitmap(plan.width, min(BAND, plan.height - top), Bitmap.Config.ARGB_8888)
            val from = (top / plan.scale).toInt()
            Canvas(large ?: band).run {
                drawColor(Color.WHITE)
                translate(-web.scrollX.toFloat(), -(web.scrollY + from).toFloat())
                web.draw(this)
            }
            if (large != null) Canvas(band).drawBitmap(large, Matrix().apply { setTranslate(0f, from - top / plan.scale); postScale(plan.scale, plan.scale) }, paint)
            band
        }
    }

    /** What the script gives; null — nothing or no answer. */
    private suspend fun WebView.ask(script: String): Any? = withTimeoutOrNull(3000) {
        val text = suspendCancellableCoroutine { go -> evaluateJavascript(script) { if (go.isActive) go.resume(it) } }
        org.json.JSONTokener(text ?: "null").nextValue().takeIf { it != JSONObject.NULL }
    }

    /** Until what the page is now is ready to be drawn. */
    private suspend fun WebView.drawn() {
        withTimeoutOrNull(1500) {
            suspendCancellableCoroutine { go ->
                postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) { if (go.isActive) go.resume(Unit) }
                })
            }
        }
        delay(50)
    }

    /**
     * What scrolls — the document or, if it isn't longer than the screen, the biggest block in it (mail, chats), as on the PC. In a high window blocks
     * as high as the screen (`100vh`) grow with it, so `pin` gives everything that grew its height back; only the block that scrolls stays high. A page longer than
     * the limit still scrolls: it goes to its beginning.
     */
    private const val BEFORE = """(()=>{
const doc=document.scrollingElement||document.documentElement;let box=doc;
if(doc.scrollHeight<=innerHeight+40){let best=innerWidth*innerHeight*.3;
for(const x of document.querySelectorAll('body *')){if(x.scrollHeight<=x.clientHeight+40||!x.clientHeight)continue;
const area=x.clientWidth*x.clientHeight;if(area>best&&/auto|scroll|overlay/.test(getComputedStyle(x).overflowY)){best=area;box=x}}}
const inner=box!==doc,left=box.scrollLeft,top=box.scrollTop,pinned=[],all=[];
for(const x of document.querySelectorAll('*'))if(x.offsetHeight)all.push([x,x.offsetHeight]);
window.__mbShot={
pin(){box.scrollTo({left,top:0,behavior:'instant'});const grown=all.filter(([x,h])=>x.offsetHeight>h+1&&!(inner&&x.contains(box)));
for(const [x,h] of grown){pinned.push([x,x.getAttribute('style')]);
for(const [k,v] of [['transition','none'],['box-sizing','border-box'],['height',h+'px'],['min-height','0'],['max-height','none']])x.style.setProperty(k,v,'important')}},
back(){for(const [x,s] of pinned)s===null?x.removeAttribute('style'):x.setAttribute('style',s);
box.scrollTo({left,top,behavior:'instant'});delete window.__mbShot}};
return JSON.stringify({inner,more:box.scrollHeight-box.clientHeight,width:window.visualViewport?visualViewport.width:innerWidth})})()"""
}

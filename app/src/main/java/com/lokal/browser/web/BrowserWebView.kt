package com.lokal.browser.web

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** WebView that tells about scrolling and about being pulled down at its very top (docs/agents/WEBVIEW.md). */
@SuppressLint("ViewConstructor")
class BrowserWebView(context: Context) : WebView(context) {
    /** The page moved by dy, now at y. */
    var onScrolled: (dy: Int, y: Int) -> Unit = { _, _ -> }
    /** How far the finger has pulled the page down, in dp; [released] — let go. A cancelled pull is 0 and released. */
    var onPull: (dp: Float, released: Boolean) -> Unit = { _, _ -> }

    var onTouched: () -> Unit = {}

    private var touchY = 0f
    private var pullFrom: Float? = null
    private var touching = false
    /** This touch must not pull any more. */
    private var pullOff = false

    init {
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            // The panel and the bars are outside the page. Built from what came, or the keyboard would be lost.
            val own = WindowInsetsCompat.Builder(insets)
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.NONE)
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.NONE)
                .build()
            ViewCompat.onApplyWindowInsets(view, own)
        }
    }

    val contentRange: Int get() = computeVerticalScrollRange()

    /** The keyboard must not learn from what is typed here. */
    var secret = false

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? = super.onCreateInputConnection(outAttrs).also {
        if (secret) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }

    private var stretched = 0

    /** As high as this whatever the place gives (a picture of the whole page, [PageShooter]); 0 — as usual. */
    fun stretch(height: Int) {
        stretched = height
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, if (stretched > 0) MeasureSpec.makeMeasureSpec(stretched, MeasureSpec.EXACTLY) else heightMeasureSpec)

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t > 0) endPull(false)
        onScrolled(t - oldt, t)
    }

    /** The engine calls this only when nobody on the page took the gesture (maps, inner lists). */
    override fun overScrollBy(
        deltaX: Int, deltaY: Int, scrollX: Int, scrollY: Int, scrollRangeX: Int, scrollRangeY: Int,
        maxOverScrollX: Int, maxOverScrollY: Int, isTouchEvent: Boolean,
    ): Boolean {
        // isTouchEvent is always false: the engine answers after the touch has been handled.
        if (touching && !pullOff && pullFrom == null && scrollY <= 0 && scrollY + deltaY < 0) {
            pullFrom = touchY
            // A site that does its own pulling says so in its styles.
            evaluateJavascript(OVERSCROLL) { if (it == "true") endPull(false) }
        }
        return super.overScrollBy(deltaX, deltaY, scrollX, scrollY, scrollRangeX, scrollRangeY, maxOverScrollX, maxOverScrollY, isTouchEvent)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        touchY = event.y
        touching = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pullOff = false; pullFrom = null; onTouched() }
            MotionEvent.ACTION_POINTER_DOWN -> endPull(false)
            MotionEvent.ACTION_MOVE -> pullFrom?.let { onPull(((event.y - it) / resources.displayMetrics.density).coerceAtLeast(0f), false) }
            MotionEvent.ACTION_UP -> endPull(true)
            MotionEvent.ACTION_CANCEL -> endPull(false)
        }
        return super.onTouchEvent(event)
    }

    private fun endPull(let: Boolean) {
        pullOff = true
        val from = pullFrom ?: return
        pullFrom = null
        onPull(if (let) ((touchY - from) / resources.displayMetrics.density).coerceAtLeast(0f) else 0f, true)
    }

    private companion object {
        const val OVERSCROLL = "[document.documentElement,document.body].some(e=>e&&/contain|none/.test(getComputedStyle(e).overscrollBehaviorY))"
    }
}

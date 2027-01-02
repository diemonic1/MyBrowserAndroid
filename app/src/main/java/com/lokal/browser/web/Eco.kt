package com.lokal.browser.web

import android.annotation.SuppressLint
import android.os.Build
import android.view.Window
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.lokal.browser.data.AppData
import com.lokal.browser.sync.SyncHub

/**
 * The power saving mode (docs/agents/ECO.md): one switch for battery and memory. Who is saving asks [isOn] itself (ui/Motion, ui/Glass,
 * [WeatherRhythm], [SyncHub], [Browser]); what has to be changed at once when it is switched is called from [set]. Main thread.
 */
object Eco {
    val isOn: Boolean get() = AppData.settings.ecoMode

    fun set(on: Boolean) {
        if (on == isOn) return
        AppData.change { it.copy(ecoMode = on) }
        Browser.ecoChanged()
        SyncHub.ecoChanged()
    }

    val canDarken: Boolean by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) }

    fun setDarkPages(on: Boolean) {
        AppData.change { it.copy(darkPages = on) }
        Browser.darkPagesChanged()
    }

    /** 60 frames a second instead of 90 or 120; 0 — as the phone decides. */
    fun applyTo(window: Window) {
        window.attributes = window.attributes.apply { preferredRefreshRate = if (isOn) 60f else 0f }
        // Otherwise a finger on the screen raises the rate again.
        if (Build.VERSION.SDK_INT >= 35) window.setFrameRateBoostOnTouchEnabled(!isOn)
    }
}

/** What the mode and the dark pages change in one page. */
class PageEco(private val web: WebView) {
    private var quiet: ScriptHandler? = null

    init { update() }

    /** The script is for documents opened from now on, the dark look comes at once. */
    @SuppressLint("RequiresFeature")
    fun update() {
        if (Eco.canDarken) WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, AppData.settings.darkPages)
        if (!PageFiles.isSupported || Eco.isOn == (quiet != null)) return
        quiet?.remove()
        quiet = if (!Eco.isOn) null else
            WebViewCompat.addJavaScriptOnEvent(web, QUIET, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, setOf("*"), WebViewCompat.getExecutionWorld(web, "mybrowser-eco"))
    }

    private companion object {
        /**
         * The engine itself does not let a video with sound start without a tap, but lets a muted one. Here it is paused, unless the user has just tapped
         * or has already played it. A site that insists wins after the third time: pausing it endlessly would cost more than the video.
         */
        const val QUIET = """(()=>{
const mine=new WeakSet(),tries=new WeakMap();
document.addEventListener('play',e=>{
  const v=e.target;
  if(!(v instanceof HTMLVideoElement)||mine.has(v))return;
  const n=tries.get(v)||0;
  if(!(v.muted||v.volume===0)||!navigator.userActivation||navigator.userActivation.isActive||n>=3){mine.add(v);return}
  tries.set(v,n+1);v.pause();
},true)})()"""
    }
}

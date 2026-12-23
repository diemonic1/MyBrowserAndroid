package com.lokal.browser.web

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * The "version for PC" of a page. Introducing ourselves as a computer ([BrowserIdentity]) is not enough: most sites have one version and lay it
 * out by the width, and they ask for the phone's one. So their `viewport` is replaced with that of a computer, as other browsers do.
 */
class DesktopView(private val web: WebView) {
    private var script: ScriptHandler? = null

    /** Works from the next page on. */
    @SuppressLint("RequiresFeature")
    fun set(on: Boolean) {
        if (on && script == null) {
            val everywhere = setOf("*")
            script = when {
                PageFiles.isSupported -> WebViewCompat.addJavaScriptOnEvent(
                    web, WIDE, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, everywhere, WebViewCompat.getExecutionWorld(web, "mybrowser-desktop"),
                )
                WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) -> WebViewCompat.addDocumentStartJavaScript(web, WIDE, everywhere)
                else -> null
            }
        } else if (!on) {
            script?.remove()
            script = null
        }
        BrowserIdentity.apply(web, on)
    }

    private companion object {
        /** A page without `viewport` is laid out for a computer by itself. */
        const val WIDE = """(()=>{
if(window!==top)return;
const wide='width=1024',fix=e=>{if(e.nodeName==='META'&&/^viewport$/i.test(e.name)&&e.content!==wide)e.content=wide};
new MutationObserver(list=>{for(const r of list){fix(r.target);r.addedNodes.forEach(fix)}})
 .observe(document,{subtree:true,childList:true,attributes:true,attributeFilter:['content','name']});
document.querySelectorAll('meta').forEach(fix)})()"""
    }
}

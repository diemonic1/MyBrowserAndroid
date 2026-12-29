package com.lokal.browser.web

import android.content.ClipData
import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import com.lokal.browser.ui.CopyBuffer
import org.json.JSONObject
import org.json.JSONTokener

/** A WebView in which something of incognito may be typed. */
open class SecretWebView(context: Context) : WebView(context) {
    /** The keyboard must not learn from what is typed here. */
    var secret = false

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? = super.onCreateInputConnection(outAttrs).also {
        if (secret) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }

    // The menu over selected text is the WebView's own, and so is what its "Copy" does: only the click on that item can be taken over.
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? =
        super.startActionMode(if (secret && callback != null) SecretCopy(callback) else callback, type)

    private inner class SecretCopy(private val real: ActionMode.Callback) : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu) = real.onCreateActionMode(mode, menu)
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = real.onPrepareActionMode(mode, menu)
        override fun onDestroyActionMode(mode: ActionMode) = real.onDestroyActionMode(mode)
        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) =
            if (real is ActionMode.Callback2) real.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            // Older engines have an id of their own for it.
            if (item.itemId != android.R.id.copy && item.title?.toString() != context.getString(android.R.string.copy)) return real.onActionItemClicked(mode, item)
            evaluateJavascript(SELECTED) { if (put(it)) mode.finish() else real.onActionItemClicked(mode, item) }
            return true
        }
    }

    /** False — the text can't be reached from here (a frame of another site): the engine copies it itself, unmarked. */
    private fun put(answer: String?): Boolean = runCatching {
        val found = JSONTokener(answer.orEmpty()).nextValue() as? JSONObject ?: return false
        val text = found.optString("text")
        val html = found.optString("html")
        // Empty — the site has copied it in its own way.
        if (text.isNotEmpty() || html.isNotEmpty()) CopyBuffer.put(if (html.isEmpty()) ClipData.newPlainText("", text) else ClipData.newHtmlText("", text, html), secret = true)
    }.isSuccess

    private companion object {
        /** What "Copy" would copy. The site is asked first, as by the engine: some put there something of their own. */
        const val SELECTED = """(function(){try{
var w=window,d=document,a=d.activeElement;
while(a){
if(/^I?FRAME$/.test(a.tagName)){if(!a.contentDocument)return null;w=a.contentWindow;d=a.contentDocument;a=d.activeElement}
else if(a.shadowRoot&&a.shadowRoot.activeElement)a=a.shadowRoot.activeElement;
else break}
var field=a&&/^(INPUT|TEXTAREA)$/.test(a.tagName)&&a.type!='password'&&a.selectionStart!=a.selectionEnd,s=w.getSelection();
var text=field?a.value.substring(a.selectionStart,a.selectionEnd):s?s.toString():'';
if(!text)return null;
var n=field?a:s.anchorNode,t=new w.DataTransfer();
if(n&&n.nodeType!=1)n=n.parentElement;
var e=new w.ClipboardEvent('copy',{clipboardData:t,bubbles:true,cancelable:true,composed:true});
if((n||d.body).dispatchEvent(e))return{text:text};
return{text:t.getData('text/plain'),html:t.getData('text/html')}
}catch(e){return null}})()"""
    }
}

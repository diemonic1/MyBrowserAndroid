package com.lokal.browser.web

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView

/** A WebView in which something of incognito may be typed. */
open class SecretWebView(context: Context) : WebView(context) {
    /** The keyboard must not learn from what is typed here. */
    var secret = false

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? = super.onCreateInputConnection(outAttrs).also {
        if (secret) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
}

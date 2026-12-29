package com.lokal.browser

import android.app.Activity
import android.os.Bundle
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.web.Browser

/**
 * `adb shell am start -n com.diemonic.myBrowser/com.lokal.browser.TestErrorActivity` — a trial report; `--ez crash true` — a real crash;
 * `--es engine killed|crashed` — the open page's engine is gone (nothing is reported).
 */
class TestErrorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        when (intent.getStringExtra("engine")) {
            "killed" -> { Browser.current?.web?.webViewRenderProcess?.terminate(); return }
            "crashed" -> {
                val before = ErrorReports.paused
                ErrorReports.paused = true
                Browser.current?.let { Browser.onEngineGone(it, crashed = true) }
                ErrorReports.paused = before
                return
            }
        }
        val error = IllegalStateException("Trial MyBrowser error for Android: https://example.com/secret, user@example.com, /storage/emulated/0/x.txt")
        if (intent.getBooleanExtra("crash", false)) throw error
        ErrorReports.report(error, unhandled = false)
    }
}

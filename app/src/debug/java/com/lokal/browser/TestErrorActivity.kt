package com.lokal.browser

import android.app.Activity
import android.os.Bundle
import com.lokal.browser.errors.ErrorReports

/** `adb shell am start -n com.lokal.browser/.TestErrorActivity` — a trial report; `--ez crash true` — a real crash. */
class TestErrorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val error = IllegalStateException("Пробная ошибка MyBrowser для Android: https://example.com/secret, user@example.com, /storage/emulated/0/x.txt")
        finish()
        if (intent.getBooleanExtra("crash", false)) throw error
        ErrorReports.report(error, unhandled = false)
    }
}

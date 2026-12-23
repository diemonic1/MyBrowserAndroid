package com.lokal.browser

import android.app.Application
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorReports

class BrowserApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        ErrorReports.init(this)
        AppData.init(filesDir)
        if (AppData.settings.errorReports == true) ErrorReports.allow()
    }

    companion object {
        lateinit var instance: BrowserApp
            private set
    }
}

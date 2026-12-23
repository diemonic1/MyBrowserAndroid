package com.lokal.browser

import android.app.Application
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.Extensions
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.ui.Backgrounds
import com.lokal.browser.web.Browser

class BrowserApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // Our own fields (the address, a name of a button) are not for password managers; pages offer theirs themselves.
        @OptIn(ExperimentalComposeUiApi::class)
        ComposeUiFlags.isSemanticAutofillEnabled = false
        ErrorReports.init(this)
        AppData.init(filesDir)
        ProfileManager.init()
        SyncHub.init()
        Backgrounds.load()
        if (AppData.settings.errorReports == true) ErrorReports.allow()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Merely leaving the screen (UI_HIDDEN) is not a reason to lose pages.
        @Suppress("DEPRECATION")
        if (level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_CRITICAL) { Browser.onLowMemory(); Extensions.onLowMemory() }
    }

    companion object {
        lateinit var instance: BrowserApp
            private set
    }
}

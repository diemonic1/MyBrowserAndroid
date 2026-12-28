package com.lokal.browser

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import com.lokal.browser.data.AppData
import com.lokal.browser.downloads.DownloadService
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.AssetTexts
import com.lokal.browser.l10n.L
import com.lokal.browser.l10n.systemLanguages
import com.lokal.browser.profiles.OpenTrace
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
        // The language itself is chosen as soon as the settings are read (AppData.init). It is the same for a service or a job that starts the app.
        L.start(AssetTexts(assets), ::systemLanguages, { DateFormat.is24HourFormat(this) }) { Log.w("MyBrowser", "Texts: $it") }
        L.onChange = { DownloadService.languageChanged(this); Extensions.languageChanged() }
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) OpenTrace.run { out = { Log.i("MBOpen", it) }; begin("the app starts") }
        AppData.init(filesDir)
        ProfileManager.init()
        SyncHub.init()
        Backgrounds.load()
        if (AppData.settings.errorReports == true) ErrorReports.allow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        L.systemChanged()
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

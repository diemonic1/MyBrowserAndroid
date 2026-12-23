package com.lokal.browser.web

import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.lokal.browser.BrowserApp

/** The browser other apps open links in. Only the user can choose it, in Android's own window. */
object DefaultBrowser {
    fun isOurs(): Boolean {
        val app = BrowserApp.instance
        if (Build.VERSION.SDK_INT >= 29) return app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_BROWSER)
        val link = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))
        return app.packageManager.resolveActivity(link, 0)?.activityInfo?.packageName == app.packageName
    }

    fun ask(done: () -> Unit = {}) {
        val intent = if (Build.VERSION.SDK_INT >= 29) BrowserApp.instance.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_BROWSER)
        else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        SystemAsk.open(intent) { done() }
    }
}

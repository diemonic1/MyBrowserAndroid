package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lokal.browser.web.Browser

/** The shell: the current screen, the bottom menu over it, "Back". */
@Composable
fun App() {
    BackHandler(enabled = Ui.nav.back() != null) { Ui.back() }
    Box(Modifier.fillMaxSize().background(Lk.bg)) {
        // The page stays alive under the other screens, otherwise it would load again on every return.
        Browser.current?.let { PageScreen(it, visible = Ui.nav.current == Screen.Page) }
        when (Ui.nav.current) {
            Screen.Home -> HomeScreen()
            Screen.Page -> Unit
            Screen.Tabs -> TabsScreen()
            Screen.Settings -> SettingsScreen()
        }
        Ui.editing?.let { AddressEditor(it) }
        Ui.menu?.let {
            ContextSheet(it)
            BackHandler { Ui.menu = null }
        }
        ErrorConsent()
    }
}

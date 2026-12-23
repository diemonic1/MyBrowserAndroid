package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lokal.browser.data.AppData

/** The shell: the current screen, the bottom menu over it, "Back". */
@Composable
fun App() {
    BackHandler(enabled = Ui.nav.back() != null) { Ui.back() }
    Box(Modifier.fillMaxSize().background(Lk.bg)) {
        // The page stays alive under the other screens, otherwise it would load again on every return.
        if (AppData.tabs.items.isNotEmpty()) PageScreen(visible = Ui.nav.current == Screen.Page)
        when (Ui.nav.current) {
            Screen.Home -> HomeScreen()
            Screen.Page -> Unit
            Screen.Tabs -> TabsScreen()
            Screen.Settings -> SettingsScreen()
        }
        Ui.menu?.let {
            ContextSheet(it)
            BackHandler { Ui.menu = null }
        }
        ErrorConsent()
    }
}

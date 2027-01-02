package com.lokal.browser.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.lokal.browser.data.AppData
import com.lokal.browser.web.Browser
import com.lokal.browser.web.PageShot

/** The whole of it starts over with another profile: nothing the screens remember goes from one to the other. */
@Composable
fun App() {
    val activity = LocalActivity.current
    val hidden = Ui.isPrivate
    // In the list of recent apps a profile with a password and the keys of the sync aren't seen; Android 8–12 — MainActivity.onPause.
    if (Build.VERSION.SDK_INT >= 33) DisposableEffect(hidden) {
        activity?.setRecentsScreenshotEnabled(!hidden)
        onDispose { }
    }
    Box(Modifier.fillMaxSize()) {
        key(AppData.session) { Shell() }
        ProfileCover()
    }
}

/** The shell: the current screen, the bottom menu over it, "Back". */
@Composable
private fun Shell() {
    BackHandler(enabled = Ui.nav.back() != null) { Ui.back() }
    val screens = updateTransition(Ui.nav.current, label = "screens")
    // What was open stays on the screen while it goes away.
    var menu by remember { mutableStateOf<MenuSpec?>(null) }
    var editing by remember { mutableStateOf("") }
    Ui.menu?.let { menu = it }
    Ui.editing?.let { editing = it }
    var shot by remember { mutableStateOf<PageShot?>(null) }
    LaunchedEffect(Ui.shot) {
        // It takes a lot of memory: gone as soon as its screen is.
        if (Ui.shot == null) delay(Motion.MOVE + 50L)
        shot = Ui.shot
    }

    val over = Ui.menu != null || Ui.editing != null || Ui.shot != null || Browser.current?.fullScreen != null
    LaunchedEffect(over) {
        // Until what lay over the page has gone.
        if (!over) delay(Motion.MOVE + 50L)
        Browser.covered = over
    }

    // The app is dark and the phone's own clock and icons are white; only over a light picture of the main screen they are dark.
    val activity = LocalActivity.current
    val darkIcons = Ui.nav.current == Screen.Home && !Ui.incognito && Ui.menu == null && Ui.editing == null && Backgrounds.current?.isTopLight == true
    LaunchedEffect(activity, darkIcons) {
        val window = activity?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = darkIcons
    }

    SecretInput { Box(Modifier.fillMaxSize().background(Lk.bg)) {
        // The page stays alive under the other screens, otherwise it would load again on every return.
        Browser.current?.let {
            PageScreen(it, visible = Ui.nav.current == Screen.Page, drawn = screens.currentState == Screen.Page || screens.targetState == Screen.Page)
        }
        screens.AnimatedContent(Modifier.fillMaxSize(), transitionSpec = { with(Motion) { screens() } }) { screen ->
            when (screen) {
                Screen.Home -> HomeScreen()
                Screen.Page -> Unit
                Screen.Tabs -> TabsScreen()
                Screen.Settings -> SettingsScreen()
                Screen.EditButtons -> EditButtonsScreen()
                Screen.Downloads -> DownloadsScreen()
                Screen.History -> HistoryScreen()
                Screen.Bookmarks -> BookmarksScreen()
                Screen.Extensions -> ExtensionsScreen()
                Screen.Sync -> SyncScreen()
                Screen.SetProfiles -> ProfilesSettings()
                Screen.SetSearch -> SearchSettings()
                Screen.SetHome -> HomeSettings()
                Screen.SetWeather -> WeatherSettings()
                Screen.SetLanguage -> LanguageSettings()
                Screen.SetSites -> SitesSettings()
                Screen.SetSaved -> SavedPagesSettings()
                Screen.SetData -> DataSettings()
                Screen.SetDefault -> DefaultBrowserSettings()
                Screen.SetReports -> ReportsSettings()
                Screen.SetUpdates -> UpdateSettings()
                Screen.SetEco -> EcoSettings()
                Screen.SetAbout -> AboutSettings()
            }
        }
        AnimatedVisibility(Ui.editing != null, enter = Motion.riseIn, exit = Motion.riseOut) { AddressEditor(editing, active = Ui.editing != null) }
        AnimatedVisibility(Ui.menu != null, enter = fadeIn(Motion.show()), exit = fadeOut(Motion.hide())) {
            menu?.let { ContextSheet(it, Modifier.animateEnterExit(Motion.sheetIn, Motion.sheetOut)) }
        }
        AnimatedVisibility(Ui.shot != null, enter = Motion.riseIn, exit = Motion.riseOut) { (Ui.shot ?: shot)?.let { PageShotView(it) { Ui.shot = null } } }
        BackHandler(enabled = Ui.menu != null) { Ui.menu = null }
        Ui.button?.let { ButtonDialog(it) }
        Ui.bookmark?.let { BookmarkDialog(it) }
        Ui.moving?.let { MoveDialog(it) }
        Ui.deleting?.let { DeleteFolderDialog(it) }
        Ui.savingPage?.let { SaveIncognitoDialog(it) }
        ExtensionWindow()
        ExtensionQuestions()
        ProfileDialogs()
        SyncQuestions()
        FullScreenView()
        PageQuestions()
        DownloadQuestion()
        ErrorConsent()
        UpdateDialog()
    } }
}

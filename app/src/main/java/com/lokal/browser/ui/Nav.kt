package com.lokal.browser.ui

import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.HomeButton
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.ext.Extensions
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.web.Browser
import com.lokal.browser.web.Page
import com.lokal.browser.web.PageShot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Screen {
    Home, Page, Tabs, Settings, EditButtons, Downloads, History, Bookmarks, Extensions, Sync,
    /** Pages of the settings. */
    SetProfiles, SetSearch, SetHome, SetWeather, SetLanguage, SetSites, SetSaved, SetData, SetDefault, SetReports, SetUpdates, SetEco, SetAbout,
}

/**
 * Where the user is: the main screen is always at the bottom, the page above it, the rest on top (docs/SPEC.md, 2).
 * Pure, tested in NavTest.
 */
data class NavStack(val screens: List<Screen> = listOf(Screen.Home)) {
    val current: Screen get() = screens.last()

    fun open(screen: Screen): NavStack = when (screen) {
        Screen.Home -> NavStack()
        Screen.Page -> NavStack(listOf(Screen.Home, Screen.Page))
        // The list of tabs is above what it was called from, "Back" returns there.
        Screen.Tabs, Screen.Settings, Screen.EditButtons, Screen.Downloads, Screen.History, Screen.Bookmarks, Screen.Extensions, Screen.Sync,
        Screen.SetProfiles, Screen.SetSearch, Screen.SetHome, Screen.SetWeather, Screen.SetLanguage, Screen.SetSites, Screen.SetSaved, Screen.SetData, Screen.SetDefault, Screen.SetReports, Screen.SetUpdates, Screen.SetEco, Screen.SetAbout,
        -> if (screen in screens) NavStack(screens.take(screens.indexOf(screen) + 1)) else NavStack(screens + screen)
    }

    /** Null — nowhere to go back to, the app closes. */
    fun back(): NavStack? = if (screens.size > 1) NavStack(screens.dropLast(1)) else null

    /** The page is gone (its tab is closed): no way back to it. */
    fun withoutPage(): NavStack = NavStack(screens - Screen.Page)
}

/** What the screens share. */
object Ui {
    var nav: NavStack
        get() = stack
        set(value) {
            // Back from a page, the main screen goes on as the page was: what is typed next must not get out of incognito by itself.
            if (Screen.Page in stack.screens && Screen.Page !in value.screens) homeIncognito = incognito
            stack = value
        }
    private var stack by mutableStateOf(NavStack())

    /** The main screen opens everything in incognito. */
    var homeIncognito by mutableStateOf(false)

    /** Whatever is opened now opens in incognito: the page on the screen (or under the other screens) is of it, or the main screen is in that mode. */
    val incognito: Boolean get() = if (Screen.Page in stack.screens) Browser.current?.incognito == true else homeIncognito

    /** Something lies over the screens and takes "Back" first. The page's own handler asks for this: after a cold start the page
     * comes into the composition later than those layers, and the last one registered would win. */
    val covered: Boolean get() = menu != null || editing != null || shot != null || Extensions.window != null || ProfileManager.busy != null || Browser.current?.fullScreen != null

    /** The open bottom menu. */
    var menu: MenuSpec?
        get() = shownMenu
        set(value) {
            val old = shownMenu
            shownMenu = value
            if (old != null && old !== value && !old.chosen) old.onClosed()
        }
    private var shownMenu by mutableStateOf<MenuSpec?>(null)

    /** A button of the main screen being added (an empty id) or changed. */
    var button by mutableStateOf<HomeButton?>(null)

    /** A bookmark or a folder being added (an id that isn't there yet) or changed. */
    var bookmark by mutableStateOf<Bookmark?>(null)

    /** A bookmark or a folder for which another folder is being chosen. */
    var moving by mutableStateOf<Bookmark?>(null)

    /** A folder with bookmarks in it that is about to be deleted. */
    var deleting by mutableStateOf<Bookmark?>(null)

    /** A window about a profile. */
    var profile by mutableStateOf<ProfileQuestion?>(null)

    /** A page of incognito about to be saved: that would stay in the profile. */
    var savingPage by mutableStateOf<Page?>(null)

    /** The address field being typed in; the value — the text to start with. Null — closed. */
    var editing by mutableStateOf<String?>(null)

    /** An extension about to be deleted. */
    var deletingExtension by mutableStateOf<Extensions.View?>(null)
    /** The window where a link to an extension is pasted. */
    var addingExtension by mutableStateOf(false)

    /** The picture of a whole page that has just been taken. */
    var shot by mutableStateOf<PageShot?>(null)

    /** Closes everything that lies over the screens. */
    fun closeWindows() {
        deletingExtension = null
        addingExtension = false
        menu = null
        editing = null
        button = null
        bookmark = null
        moving = null
        shot = null
        savingPage = null
        deleting = null
        (profile as? ProfileQuestion.NewPassword)?.key?.fill(0)
        profile = null
    }

    /** What is on the screen must not be seen in the list of recent apps. */
    val isPrivate: Boolean get() = AppData.profile.hasPassword || nav.current == Screen.Sync || incognito ||
        nav.current == Screen.Tabs && Incognito.session != null || nav.current == Screen.Downloads && Downloads.incognito.isNotEmpty()

    fun open(screen: Screen) { nav = nav.open(screen) }
    fun back() { nav.back()?.let { nav = it } }
}

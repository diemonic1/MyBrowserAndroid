package com.lokal.browser.ui

import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.data.AppData
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.web.Browser
import com.lokal.browser.web.FileChooser
import com.lokal.browser.web.Page
import com.lokal.browser.web.SiteRequests
import com.lokal.browser.web.addressOrSearch
import com.lokal.browser.web.isWebUrl

// What the screens do with tabs: the action itself (web/Browser) and where the user gets to.

/** What was typed or chosen in the address field: on a page it opens there, on the main screen — in a new tab. [incognito] — as it was when it was asked for. */
fun openInput(text: String, incognito: Boolean = Ui.incognito) {
    if (text.isBlank()) return
    val url = addressOrSearch(text, AppData.settings.searchEngine)
    openHere(url, Browser.current.takeIf { Ui.nav.current == Screen.Page && it?.incognito == incognito }, incognito)
}

private fun openHere(url: String, page: Page?, incognito: Boolean = Ui.incognito) {
    if (page != null) page.load(url) else if (!Browser.openTab(url, incognito = incognito)) return
    Ui.open(Screen.Page)
}

/** From the history and bookmarks: in the page they were opened over, as on the PC; over the main screen — in a new tab. */
fun openSaved(url: String) {
    if (!isWebUrl(url)) return toast(L.t("browser.address_not_for_phone"))
    openHere(url, Browser.current.takeIf { Screen.Page in Ui.nav.screens })
}

/** Copies are the profile's and open in its tabs; from incognito — the page itself. */
fun openSavedPage(page: SavedPage) {
    if (Ui.incognito) return openInNewTab(page.url)
    Browser.openSaved(page)
    Ui.open(Screen.Page)
}

/** A site button opens a new tab. */
fun openButton(button: HomeButton) = openInNewTab(button.url)

fun showTab(id: String) {
    Browser.showTab(id)
    Ui.open(Screen.Page)
}

/** A link from another app; whatever was open here gives way to it. Never in incognito, as on the PC. */
fun openFromOutside(url: String) {
    Extensions.closeWindow()
    Ui.closeWindows()
    Browser.openTab(url)
    Ui.open(Screen.Page)
}

fun openInNewTab(url: String, incognito: Boolean = Ui.incognito) {
    if (Browser.openTab(url, incognito = incognito)) Ui.open(Screen.Page)
}

/** A link or a picture of the page on the screen: "Back" from the new tab closes it and returns to this one. */
fun openFromPage(url: String, incognito: Boolean = false) {
    if (Browser.openTab(url, Browser.current?.tabId, incognito)) Ui.open(Screen.Page)
}

fun closeTab(id: String) = closing { Browser.closeTab(id) }

fun closeIncognito() = closing { Browser.closeIncognito() }

/** The page on the screen may be among the closed. The main screen stays in incognito while there are tabs of it. */
private fun closing(close: () -> Unit) {
    val shown = Browser.current
    val had = Incognito.session?.tabs?.items.orEmpty().isNotEmpty()
    val incognito = Ui.incognito
    close()
    if (shown != null && Browser.current == null) {
        Ui.nav = Ui.nav.withoutPage()
        Ui.homeIncognito = incognito
    }
    if (had && Incognito.session?.tabs?.items.orEmpty().isEmpty()) Ui.homeIncognito = false
}

/** The mask of the main screen. */
fun switchIncognito() {
    if (!Ui.homeIncognito && !WebProfiles.supported) return toast(L.t("incognito.webview_too_old"))
    Ui.homeIncognito = !Ui.homeIncognito
}

/** From the list of tabs: the main screen in incognito. Unlike the mask, never turns it off. */
fun openIncognitoHome() {
    if (!WebProfiles.supported) return toast(L.t("incognito.webview_too_old"))
    Ui.open(Screen.Home)
    // After it: leaving a page, the main screen takes over the mode of that page.
    Ui.homeIncognito = true
}

/** The app is closed by the user, though its process may live on: it must not come back in incognito. */
fun endIncognito() {
    if (Ui.incognito) Ui.closeWindows()
    Browser.endIncognito()
    if (Browser.current == null) Ui.nav = Ui.nav.withoutPage()
    Ui.homeIncognito = false
}

fun connectBrowser() {
    Browser.onMessage = ::toast
    ProfileManager.onMessage = ::toast
    ProfileManager.coverMs = Motion.HIDE + 30L
    ProfileManager.onOpened = {
        Extensions.closeWindow()
        Ui.closeWindows()
        Ui.nav = NavStack()
        // Another profile was chosen to be used; incognito goes on, its tabs are in the list.
        Ui.homeIncognito = false
    }
    Browser.onPress = ::openPressMenu
    Extensions.onMessage = ::toast
    Extensions.onOpenTab = { url, incognito -> Extensions.closeWindow(); Ui.closeWindows(); openInNewTab(url, incognito ?: Ui.incognito) }
    Extensions.isIncognito = { Ui.incognito }
    Extensions.onShowTab = { Extensions.closeWindow(); showTab(it) }
    Extensions.onCloseTab = ::closeTab
    FileChooser.onChoose = ::openFileSourceMenu
    SiteRequests.onLocationOff = { toast(L.t("sites.location_off")) }
    SiteRequests.onBlockedByAndroid = onBlocked@{
        toast(
            when (it) {
                SiteAccess.Camera -> L.t("sites.camera_forbidden")
                SiteAccess.Microphone -> L.t("sites.microphone_forbidden")
                SiteAccess.Location -> L.t("sites.location_forbidden")
                SiteAccess.ProtectedVideo -> return@onBlocked // Android never asks about it
            },
        )
    }
    Browser.onClosedByPage = { opener, incognito ->
        if (opener != null) Browser.showTab(opener) else {
            val seen = Screen.Page in Ui.nav.screens
            Ui.nav = Ui.nav.withoutPage()
            if (seen) Ui.homeIncognito = incognito
        }
    }
}

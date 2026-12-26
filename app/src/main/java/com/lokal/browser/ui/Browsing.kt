package com.lokal.browser.ui

import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.data.AppData
import com.lokal.browser.ext.Extensions
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.web.Browser
import com.lokal.browser.web.FileChooser
import com.lokal.browser.web.SiteRequests
import com.lokal.browser.web.addressOrSearch
import com.lokal.browser.web.isWebUrl

// What the screens do with tabs: the action itself (web/Browser) and where the user gets to.

/** What was typed or chosen in the address field: on a page it opens there, on the main screen — in a new tab. */
fun openInput(text: String) {
    if (text.isBlank()) return
    val url = addressOrSearch(text, AppData.settings.searchEngine)
    val page = Browser.current.takeIf { Ui.nav.current == Screen.Page }
    if (page != null) page.load(url) else Browser.openTab(url)
    Ui.open(Screen.Page)
}

/** From the history and bookmarks: in the page they were opened over, as on the PC; over the main screen — in a new tab. */
fun openSaved(url: String) {
    if (!isWebUrl(url)) return toast("Такой адрес на телефоне не открывается")
    val page = Browser.current.takeIf { Screen.Page in Ui.nav.screens }
    if (page != null) page.load(url) else Browser.openTab(url)
    Ui.open(Screen.Page)
}

fun openSavedPage(page: SavedPage) {
    Browser.openSaved(page)
    Ui.open(Screen.Page)
}

/** A site button opens a new tab. */
fun openButton(button: HomeButton) {
    Browser.openTab(button.url)
    Ui.open(Screen.Page)
}

fun showTab(id: String) {
    Browser.showTab(id)
    Ui.open(Screen.Page)
}

/** A link from another app; whatever was open here gives way to it. */
fun openFromOutside(url: String) {
    Extensions.closeWindow()
    Ui.closeWindows()
    Browser.openTab(url)
    Ui.open(Screen.Page)
}

fun openInNewTab(url: String) {
    Browser.openTab(url)
    Ui.open(Screen.Page)
}

/** A link or a picture of the page on the screen: "Back" from the new tab closes it and returns to this one. */
fun openFromPage(url: String) {
    Browser.openTab(url, Browser.current?.tabId)
    Ui.open(Screen.Page)
}

fun closeTab(id: String) {
    val current = Browser.current?.tabId == id
    Browser.closeTab(id)
    if (current) Ui.nav = Ui.nav.withoutPage()
}

fun connectBrowser() {
    Browser.onMessage = ::toast
    ProfileManager.onMessage = ::toast
    ProfileManager.coverMs = Motion.HIDE + 30L
    ProfileManager.onOpened = {
        Extensions.closeWindow()
        Ui.closeWindows()
        Ui.nav = NavStack()
    }
    Browser.onPress = ::openPressMenu
    Extensions.onMessage = ::toast
    Extensions.onOpenTab = { Extensions.closeWindow(); Ui.closeWindows(); openInNewTab(it) }
    Extensions.onShowTab = { Extensions.closeWindow(); showTab(it) }
    Extensions.onCloseTab = ::closeTab
    FileChooser.onChoose = ::openFileSourceMenu
    SiteRequests.onLocationOff = { toast("На телефоне выключена геолокация") }
    SiteRequests.onBlockedByAndroid = onBlocked@{
        toast(
            when (it) {
                SiteAccess.Camera -> "Камера для MyBrowser запрещена в настройках телефона"
                SiteAccess.Microphone -> "Микрофон для MyBrowser запрещён в настройках телефона"
                SiteAccess.Location -> "Местоположение для MyBrowser запрещено в настройках телефона"
                SiteAccess.ProtectedVideo -> return@onBlocked // Android never asks about it
            },
        )
    }
    Browser.onClosedByPage = { opener ->
        if (opener != null) Browser.showTab(opener) else Ui.nav = Ui.nav.withoutPage()
    }
}

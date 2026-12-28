package com.lokal.browser.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavTest {
    private fun path(vararg s: Screen) = NavStack(listOf(Screen.Home) + s)

    @Test fun startsAtHomeAndBackCloses() {
        assertEquals(Screen.Home, NavStack().current)
        assertNull(NavStack().back())
    }

    @Test fun backFromPageIsHome() = assertEquals(path(), path().open(Screen.Page).back())

    @Test fun backFromTabsReturnsWhereItWasOpened() {
        assertEquals(path(Screen.Page), path(Screen.Page).open(Screen.Tabs).back())
        assertEquals(path(), path().open(Screen.Tabs).back())
    }

    @Test fun openingATabFromTheListDropsTheList() = assertEquals(path(Screen.Page), path(Screen.Tabs).open(Screen.Page))

    @Test fun sameScreenIsNotOpenedTwice() = assertEquals(path(Screen.Tabs), path(Screen.Tabs, Screen.Settings).open(Screen.Tabs))

    @Test fun closedPageIsNotReturnedTo() = assertEquals(path(), path(Screen.Page, Screen.Tabs).withoutPage().back())

    @Test fun aPageOfTheSettingsReturnsToTheirList() {
        for (s in Screen.entries.filter { it.name.startsWith("Set") && it != Screen.Settings } + Screen.Sync) assertEquals(path(Screen.Page, Screen.Settings), path(Screen.Page, Screen.Settings).open(s).back())
        assertEquals(path(Screen.Settings, Screen.SetHome), path(Screen.Settings, Screen.SetHome).open(Screen.EditButtons).back())
    }

    /** Until a page is on the screen, what is opened goes where the main screen says, whichever screens are over it. */
    @Test fun theMainScreenStaysInIncognitoUnderOtherScreens() {
        Ui.nav = path()
        Ui.homeIncognito = true
        for (s in listOf(Screen.Tabs, Screen.Downloads, Screen.Settings, Screen.SetHome)) {
            Ui.nav = Ui.nav.open(s)
            assertEquals(true, Ui.incognito)
        }
        while (Ui.nav.back() != null) Ui.nav = Ui.nav.back()!!
        assertEquals(true, Ui.incognito)
        Ui.homeIncognito = false
        assertEquals(false, Ui.incognito)
    }
}

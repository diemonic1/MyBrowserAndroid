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
}

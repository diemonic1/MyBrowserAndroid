package com.lokal.browser.ext

import com.lokal.browser.data.TabState

/**
 * Tabs as extensions know them: by numbers, those of incognito only for the extensions that are allowed there. The others must not even guess
 * that incognito is open: its tabs are counted apart (no gaps among the usual numbers), and the profile's active tab stays active for them.
 * Pure, tested in ExtTabsTest.
 */
class ExtTabs {
    class Seen(val tab: TabState, val number: Int, val index: Int, val active: Boolean, val incognito: Boolean)

    private val numbers = HashMap<String, Int>()
    private var last = 0
    private var lastIncognito = INCOGNITO

    fun numberOf(id: String, incognito: Boolean): Int = numbers.getOrPut(id) { if (incognito) ++lastIncognito else ++last }
    fun remove(id: String): Int? = numbers.remove(id)

    /** Another profile opens: its extensions begin from nothing, the session of incognito goes on. */
    fun forgetProfile() { numbers.values.removeAll { !isIncognito(it) } }

    /**
     * What an extension sees: tabs of the profile ([active] is the one last looked at) and, if it is [allowed], those of incognito after them.
     * [shown] — the incognito tab being looked at.
     */
    fun seen(profile: List<TabState>, active: String?, incognito: List<TabState>, shown: String?, allowed: Boolean): List<Seen> {
        val now = shown?.takeIf { allowed } ?: active
        val all = if (allowed) profile + incognito else profile
        return all.mapIndexed { i, t -> (i >= profile.size).let { secret -> Seen(t, numberOf(t.id, secret), i, t.id == now, secret) } }
    }

    companion object {
        private const val INCOGNITO = 1_000_000_000
        fun isIncognito(number: Int) = number > INCOGNITO
    }
}

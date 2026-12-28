package com.lokal.browser.data

import com.lokal.browser.web.Certificates

/**
 * What pages of a tab leave behind and where: the open profile keeps it in its files ([OpenProfile]), incognito — only in memory
 * ([IncognitoSession]). Whatever a page wants to be remembered goes through here (docs/agents/INCOGNITO.md). Main thread only.
 */
interface PageStore {
    /** The profile of the WebView its pages live in (profiles/WebProfiles). */
    val profile: String
    val incognito: Boolean

    val tabs: Tabs
    fun changeTabs(update: (Tabs) -> Tabs)

    /** The WebView's own "back" list of a tab. */
    fun tabState(id: String): ByteArray?
    fun saveTabState(id: String, state: ByteArray)
    fun forgetTabState(id: String)

    /** The picture of a tab's page, WebP. Any thread. */
    fun tabShot(id: String): ByteArray?
    fun saveTabShot(id: String, picture: ByteArray)

    /** A tab is closed for good. */
    fun deleteTabFiles(id: String)
    /** A closed tab is back under another id. */
    fun renameTabFiles(old: String, new: String, done: () -> Unit)

    /** For the history. */
    fun visited(url: String, title: String)
    fun titled(url: String, title: String)

    /** What the site was allowed and refused; null — ask. */
    fun answer(site: String, wanted: Set<SiteAccess>): Boolean?
    fun remember(site: String, wanted: Set<SiteAccess>, allow: Boolean)

    val certificates: Certificates
}

/** The open profile, whichever it is now: its pages are closed before another one opens. */
object OpenProfile : PageStore {
    override val profile get() = AppData.profile.id
    override val incognito get() = false
    override val tabs get() = AppData.tabs
    override fun changeTabs(update: (Tabs) -> Tabs) = AppData.changeTabs(update)
    override fun tabState(id: String) = AppData.tabState(id)
    override fun saveTabState(id: String, state: ByteArray) = AppData.saveTabState(id, state)
    override fun forgetTabState(id: String) = AppData.forgetTabState(id)
    override fun tabShot(id: String) = AppData.tabShot(id)
    override fun saveTabShot(id: String, picture: ByteArray) = AppData.saveTabShot(id, picture)
    override fun deleteTabFiles(id: String) = AppData.deleteTabFiles(id)
    override fun renameTabFiles(old: String, new: String, done: () -> Unit) = AppData.renameTabFiles(old, new, done)
    override fun visited(url: String, title: String) = AppData.changeHistory { History.record(it, url, title, System.currentTimeMillis()) }
    override fun titled(url: String, title: String) = AppData.changeHistory { History.updateTitle(it, url, title) }
    override fun answer(site: String, wanted: Set<SiteAccess>) = AppData.siteAnswers.answer(site, wanted)
    override fun remember(site: String, wanted: Set<SiteAccess>, allow: Boolean) = AppData.changeSiteAnswers { it.with(site, wanted, allow) }
    override val certificates = Certificates()
}

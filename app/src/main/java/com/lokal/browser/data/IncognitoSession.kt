package com.lokal.browser.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.lokal.browser.web.Certificates
import com.lokal.browser.web.hostOf
import java.util.concurrent.ConcurrentHashMap

/**
 * One incognito session, from the first tab to the last: everything its tabs leave is here, in memory, and nothing of it is ever written.
 * It belongs to no profile of ours and outlives a change of profiles. [profile] — its own one in the WebView, a new one each time.
 * Who begins and ends it — `profiles/Incognito`.
 */
class IncognitoSession(override val profile: String = newId()) : PageStore {
    init { require(isId(profile)) { "Not an incognito id" } }

    override val incognito get() = true

    override var tabs by mutableStateOf(Tabs())
        private set
    override fun changeTabs(update: (Tabs) -> Tabs) { if (!over) tabs = update(tabs) }

    /** Everything is forgotten; whoever still holds the session leaves nothing in it any more. */
    @Volatile
    var over = false
        private set

    private val states = HashMap<String, ByteArray>()
    private val shots = ConcurrentHashMap<String, ByteArray>()
    private val icons = mutableStateMapOf<String, Pair<String, ImageBitmap>>()
    private var answers = SiteAnswers()
    override val certificates = Certificates()

    fun has(id: String) = tabs.items.any { it.id == id }

    override fun tabState(id: String) = states[id]
    override fun saveTabState(id: String, state: ByteArray) { if (has(id)) states[id] = state }
    override fun forgetTabState(id: String) { states -= id }

    override fun tabShot(id: String) = shots[id]
    override fun saveTabShot(id: String, picture: ByteArray) { if (has(id)) shots[id] = picture }

    override fun deleteTabFiles(id: String) {
        states -= id
        shots -= id
        icons -= id
    }

    override fun renameTabFiles(old: String, new: String, done: () -> Unit) {
        states.remove(old)?.let { states[new] = it }
        shots.remove(old)?.let { shots[new] = it }
        icons.remove(old)?.let { icons[new] = it }
        done()
    }

    override fun visited(url: String, title: String) = Unit
    override fun titled(url: String, title: String) = Unit

    override fun answer(site: String, wanted: Set<SiteAccess>) = answers.answer(site, wanted)
    override fun remember(site: String, wanted: Set<SiteAccess>, allow: Boolean) { if (!over) answers = answers.with(site, wanted, allow) }

    /** The icon the page [url] of a tab has given: icons of sites in the profile's files are neither read nor changed. */
    fun keepIcon(id: String, url: String, icon: ImageBitmap) { if (has(id)) icons[id] = hostOf(url) to icon }

    /** Null — none, or it is of the site the tab has left. */
    fun iconOf(tab: TabState): ImageBitmap? = icons[tab.id]?.takeIf { it.first == hostOf(tab.url) }?.second

    fun end() {
        tabs = Tabs()
        over = true
        states.clear()
        shots.clear()
        icons.clear()
        answers = SiteAnswers()
        certificates.reset()
    }

    companion object {
        private const val PREFIX = "incognito-"
        private val ID = Regex("$PREFIX[0-9a-f]{32}")

        fun newId() = PREFIX + ProfileInfo.newId()

        /** Only such a profile of the WebView may be wiped as incognito's. */
        fun isId(id: String) = ID.matches(id)
    }
}

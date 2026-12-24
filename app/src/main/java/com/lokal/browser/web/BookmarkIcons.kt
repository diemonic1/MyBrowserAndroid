package com.lokal.browser.web

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.Recent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Icons of bookmarks as the PC shows them (its TabIcons.cs `BookmarkIcons`): first the page's own one, `bookmark-icons/p_<sha1 of the address>.png`
 * — chosen by hand or imported on the PC, comes with the sync — and only without it the site's ([SiteIcons]). Main thread only.
 */
object BookmarkIcons {
    private const val FOLDER = "bookmark-icons/"
    private const val IN_MEMORY = 300

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** By the file. */
    private val icons = mutableStateMapOf<String, ImageBitmap>()
    private val recent = Recent<String>(IN_MEMORY)
    /** File → whether an icon was looked for on the site too. */
    private val asked = HashMap<String, Boolean>()

    fun reset() {
        scope.coroutineContext.cancelChildren()
        icons.clear()
        recent.clear()
        asked.clear()
    }

    fun of(url: String): ImageBitmap? = icons[path(url)] ?: SiteIcons.of(url)

    /** [fetch] — the site's icon may be taken from the site, if there is neither. */
    fun request(url: String, fetch: Boolean) {
        val path = path(url)
        touch(path)
        val before = asked[path]
        if (icons[path] == null && (before == null || fetch && !before)) {
            asked[path] = fetch
            read(path) { if (it == null) SiteIcons.request(url, fetch) }
        } else if (icons[path] == null) SiteIcons.request(url, fetch) // may have been let go of there
    }

    /** These files came from another device. */
    fun changed(paths: Set<String>) { for (path in asked.keys.filter { it in paths }) read(path) {} }

    private fun read(path: String, then: (ImageBitmap?) -> Unit) {
        val files = AppData.files
        scope.launch {
            val icon = withContext(Dispatchers.IO) { files.read(path)?.let(IconFetch::decode) }?.asImageBitmap()
            if (icon != null) icons[path] = icon
            then(icon)
        }
    }

    private fun touch(path: String) {
        val old = recent.touch(path) ?: return
        icons.remove(old)
        asked.remove(old)
    }

    internal fun path(url: String): String =
        FOLDER + "p_" + MessageDigest.getInstance("SHA-1").digest(Bookmarks.key(url).toByteArray()).joinToString("") { "%02x".format(it) } + ".png"
}

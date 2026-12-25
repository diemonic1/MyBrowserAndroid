package com.lokal.browser.web

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.Recent
import com.lokal.browser.errors.ErrorReports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

/**
 * Icons of pages as on the PC (its TabIcons.cs `BookmarkIcons`): first the page's own one, and only without it the site's ([SiteIcons]) — pages of one
 * site may be different programs (`name.github.io/…`). A page that is a bookmark or a button of the main screen keeps its icon in
 * `bookmark-icons/p_<sha1 of the address>.png`, common with the PC, each time it is opened; one chosen by hand on the PC (`pinned.txt`) is never
 * changed. Icons of other pages are remembered till the end of the run. Main thread only.
 */
object BookmarkIcons {
    private const val FOLDER = "bookmark-icons/"
    private const val PINNED = FOLDER + "pinned.txt"
    private const val IN_MEMORY = 300

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** By the file. */
    private val icons = mutableStateMapOf<String, ImageBitmap>()
    private val recent = Recent<String>(IN_MEMORY)
    /** File → whether an icon was looked for on the site too. */
    private val asked = HashMap<String, Boolean>()
    /** Files of [icons] that aren't on the disk: the page may become a bookmark or a button later. */
    private val unsaved = HashSet<String>()
    /** Addresses ([Bookmarks.key]) with an icon chosen by hand. */
    private var pinned: Set<String>? = null
    /** In turn: of two icons the last must stay. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val disk = Dispatchers.IO.limitedParallelism(1)

    fun reset() {
        scope.coroutineContext.cancelChildren()
        icons.clear()
        recent.clear()
        asked.clear()
        unsaved.clear()
        pinned = null
    }

    fun of(url: String): ImageBitmap? = icons[path(url)] ?: SiteIcons.of(url)

    /** [fetch] — the site's icon may be taken from the site, if there is neither. */
    fun request(url: String, fetch: Boolean) {
        val path = path(url)
        touch(path)
        if (path in unsaved && savedAs(url).isNotEmpty()) save(url, icons[path] ?: return)
        val before = asked[path]
        if (icons[path] == null && (before == null || fetch && !before)) {
            asked[path] = fetch
            read(path) { if (it == null) SiteIcons.request(url, fetch) }
        } else if (icons[path] == null) SiteIcons.request(url, fetch) // may have been let go of there
    }

    /** These files came from another device. */
    fun changed(paths: Set<String>) {
        if (PINNED in paths) pinned = null
        for (path in (asked.keys + icons.keys).filter { it in paths }) read(path) {}
    }

    /** An open page gave its icon. */
    fun fromPage(url: String, icon: Bitmap) {
        if (hostOf(url).isEmpty() || icon.width < 8) return
        val image = IconFetch.shrink(icon).asImageBitmap()
        val files = AppData.files
        scope.launch {
            val chosen = pinned(files)
            for (address in savedAs(url).ifEmpty { listOf(url) }) {
                val path = path(address)
                // The site's main page is the site: a larger icon of the site itself is better.
                if (Bookmarks.key(address) in chosen || icons[path] == null && isRoot(address) && (SiteIcons.of(address)?.width ?: 0) > image.width) continue
                icons[path] = image
                unsaved += path
                touch(path)
            }
            save(url, image)
        }
    }

    /** Bookmarks and buttons that lead to this page. */
    private fun savedAs(url: String): List<String> =
        (AppData.bookmarks.items.values.mapNotNull { it.url } + AppData.home.map { it.url }).filter { isSamePage(it, url) }.distinctBy(Bookmarks::key)

    private fun save(url: String, image: ImageBitmap) {
        val files = AppData.files
        val paths = savedAs(url).map(::path).filter(unsaved::remove)
        if (paths.isEmpty()) return
        scope.launch {
            val changed = withContext(disk) {
                val png = IconFetch.png(image.asAndroidBitmap())
                try {
                    paths.filterNot { png.contentEquals(files.read(it)) }.onEach { files.write(it, png) }.isNotEmpty()
                } catch (e: IOException) {
                    ErrorReports.report(e, unhandled = false)
                    false
                }
            }
            if (changed) AppData.onEdit(true)
        }
    }

    private suspend fun pinned(files: ProfileFiles): Set<String> = pinned
        ?: withContext(disk) { files.read(PINNED)?.toString(Charsets.UTF_8).orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }.also { pinned = it }

    private fun read(path: String, then: (ImageBitmap?) -> Unit) {
        val files = AppData.files
        scope.launch {
            val icon = withContext(disk) { files.read(path)?.let(IconFetch::decode) }?.asImageBitmap()
            // An open page may have given a newer one meanwhile.
            if (icon != null && path !in unsaved) icons[path] = icon
            then(icon)
        }
    }

    private fun touch(path: String) {
        val old = recent.touch(path) ?: return
        icons.remove(old)
        asked.remove(old)
        unsaved.remove(old)
    }

    internal fun isRoot(url: String): Boolean = Bookmarks.key(url).substringAfter("://").none { it == '/' || it == '?' }

    internal fun path(url: String): String =
        FOLDER + "p_" + MessageDigest.getInstance("SHA-1").digest(Bookmarks.key(url).toByteArray()).joinToString("") { "%02x".format(it) } + ".png"
}

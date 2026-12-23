package com.lokal.browser.web

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.data.AppData
import com.lokal.browser.data.JsonStore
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
import java.net.URL
import java.util.Collections

/**
 * Icons of sites: `tab-icons/<site>.png` of the profile, as on the PC (SYNC.md, 5.2). They come from the pages the user opens;
 * for a button whose site has none — once in the background from the site's root.
 */
@OptIn(ExperimentalCoroutinesApi::class)
object SiteIcons {
    private const val FOLDER = "tab-icons/"
    private const val MISSES = "icon-misses.json"
    private const val RETRY_MS = 7L * 24 * 3600 * 1000
    /** Bigger ones aren't looked for. */
    private const val ENOUGH = 64
    /** Several times more than there may be on the screen: those on it must stay. */
    private const val IN_MEMORY = 300

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val net = Dispatchers.IO.limitedParallelism(3)
    private val icons = mutableStateMapOf<String, ImageBitmap>()
    /** Hosts of [icons], the last asked for is the last: up to 64 KB each, so not all sites of a long history stay. */
    private val recent = Recent<String>(IN_MEMORY)
    /** Being read or asked for, or already looked for this run. */
    private val asked = HashSet<String>()
    private val askedAddresses = Collections.synchronizedSet(HashSet<String>())

    /** Another profile is open. */
    fun reset() {
        scope.coroutineContext.cancelChildren()
        icons.clear()
        recent.clear()
        asked.clear()
        askedAddresses.clear()
    }

    /** For the screen; null — none (yet). */
    fun of(url: String): ImageBitmap? = icons[hostOf(url)]

    /** Reads the icon from the disk; [fetch] — and gets it from the site if there is none. */
    fun request(url: String, fetch: Boolean) {
        val host = hostOf(url)
        if (host.isEmpty()) return
        touch(host)
        if (!asked.add("$fetch $host")) return
        val files = AppData.files
        scope.launch {
            if (icons[host] == null) withContext(disk) { read(files, host) }?.let { put(host, it.asImageBitmap()) }
            if (!fetch || icons[host] != null || LocalNetwork.isLocalName(host)) return@launch
            if (withContext(disk) { missedLately(files, host) }) return@launch
            // A bookmark's address may be anything, even one that isn't an address.
            val root = runCatching { rootOf(url) }.getOrNull() ?: return@launch
            val icon = withContext(net) { IconFetch.best(root) }
            if (icon == null) withContext(disk) { remember(files, host) } else keep(files, host, icon)
        }
    }

    /** Files of these icons came from another device. */
    fun changed(paths: Set<String>) {
        // Also of those looked for in vain: they may be on the screen now.
        val hosts = (icons.keys + asked.map { it.substringAfter(' ') }).filter { path(it) in paths }
        val files = AppData.files
        for (host in hosts) scope.launch { withContext(disk) { read(files, host) }?.let { put(host, it.asImageBitmap()) } }
    }

    /** An open page gave its icon; usually small. */
    fun fromPage(url: String, icon: Bitmap) {
        val host = hostOf(url)
        if (host.isEmpty() || icon.width < 8) return
        val files = AppData.files
        // The engine may recycle its own.
        val copy = icon.copy(Bitmap.Config.ARGB_8888, false) ?: return
        scope.launch { keep(files, host, IconFetch.shrink(copy)) }
    }

    /** An open page named a big icon. */
    fun fromPage(url: String, address: String) {
        val host = hostOf(url)
        if (host.isEmpty() || !askedAddresses.add(address)) return
        val files = AppData.files
        scope.launch {
            val old = icons[host] ?: withContext(disk) { read(files, host) }?.asImageBitmap()?.also { put(host, it) }
            if (old != null && old.width >= ENOUGH) return@launch
            withContext(net) { IconFetch.one(address) }?.let { keep(files, host, it) }
        }
    }

    private fun put(host: String, icon: ImageBitmap) {
        icons[host] = icon
        touch(host)
    }

    /** The one forgotten is read from the disk when it is asked for again. */
    private fun touch(host: String) {
        val old = recent.touch(host) ?: return
        icons.remove(old)
        asked.remove("true $old")
        asked.remove("false $old")
    }

    private suspend fun keep(files: ProfileFiles, host: String, icon: Bitmap) {
        val saved = withContext(disk) {
            val old = read(files, host)
            if (old != null && old.width >= icon.width) return@withContext null
            try {
                files.write(path(host), IconFetch.png(icon))
            } catch (e: IOException) {
                ErrorReports.report(e, unhandled = false)
            }
            icon
        }
        if (saved != null) {
            put(host, saved.asImageBitmap())
            AppData.onEdit(true)
        }
    }

    private fun read(files: ProfileFiles, host: String): Bitmap? = files.read(path(host))?.let(IconFetch::decode)

    private fun store(files: ProfileFiles) = JsonStore(files, MISSES)
    private fun missedLately(files: ProfileFiles, host: String) = System.currentTimeMillis() - store(files).read().optLong(host) < RETRY_MS
    private fun remember(files: ProfileFiles, host: String) = store(files).run { write(read().put(host, System.currentTimeMillis())) }

    /** Without the name and password, if the address had them. */
    internal fun rootOf(url: String): String = URL(url).let { u -> "${u.protocol}://${u.host}${if (u.port < 0) "" else ":${u.port}"}/" }

    internal fun path(host: String): String = FOLDER + host.map { if (it.isLetterOrDigit() || it == '.' || it == '-') it else '_' }.joinToString("") + ".png"
}

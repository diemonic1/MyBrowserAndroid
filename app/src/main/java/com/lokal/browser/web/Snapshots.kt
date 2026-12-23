package com.lokal.browser.web

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.data.AppData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Pictures of pages for the tab cards (docs/agents/TABS.md): taken from the screen at the moment the page leaves it, kept in
 * `tab-shots/<tab>` and, the last used ones, in memory. Main thread only.
 */
object Snapshots {
    private const val WIDTH = 540
    /** A card's height to its width. */
    const val RATIO = 4f / 3
    /** About 1.5 MB each. */
    private const val IN_MEMORY = 24

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private val images = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, ImageBitmap>) = size > IN_MEMORY
    }
    private val versions = mutableStateMapOf<String, Int>()

    /** Changes when the tab gets a new picture. */
    fun version(id: String): Int = versions[id] ?: 0

    /** At once, if it is in memory. */
    fun peek(id: String): ImageBitmap? = images[id]

    suspend fun load(id: String): ImageBitmap? {
        peek(id)?.let { return it }
        val before = version(id)
        val image = withContext(Dispatchers.IO) { AppData.tabShot(id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }?.asImageBitmap()
        // A newer one could have come meanwhile.
        if (image != null && version(id) == before) images[id] = image
        return peek(id) ?: image
    }

    /** [page] is on the screen now. What the next frame shows doesn't get into the picture: the screen still holds the last one. */
    fun take(page: Page, activity: Activity) {
        val web = page.web
        val height = minOf(web.height - web.bottomInset, (web.width * RATIO).toInt())
        if (page.isBlank || !web.isAttachedToWindow || web.width <= 0 || height <= 0) return
        val at = IntArray(2).also(web::getLocationInWindow)
        val area = Rect(at[0], at[1], at[0] + web.width, at[1] + height)
        val picture = Bitmap.createBitmap(WIDTH, (WIDTH * height / web.width).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val id = page.tabId
        try {
            PixelCopy.request(activity.window, area, picture, { if (it == PixelCopy.SUCCESS) keep(id, picture) }, main)
        } catch (_: IllegalArgumentException) {
            // The window has nothing drawn yet or already.
        }
    }

    fun forget(id: String) {
        images.remove(id)
        versions.remove(id)
    }

    /** A closed tab is back under another id. */
    fun rename(old: String, new: String) {
        images.remove(old)?.let { images[new] = it }
        versions.remove(old)?.let { versions[new] = it }
        // A card that has looked for its picture too early looks again.
        AppData.renameTabFiles(old, new) { main.post { if (AppData.tabs.items.any { it.id == new }) versions[new] = version(new) + 1 } }
    }

    fun trim() = images.clear()

    /** Another profile is open. */
    fun reset() {
        scope.coroutineContext.cancelChildren()
        images.clear()
        versions.clear()
    }

    private fun keep(id: String, picture: Bitmap) {
        if (AppData.tabs.items.none { it.id == id }) return
        images[id] = picture.asImageBitmap()
        val version = version(id) + 1
        versions[id] = version
        scope.launch {
            val bytes = withContext(Dispatchers.Default) { webp(picture) }
            if (version(id) == version) AppData.saveTabShot(id, bytes)
        }
    }

    private fun webp(picture: Bitmap): ByteArray {
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        return ByteArrayOutputStream().also { picture.compress(format, 80, it) }.toByteArray()
    }
}

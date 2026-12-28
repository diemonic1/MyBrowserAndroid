package com.lokal.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.lokal.browser.BrowserApp
import com.lokal.browser.downloads.SavedFile
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.web.BrowserWebView
import com.lokal.browser.web.Page
import com.lokal.browser.web.PageShooter
import com.lokal.browser.web.PageShot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import kotlin.coroutines.resume

private val scope = MainScope()

/** "Screenshot with scrolling" of the menu: while the page is stretched, its own picture lies over it ([PageShotCover]). */
internal fun takePageShot(page: Page, activity: Activity) {
    if (page.shooting) return
    page.shooting = true
    scope.launch {
        try {
            // The menu gets out of the picture first.
            delay(Motion.MOVE + 80L)
            page.cover = screenOf(page.web, activity)?.asImageBitmap()
            delay(50)
            val shot = PageShooter.take(page.web).also { it.incognito = page.incognito }
            if (Ui.nav.current == Screen.Page) Ui.shot = shot
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            toast(L.t("page_shot.no_memory"))
        } catch (_: Exception) {
            toast(L.t("page_shot.failed"))
        } finally {
            page.cover = null
            page.shooting = false
        }
    }
}

private suspend fun screenOf(web: BrowserWebView, activity: Activity): Bitmap? {
    if (!web.isAttachedToWindow || web.width <= 0 || web.height <= 0) return null
    val at = IntArray(2).also(web::getLocationInWindow)
    val picture = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { go ->
        try {
            PixelCopy.request(activity.window, Rect(at[0], at[1], at[0] + web.width, at[1] + web.height), picture, {
                if (go.isActive) go.resume(picture.takeIf { _ -> it == PixelCopy.SUCCESS })
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) { go.resume(null) }
    }
}

/** Lies over the page while its picture is being taken. */
@Composable
internal fun PageShotCover(picture: ImageBitmap) {
    Box(Modifier.fillMaxSize().background(Lk.bg).blockTouches()) {
        Image(picture, null, Modifier.fillMaxWidth(), Alignment.TopCenter, ContentScale.FillWidth)
    }
}

/** The picture of the page over the whole screen: look through, save, copy. */
@Composable
internal fun PageShotView(shot: PageShot, onClose: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun run(failed: String, action: suspend () -> String) {
        busy = true
        scope.launch {
            try { toast(action()) } catch (e: CancellationException) { throw e } catch (_: Exception) { toast(failed) }
            busy = false
        }
    }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(L.t("page_shot.title"), style = Lk.sansStyle(17.sp, FontWeight.SemiBold, Lk.white))
                Text("${shot.width} × ${shot.height}" + if (shot.cut) " · " + L.t("page_shot.cut") else "", style = Lk.sansStyle(13.sp, color = Lk.muted))
            }
            IconBtn(Lucide.X, onClose, Modifier.label(L.t("common.close")))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
            items(shot.bands) { band -> Image(remember(band) { band.asImageBitmap() }, null, Modifier.fillMaxWidth().aspectRatio(band.width.toFloat() / band.height), contentScale = ContentScale.FillBounds) }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp, Alignment.End)) {
            PillButton(L.t("page_shot.copy"), enabled = !busy) { run(L.t("page_shot.copy_failed")) { copy(shot); L.t("common.copied") } }
            PillButton(L.t("common.save"), filled = true, enabled = !busy) { run(L.t("page_shot.save_failed")) { L.t("page_shot.saved", "file" to save(shot)) } }
        }
    }
}

private suspend fun save(shot: PageShot): String = withContext(Dispatchers.IO) {
    val file = SavedFile.create(BrowserApp.instance, shot.fileName, "image/png")
    try {
        object : OutputStream() {
            override fun write(b: Int) = file.write(byteArrayOf(b.toByte()), 1)
            override fun write(b: ByteArray, off: Int, len: Int) = file.write(if (off == 0) b else b.copyOfRange(off, off + len), len)
        }.buffered(1 shl 16).let { shot.writePng(it); it.flush() }
        file.finish() ?: shot.fileName
    } catch (e: Throwable) {
        file.discard()
        throw e
    }
}

/** Another program takes the picture from our file, so it stays until the next one. */
private suspend fun copy(shot: PageShot) {
    val app = BrowserApp.instance
    val uri = withContext(Dispatchers.IO) {
        val folder = File(app.cacheDir, "shots").run { deleteRecursively(); if (shot.incognito) File(app.cacheDir, Incognito.SHOTS) else this }.apply { mkdirs() }
        val file = File(folder, shot.fileName)
        file.outputStream().buffered(1 shl 16).use(shot::writePng)
        FileProvider.getUriForFile(app, app.packageName + ".files", file)
    }
    app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(app.contentResolver, L.t("page_shot.clipboard_label"), uri))
}

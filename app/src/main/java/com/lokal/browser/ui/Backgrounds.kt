package com.lokal.browser.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.BrowserApp
import com.lokal.browser.R
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorReports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max

/** The main screen's picture and its blurred copy for under the panel (made once: works on every Android and costs nothing to draw). */
object Backgrounds {
    class Picture(val image: ImageBitmap, val blurred: ImageBitmap)

    private const val PREFIX = "background-"
    private const val BLUR_WIDTH = 90

    var current by mutableStateOf<Picture?>(null)
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun load() {
        scope.launch {
            val name = AppData.settings.homeBackground
            current = withContext(Dispatchers.IO) {
                val own = name?.let { AppData.common.read(it) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                picture(own ?: BitmapFactory.decodeResource(BrowserApp.instance.resources, R.drawable.default_background))
            }
        }
    }

    /** A picture from the gallery. */
    fun choose(uri: Uri) {
        scope.launch {
            try {
                val (name, picture) = withContext(Dispatchers.IO) {
                    val bitmap = decode(uri)
                    // Another name every time: the old picture stays whole until the settings are written.
                    val name = "$PREFIX${System.currentTimeMillis()}.webp"
                    AppData.common.write(name, webp(bitmap))
                    name to picture(bitmap)
                }
                use(name, picture)
            } catch (e: Exception) {
                // Broken or unknown pictures come in many kinds of exceptions.
                if (e !is IOException) ErrorReports.report(e, unhandled = false)
                toast("Не получилось открыть эту картинку")
            }
        }
    }

    fun reset() {
        scope.launch {
            use(null, withContext(Dispatchers.IO) { picture(BitmapFactory.decodeResource(BrowserApp.instance.resources, R.drawable.default_background)) })
        }
    }

    private suspend fun use(name: String?, picture: Picture) {
        AppData.change { it.copy(homeBackground = name) }
        current = picture
        withContext(Dispatchers.IO) {
            for (file in AppData.common.list("")) if (file.startsWith(PREFIX) && file != name) AppData.common.delete(file)
        }
    }

    /** No bigger than the screen needs. */
    private fun decode(uri: Uri): Bitmap {
        val screen = BrowserApp.instance.resources.displayMetrics.let { max(it.widthPixels, it.heightPixels) }
        val resolver = BrowserApp.instance.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val k = screen.toFloat() / minOf(info.size.width, info.size.height).coerceAtLeast(1)
                if (k < 1) decoder.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            }
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("No picture")
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (minOf(size.outWidth, size.outHeight) / (inSampleSize * 2) >= screen) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("Not a picture")
    }

    private fun webp(bitmap: Bitmap): ByteArray {
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        return ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()
    }

    private fun picture(bitmap: Bitmap): Picture {
        var small = bitmap
        // By halves, or thin details turn into noise.
        while (small.width / 2 >= BLUR_WIDTH) small = Bitmap.createScaledBitmap(small, small.width / 2, (small.height / 2).coerceAtLeast(1), true)
        val w = small.width
        val h = small.height
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(3) { Blur.box(pixels, w, h, (w / 30).coerceAtLeast(1)) }
        return Picture(bitmap.asImageBitmap(), Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap())
    }
}

/** Box blur in place; three in a row look like a Gaussian one. */
object Blur {
    fun box(pixels: IntArray, w: Int, h: Int, radius: Int) {
        val line = IntArray(max(w, h))
        for (y in 0 until h) line(pixels, y * w, 1, w, radius, line)
        for (x in 0 until w) line(pixels, x, w, h, radius, line)
    }

    private fun line(p: IntArray, start: Int, step: Int, n: Int, r: Int, out: IntArray) {
        fun at(i: Int) = p[start + i.coerceIn(0, n - 1) * step]
        var red = 0; var green = 0; var blue = 0
        fun add(c: Int, sign: Int) { red += sign * (c shr 16 and 255); green += sign * (c shr 8 and 255); blue += sign * (c and 255) }
        for (i in -r..r) add(at(i), 1)
        val size = 2 * r + 1
        for (i in 0 until n) {
            out[i] = (255 shl 24) or (red / size shl 16) or (green / size shl 8) or (blue / size)
            add(at(i + r + 1), 1)
            add(at(i - r), -1)
        }
        for (i in 0 until n) p[start + i * step] = out[i]
    }
}

package com.lokal.browser.web

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.l10n.L
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Search by a picture from the phone (PC MainWindow.ImageSearch.cs; how it gets to the engines — docs/agents/WEBVIEW.md). Google takes it
 * with a form that sends itself, as Chrome does; Yandex has no such address, so its page gets the file as if the user had chosen it there.
 */
class PhotoSearch(val engine: SearchEngine, private val jpeg: ByteArray, private val width: Int, private val height: Int) {
    val start: String get() = if (engine == SearchEngine.Google) GOOGLE else YANDEX

    private val base64: String get() = Base64.encodeToString(jpeg, Base64.NO_WRAP)

    /** The page that sends the picture to Google; its address is [GOOGLE]. */
    fun googlePage(now: Long): String = """<!doctype html><meta charset=utf-8><body style="background:#161616">
<form method=post enctype=multipart/form-data action="$GOOGLE_FORM$now">
<input type=file name=encoded_image hidden><input type=hidden name=processed_image_dimensions value="$width,$height"></form>
<script>$FILE
document.querySelector('input').files=data.files;document.querySelector('form').submit()</script>""".replace(PICTURE, base64)

    /** Gives the file to Yandex's page: as if it was pasted ([paste]) or chosen in its field. */
    fun yandexScript(paste: Boolean): String = ("(()=>{$FILE\n" + if (paste) "document.body.dispatchEvent(new ClipboardEvent('paste',{clipboardData:data,bubbles:true}))" else
        "const f=$FIELD;f.files=data.files;for(const n of ['input','change'])f.dispatchEvent(new Event(n,{bubbles:true}))").plus("})()").replace(PICTURE, base64)

    companion object {
        const val GOOGLE = "https://lens.google.com/"
        const val YANDEX = "https://yandex.ru/images/"
        /** As it stands in the page: with `&amp;`. */
        internal val GOOGLE_FORM get() = "https://lens.google.com/v3/upload?ep=ccm&amp;re=dcsp&amp;s=4&amp;hl=${L.web}&amp;st="
        /** The engines look at a smaller one anyway, and it is sent faster. */
        private const val MAX_SIDE = 1600
        private const val PICTURE = "%picture%"
        private const val FIELD = "document.querySelector('input[type=file]')"
        private const val FILE = "const data=new DataTransfer();data.items.add(new File([Uint8Array.from(atob('$PICTURE'),c=>c.charCodeAt(0))],'image.jpg',{type:'image/jpeg'}));"
        const val YANDEX_READY = "document.readyState==='complete'&&!!$FIELD"

        /** The page of Yandex has moved on from where the picture was given to it. */
        fun isYandexResult(url: String): Boolean = hostOf(url).startsWith("yandex.") && Regex("[?&](cbir_id|rpt=imageview|cbir_page)").containsMatchIn(url)

        /** Sizes no bigger than [max] by the longer side. */
        fun fit(width: Int, height: Int, max: Int = MAX_SIDE): Pair<Int, Int> {
            val side = maxOf(width, height)
            if (side <= max) return width to height
            return Pair((width.toLong() * max / side).toInt().coerceAtLeast(1), (height.toLong() * max / side).toInt().coerceAtLeast(1))
        }

        /** Not on the main thread. */
        fun read(uri: Uri, engine: SearchEngine): PhotoSearch {
            val bytes = BrowserApp.instance.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("No picture")
            val picture = decode(bytes)
            // JPEG has no transparency: without this it turns black.
            val flat = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(picture, 0f, 0f, null) }
            val jpeg = ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
            return PhotoSearch(engine, jpeg, flat.width, flat.height)
        }

        private fun decode(bytes: ByteArray): Bitmap {
            if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = fit(info.size.width, info.size.height)
                decoder.setTargetSize(w, h)
            }
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (maxOf(size.outWidth, size.outHeight) / (inSampleSize * 2) >= MAX_SIDE) inSampleSize *= 2
            }
            val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("Not a picture")
            val (w, h) = fit(picture.width, picture.height)
            return Bitmap.createScaledBitmap(picture, w, h, true)
        }
    }
}

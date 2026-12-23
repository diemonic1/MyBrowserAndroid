package com.lokal.browser.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.profiles.ProfileSealing
import com.lokal.browser.web.IconFetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs

/** Pictures of profiles: `avatar.png` in the folder of each, open even with a password; a square of 128, as on the PC. */
object Avatars {
    private const val SIZE = 128
    private val scope = MainScope()
    /** Null — looked for, there is none. */
    private val images = mutableStateMapOf<String, ImageBitmap?>()

    fun of(id: String): ImageBitmap? = images[id]

    suspend fun load(id: String) {
        if (id in images) return
        val found = withContext(Dispatchers.IO) { read(id) }
        if (id !in images) images[id] = found
    }

    /** Another one came from another device. */
    fun changed(id: String) {
        scope.launch { images[id] = withContext(Dispatchers.IO) { read(id) } }
    }

    private fun read(id: String) = AppData.filesOf(id).read(ProfileSealing.AVATAR)?.let(IconFetch::decode)?.asImageBitmap()

    fun choose(id: String, uri: Uri) {
        scope.launch {
            try {
                images[id] = withContext(Dispatchers.IO) {
                    val square = square(decodePicture(uri, SIZE))
                    AppData.inOrder {
                        // It could have been deleted while the picture was being chosen.
                        if (AppData.profiles.of(id) == null) throw IOException("No such profile")
                        AppData.filesOf(id).write(ProfileSealing.AVATAR, IconFetch.png(square))
                    }
                    square.asImageBitmap()
                }
                AppData.onEdit(false)
            } catch (e: Exception) {
                // Broken or unknown pictures come in many kinds of exceptions.
                if (e !is IOException) ErrorReports.report(e, unhandled = false)
                toast("Не получилось открыть эту картинку")
            }
        }
    }

    fun remove(id: String) {
        images[id] = null
        scope.launch(Dispatchers.IO) { AppData.inOrder { AppData.filesOf(id).delete(ProfileSealing.AVATAR) }; AppData.onEdit(false) }
    }

    /** From the middle of the picture. */
    private fun square(b: Bitmap): Bitmap {
        val side = minOf(b.width, b.height)
        val cut = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(cut, SIZE, SIZE, true)
    }
}

private val Brand = listOf(0xFF5B8DEF, 0xFFE06C75, 0xFF56B68B, 0xFFD19A66, 0xFFA07AE0, 0xFF4FB3C9).map(::Color)

/** The colour goes with the name, the same one as on the PC (ColorText.cs `ForName`). */
internal fun brandIndex(name: String): Int = abs(name.fold(0) { h, c -> h * 31 + c.code } % Brand.size)

/** The picture of a profile, or its first letter. */
@Composable
fun ProfileBadge(p: ProfileInfo, size: Dp, modifier: Modifier = Modifier) {
    LaunchedEffect(p.id) { Avatars.load(p.id) }
    val image = Avatars.of(p.id)
    val name = p.name.trim()
    Box(modifier.size(size).clip(CircleShape).background(if (image == null) Brand[brandIndex(name)] else Color.Transparent), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.size(size), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        else Text(
            name.firstOrNull()?.uppercase() ?: "?",
            // The circle doesn't grow with the text of the phone.
            style = with(LocalDensity.current) { (size / 2).toSp() }.let { Lk.sansStyle(it, FontWeight.SemiBold, Color.White).copy(lineHeight = it) },
        )
    }
}

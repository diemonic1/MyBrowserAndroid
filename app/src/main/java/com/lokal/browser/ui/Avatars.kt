package com.lokal.browser.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.ProfileSealing
import com.lokal.browser.web.IconFetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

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
                toast(L.t("images.not_opened"))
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

/** `#RRGGBB`, already checked. */
internal fun colorOf(color: String) = Color(0xFF000000 or ProfileColor.rgb(color).toLong())
private val DarkLetter = Color(0xFF1A1A1A)
internal fun letterOn(color: String) = if (ProfileColor.needsDarkLetter(color)) DarkLetter else Color.White

/** The picture of a profile, or its first letter on its colour. */
@Composable
fun ProfileBadge(p: ProfileInfo, size: Dp, modifier: Modifier = Modifier) {
    LaunchedEffect(p.id) { Avatars.load(p.id) }
    val image = Avatars.of(p.id)
    // A new colour comes softly; another profile in the same place is another badge.
    key(p.id) {
        val color = ProfileColor.of(p)
        val back by animateColorAsState(colorOf(color), Motion.show(), label = "back")
        val ink by animateColorAsState(letterOn(color), Motion.show(), label = "letter")
        if (image != null) Image(image, null, modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        else LetterBadge(p.name, size, back, ink, modifier)
    }
}

@Composable
internal fun LetterBadge(name: String, size: Dp, back: Color, ink: Color, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(CircleShape).background(back), contentAlignment = Alignment.Center) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "?",
            // The circle doesn't grow with the text of the phone.
            style = with(LocalDensity.current) { (size / 2).toSp() }.let { Lk.sansStyle(it, FontWeight.SemiBold, ink).copy(lineHeight = it) },
        )
    }

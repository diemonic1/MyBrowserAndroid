package com.lokal.browser.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import com.lokal.browser.BrowserApp
import java.io.IOException

/** The flag of a language, assets/locales/flags/<code>.png: the language can be found without reading. No file — the sign of translation instead. */
@Composable
fun LanguageFlag(code: String?, size: Dp) {
    val flag = remember(code) {
        try {
            code?.let { c -> BrowserApp.instance.assets.open("locales/flags/$c.png").use(BitmapFactory::decodeStream) }?.asImageBitmap()
        } catch (_: IOException) { null }
    }
    if (flag != null) Image(flag, null, Modifier.size(size)) else Icon(Lucide.Languages, null, Modifier.size(size), tint = Lk.muted)
}

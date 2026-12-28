package com.lokal.browser.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import com.lokal.browser.BrowserApp

/** Everything the app itself copies. What is copied inside a page is put there by the WebView, past this (docs/agents/INCOGNITO.md). */
object CopyBuffer {
    /** [secret] — from incognito: Android doesn't show it after copying, and keyboards don't keep it in their history. It is pasted as usual. */
    fun put(data: ClipData, secret: Boolean) =
        BrowserApp.instance.getSystemService(ClipboardManager::class.java).setPrimaryClip(if (secret) data.secret() else data)

    // The name itself is of Android 13, but keyboards look at it on the older ones too.
    private val SENSITIVE = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"

    private fun ClipData.secret() = apply { description.extras = (description.extras ?: PersistableBundle()).apply { putBoolean(SENSITIVE, true) } }

    /** What is copied from our own fields inside [content]. */
    @Composable
    fun Fields(secret: Boolean, content: @Composable () -> Unit) {
        if (!secret) return content()
        val real = LocalClipboard.current
        val marking = remember(real) {
            object : Clipboard by real {
                override suspend fun setClipEntry(clipEntry: ClipEntry?) = real.setClipEntry(clipEntry?.apply { clipData.secret() })
            }
        }
        CompositionLocalProvider(LocalClipboard provides marking, content)
    }
}

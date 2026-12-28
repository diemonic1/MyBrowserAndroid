package com.lokal.browser.ui

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.lokal.browser.R
import com.lokal.browser.l10n.L
import com.lokal.browser.web.Browser
import com.lokal.browser.web.Page
import kotlin.math.roundToInt

/**
 * In the small window the page keeps the size it had, and its picture is made smaller so that the video, which is in its top left corner then
 * (web/PageVideo), takes the whole window. [size] — the place given to the page otherwise.
 */
fun Modifier.asVideoWindow(page: Page, size: MeasureScope.(Constraints) -> Constraints = { it }): Modifier = composed {
    val kept = remember { arrayOf(IntSize.Zero) }
    layout { content, all ->
        val video = page.video.now
        val own = kept[0]
        if (!Browser.small || own.width == 0 || own.height == 0) {
            val shown = content.measure(size(all))
            kept[0] = IntSize(shown.width, shown.height)
            layout(shown.width, all.maxHeight) { shown.place(0, 0) }
        } else {
            val shown = content.measure(Constraints.fixed(own.width, own.height))
            val shape = if (video != null && video.width > 0 && video.height > 0) video.width.toFloat() / video.height else all.maxWidth.toFloat() / all.maxHeight
            val width = minOf(own.width.toFloat(), own.height * shape)
            val scale = minOf(all.maxWidth / width, all.maxHeight / (width / shape))
            layout(all.maxWidth, all.maxHeight) {
                shown.placeWithLayer(((all.maxWidth - width * scale) / 2).roundToInt(), ((all.maxHeight - width / shape * scale) / 2).roundToInt()) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/** Picture in picture: the user leaves the app while a video plays, and it goes on in a small window (docs/agents/SAVED_PAGES.md). */
class VideoWindow(private val activity: ComponentActivity) {
    private val supported = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private val button = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { Browser.current?.video?.toggle() }
    }

    fun attach() {
        if (!supported) return
        ContextCompat.registerReceiver(activity, button, IntentFilter(BUTTON), ContextCompat.RECEIVER_NOT_EXPORTED)
        Browser.onVideo = ::update
    }

    fun detach() { if (supported) activity.unregisterReceiver(button) }

    /** The system must know beforehand whether to shrink the window. */
    private fun update() {
        if (!Browser.isIn(activity) || activity.isFinishing) return
        val page = Browser.withVideo ?: Browser.current?.takeIf { Browser.small }
        // An older Android asks only when the user leaves.
        if (Build.VERSION.SDK_INT >= 31 || Browser.small) set(params(page))
    }

    private fun set(params: PictureInPictureParams) {
        try {
            activity.setPictureInPictureParams(params)
        } catch (_: IllegalStateException) {
            // Turned off for the app in the phone's settings.
        }
    }

    /** Android 8–11; newer ones do it by themselves. */
    fun onLeave() {
        if (!supported || Build.VERSION.SDK_INT >= 31 || !Browser.isIn(activity)) return
        val page = Browser.withVideo ?: return
        try {
            activity.enterPictureInPictureMode(params(page))
        } catch (_: IllegalStateException) {
        }
    }

    fun onChanged(small: Boolean) {
        if (!Browser.isIn(activity)) return
        val page = Browser.current
        // Closed with its cross, not opened back.
        if (!small && !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) page?.video?.pause()
        Browser.shrink(small)
        update()
    }

    private fun params(page: Page?): PictureInPictureParams = PictureInPictureParams.Builder().apply {
        val video = page?.video?.now
        if (video != null && video.width > 0 && video.height > 0) {
            // The system refuses anything longer.
            val shape = (video.width.toFloat() / video.height).coerceIn(0.42f, 2.38f)
            setAspectRatio(Rational((shape * 1000).toInt(), 1000))
            if (!Browser.small && page.fullScreen == null) video.place?.let { p ->
                val web = page.web
                val at = IntArray(2).also(web::getLocationInWindow)
                val place = Rect((p[0] * web.width).toInt(), (p[1] * web.height).toInt(), ((p[0] + p[2]) * web.width).toInt(), ((p[1] + p[3]) * web.height).toInt())
                if (place.intersect(0, 0, web.width, web.height)) setSourceRectHint(place.apply { offset(at[0], at[1]) })
            }
            val name = if (video.going) L.t("video.pause") else L.t("video.resume")
            val icon = Icon.createWithResource(activity, if (video.going) R.drawable.ic_pause else R.drawable.ic_play)
            val press = PendingIntent.getBroadcast(activity, 0, Intent(BUTTON).setPackage(activity.packageName), PendingIntent.FLAG_IMMUTABLE)
            setActions(listOf(RemoteAction(icon, name, name, press)))
        }
        if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(page != null && video != null)
    }.build()

    private companion object {
        const val BUTTON = "com.lokal.browser.VIDEO_BUTTON"
    }
}

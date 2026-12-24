package com.lokal.browser.ui

import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lokal.browser.web.Browser

/** A video of the page over the whole screen, without the system bars; a wide one turns the screen. */
@Composable
fun FullScreenView() {
    val page = Browser.current ?: return
    val shown = page.fullScreen ?: return
    val activity = LocalActivity.current ?: return
    BackHandler { page.leaveFullScreen() }
    DisposableEffect(shown) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(shown, shown.wide) {
        if (shown.wide) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    key(shown) {
        Box(Modifier.fillMaxSize().zIndex(4f).appear().background(Color.Black).blockTouches()) {
            AndroidView(
                modifier = Modifier.fillMaxSize().asVideoWindow(page),
                factory = { context ->
                    FrameLayout(context).apply {
                        keepScreenOn = true
                        (shown.view.parent as? ViewGroup)?.removeView(shown.view)
                        addView(shown.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                },
                onRelease = { it.removeAllViews() },
            )
        }
    }
}

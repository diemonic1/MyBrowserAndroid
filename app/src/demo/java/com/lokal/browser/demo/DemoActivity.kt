package com.lokal.browser.demo

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.ext.Extensions
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.ui.App
import com.lokal.browser.ui.Backgrounds
import com.lokal.browser.ui.ClockFace
import com.lokal.browser.ui.Lk
import com.lokal.browser.ui.Screen
import com.lokal.browser.ui.Ui
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Takes the screenshots (tools/screenshots/shoot.py starts it): shows the app's own screens with [DemoData], goes through them and saves each as
 * files/shots/SK<n>.png. Only this window is copied, so nothing else on the phone (notifications, the status bar) gets into a picture;
 * the status bar is drawn here. Ends with files/shots/done or files/shots/error.
 */
class DemoActivity : ComponentActivity() {
    private val scope = MainScope()
    private val shots by lazy { File(filesDir, "shots") }

    /** Every phone gives the same layout: 384 dp wide, the normal size of text. */
    override fun attachBaseContext(base: Context) {
        val m = base.resources.displayMetrics
        super.attachBaseContext(base.createConfigurationContext(Configuration(base.resources.configuration).apply {
            densityDpi = minOf(m.widthPixels, m.heightPixels) * 160 / 384
            fontScale = 1f
        }))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            Box(Modifier.fillMaxSize()) {
                App()
                StatusBar()
            }
        }
        scope.launch {
            shots.deleteRecursively()
            shots.mkdirs()
            val result = runCatching { shootAll() }
            File(shots, if (result.isSuccess) "done" else "error").writeText(result.exceptionOrNull()?.stackTraceToString().orEmpty())
            finishAndRemoveTask()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private suspend fun shootAll() {
        until("the background is not read") { Backgrounds.current != null }
        shoot("SK1")
        pullDown()
        shoot("SK2")
        Ui.open(Screen.Extensions)
        until("the extensions are not read") { Extensions.loaded && Extensions.installed.isNotEmpty() }
        shoot("SK3")
        // Only in memory and only for this picture: nothing is connected, the demo version has no network.
        SyncHub.load()
        SyncHub.edit { it.copy(enabled = true, deviceName = "My Phone") }
        Ui.open(Screen.Tabs)
        shoot("SK4")
        SyncHub.edit { it.copy(enabled = false) }
    }

    private suspend fun until(problem: String, ready: () -> Boolean) {
        repeat(100) { if (ready()) return; delay(100) }
        error(problem)
    }

    private suspend fun shoot(name: String) {
        // Animations end, icons are read in the background.
        delay(1_500)
        val v = window.decorView
        val picture = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val copied = CompletableDeferred<Int>()
        PixelCopy.request(window, picture, { copied.complete(it) }, Handler(Looper.getMainLooper()))
        val code = copied.await()
        check(code == PixelCopy.SUCCESS) { "$name: PixelCopy error $code" }
        File(shots, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The finger brings the site buttons of the main screen down. */
    private suspend fun pullDown() {
        val v = window.decorView
        val down = SystemClock.uptimeMillis()
        fun touch(action: Int, part: Float) {
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, v.width / 2f, v.height * (0.3f + 0.5f * part), 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, 0f)
        for (i in 1..30) { delay(16); touch(MotionEvent.ACTION_MOVE, i / 30f) }
        touch(MotionEvent.ACTION_UP, 1f)
    }
}

/** The clock and the battery: the phone's own status bar is another window and isn't in the pictures. */
@Composable
private fun StatusBar() {
    val height = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Dark over a light picture, as the app asks of the phone (App.kt).
    val ink = if (Ui.nav.current == Screen.Home && Backgrounds.current?.isTopLight == true) Lk.bg else Lk.white
    Row(Modifier.fillMaxWidth().height(height).padding(horizontal = 24.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(ClockFace.time(ClockFace.now()), style = Lk.sansStyle(14.sp, FontWeight.SemiBold, ink))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(16.dp, 11.dp)) {
                for (i in 0..3) {
                    val h = size.height * (i + 1) / 4
                    drawRoundRect(ink, Offset(i * 4.4.dp.toPx(), size.height - h), Size(3.dp.toPx(), h), CornerRadius(1.dp.toPx()))
                }
            }
            Canvas(Modifier.size(24.dp, 12.dp)) {
                val w = size.width - 3.dp.toPx()
                drawRoundRect(ink, size = Size(w, size.height), cornerRadius = CornerRadius(3.5.dp.toPx()), style = Stroke(1.dp.toPx()))
                drawRoundRect(ink, Offset(2.dp.toPx(), 2.dp.toPx()), Size((w - 4.dp.toPx()) * 0.8f, size.height - 4.dp.toPx()), CornerRadius(2.dp.toPx()))
                drawRoundRect(ink, Offset(w + 1.dp.toPx(), size.height / 3), Size(2.dp.toPx(), size.height / 3), CornerRadius(1.dp.toPx()))
            }
        }
    }
}

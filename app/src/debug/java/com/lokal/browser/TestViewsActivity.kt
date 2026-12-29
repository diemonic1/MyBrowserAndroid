package com.lokal.browser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lokal.browser.ui.TestViews

/**
 * `adb shell am start -n com.daemonic.myBrowser/com.lokal.browser.TestViewsActivity --es view tabs`: what the phone may have nothing to show for, with invented
 * data; nothing of the user's is touched. `tabs` — tabs of another device, `home` — two columns of capsules under the glass, `journal`,
 * `address` — the address of a page being edited, `weather` — all the weather icons,
 * `shot` — the picture of a whole page, `colors` — profiles with colours and the palette: "Save" changes only the list on the screen.
 */
class TestViewsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val view = intent.getStringExtra("view").orEmpty()
        setContent { TestViews(view) }
    }
}

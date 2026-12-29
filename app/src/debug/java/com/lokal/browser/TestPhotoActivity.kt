package com.lokal.browser

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import com.lokal.browser.ui.openVoiceSearch
import com.lokal.browser.ui.searchPhoto
import java.io.File

/**
 * `adb shell am start -n com.diemonic.myBrowser/com.lokal.browser.TestPhotoActivity --es file test.jpg` — search by a picture from the app's `cache/`, as if it had
 * just been chosen: Android's own window shows the user's pictures and is not for checks over adb. The app must be running.
 * `--ez noVoice true` — the voice search on a phone where nothing recognizes speech.
 */
class TestPhotoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        if (intent.getBooleanExtra("noVoice", false)) return openVoiceSearch("com.lokal.browser.NOBODY")
        searchPhoto(Uri.fromFile(File(cacheDir, File(intent.getStringExtra("file") ?: return).name)))
    }
}

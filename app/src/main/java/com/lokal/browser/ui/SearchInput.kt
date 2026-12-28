package com.lokal.browser.ui

import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.l10n.L
import com.lokal.browser.web.Browser
import com.lokal.browser.web.FileChooser
import com.lokal.browser.web.PhotoSearch
import com.lokal.browser.web.SystemAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

// Other ways to search than typing: a picture ("+") and the voice.

fun openPhotoMenu() {
    // The answer comes later, from another window.
    val incognito = Ui.incognito
    Ui.menu = MenuSpec(L.t("photo_search.title"), null, listOf(
        MenuAction(Lucide.Camera, L.t("file_source.take_photo")) { FileChooser.photo(incognito) { if (it != null) searchPhoto(it, incognito) } },
        MenuAction(Lucide.Image, L.t("file_source.gallery")) { FileChooser.picture { if (it != null) searchPhoto(it, incognito) } },
    ))
}

private val scope = MainScope()

fun searchPhoto(uri: Uri, incognito: Boolean = Ui.incognito) {
    scope.launch {
        try {
            val engine = AppData.settings.imageSearchEngine
            val search = withContext(Dispatchers.IO) { PhotoSearch.read(uri, engine).also { FileChooser.forget(uri) } }
            // The engine takes its time, and all that is seen meanwhile is its usual page.
            toast(L.t("photo_search.sending"))
            if (Browser.openPhotoSearch(search, incognito)) Ui.open(Screen.Page)
        } catch (e: Exception) {
            // Broken or unknown pictures come in many kinds of exceptions.
            if (e !is IOException) ErrorReports.report(e, unhandled = false)
            toast(L.t("images.not_opened"))
        }
    }
}

/** Android's own window listens and turns the speech into text; the app needs no access to the microphone for it. */
fun openVoiceSearch(action: String = RecognizerIntent.ACTION_RECOGNIZE_SPEECH) {
    val incognito = Ui.incognito
    val intent = Intent(action)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, L.regional).putExtra(RecognizerIntent.EXTRA_PROMPT, L.t("voice.prompt"))
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    SystemAsk.open(intent, onNoApp = { toast(L.t("voice.no_app")) }) { result ->
        result?.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { openInput(it, incognito) }
    }
}

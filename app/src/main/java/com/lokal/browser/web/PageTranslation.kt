package com.lokal.browser.web

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewOutcomeReceiver
import com.lokal.browser.BrowserApp
import com.lokal.browser.l10n.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Translation of one page into the language of the app (PC PageTranslation.cs). Text goes to the translator only after the user asked and only
 * what is on the screen or near it, the rest — while scrolling. The script (assets/page-translate.js) lives in a world of its own: the
 * site doesn't see it and can't forbid it; the requests are the app's. Main thread only.
 */
class PageTranslation(web: WebView, private val tell: (String) -> Unit) {
    enum class State { None, Working, Translated, Failed }

    var state by mutableStateOf(State.None)
        private set
    /** The strip over the panel; closed by the user, the translation stays. */
    var stripShown by mutableStateOf(false)
        private set

    private val scope: CoroutineScope = MainScope()
    /** The main frame of the page that is open now. */
    private var frame: JavaScriptReplyProxy? = null
    private var job: Job? = null
    /** An answer the page owes; [asked] — to which question. */
    private var answer: CompletableDeferred<String>? = null
    private var asked = 0
    private val cache = HashMap<List<TextPart>, List<String>>()
    /** The language of what is in [cache]. */
    private var target = ""

    init { if (PageFiles.isSupported) attach(web) }

    @SuppressLint("RequiresFeature")
    private fun attach(web: WebView) {
        val everywhere = setOf("*")
        val world = WebViewCompat.getExecutionWorld(web, "mybrowser-translate")
        WebViewCompat.addWebMessageListener(web, "mybrowserTranslate", everywhere, world) { _, message, _, isMain, from ->
            val text = message.data
            if (isMain && text != null) onMessage(text, from)
        }
        WebViewCompat.addJavaScriptOnEvent(web, LINK, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, everywhere, world)
    }

    private fun onMessage(text: String, from: JavaScriptReplyProxy) {
        if (text == "hello") {
            // Another document.
            reset()
            frame = from
        } else if (text.substringBefore('\n') == "$asked") answer?.complete(text.substringAfter('\n'))
    }

    private fun reset() {
        job?.cancel()
        job = null
        cache.clear()
        state = State.None
        stripShown = false
    }

    fun closeStrip() { stripShown = false }

    fun close() = scope.cancel()

    fun start() {
        if (!PageFiles.isSupported) return tell(L.t("page.translation.webview_too_old"))
        val page = frame ?: return tell(L.t("page.not_opened_yet"))
        job?.cancel()
        if (target != L.web) { target = L.web; cache.clear() }
        state = State.Working
        stripShown = true
        job = scope.launch {
            try {
                translate(page)
            } catch (_: IOException) {
                // What is translated stays, no new requests; the strip offers to try again.
                state = State.Failed
                stripShown = true
            }
        }
    }

    fun showOriginal() {
        reset()
        frame?.run("restore")
    }

    private suspend fun translate(page: JavaScriptReplyProxy) {
        val script = withContext(Dispatchers.IO) { BrowserApp.instance.assets.open("page-translate.js").use { it.readBytes() }.toString(Charsets.UTF_8) }
        page.load(script)
        val sample = JSONObject(withTimeoutOrNull(10_000) { page.ask("sample") } ?: throw IOException("The page does not answer"))
        val chunks = sample.getJSONArray("chunks").let { a -> (0 until a.length()).map(a::getString) }
        val lang = withContext(Dispatchers.Default) { PageLanguage.of(chunks, sample.optString("lang"), detect = PageLanguage::detect) }
        if (lang !is PageLanguage.Answer.Foreign) {
            tell(if (lang == PageLanguage.Answer.Own) L.t("page.translation.already_own_language") else L.t("page.translation.no_text"))
            state = State.None
            stripShown = false
            return
        }
        page.run("start")
        // A failed part must stop the whole loop, so they share one scope.
        coroutineScope {
            val slots = Semaphore(3)
            while (true) {
                slots.acquire()
                val batch = page.ask("next")
                if (batch.isEmpty()) break
                launch {
                    try {
                        translate(page, JSONObject(batch), lang.lang)
                    } finally {
                        slots.release()
                    }
                }
            }
        }
    }

    private suspend fun translate(page: JavaScriptReplyProxy, batch: JSONObject, from: String) {
        val list = batch.getJSONArray("phrases")
        val phrases = (0 until list.length()).map { i ->
            val parts = list.getJSONArray(i)
            (0 until parts.length()).map { parts.getJSONObject(it).run { TextPart(getString("t"), getBoolean("b"), getBoolean("k")) } }
        }
        val missing = phrases.filter { it !in cache }.distinct()
        if (missing.isNotEmpty()) {
            val texts = withContext(Dispatchers.IO) { Translator.translate(missing, from, target, BrowserIdentity.userAgent) }
            if (cache.size > 20_000) cache.clear()
            missing.forEachIndexed { i, phrase -> cache[phrase] = texts[i] }
        }
        // Cleared by a neighbour between the two lines above — then these come from the page as they were.
        val texts = JSONArray(phrases.map { p -> JSONArray(cache[p] ?: p.map(TextPart::text)) })
        page.run("apply", JSONObject().put("id", batch.getInt("id")).put("texts", texts))
        if (state == State.Working) state = State.Translated
    }

    private suspend fun JavaScriptReplyProxy.ask(what: String): String {
        val waited = CompletableDeferred<String>()
        answer = waited
        run(what, id = ++asked)
        return waited.await()
    }

    private fun JavaScriptReplyProxy.run(what: String, value: Any = "", id: Int = 0) {
        postMessage(JSONObject().put("what", what).put("id", id).put("value", value).toString())
    }

    @SuppressLint("RequiresFeature")
    private suspend fun JavaScriptReplyProxy.load(script: String) {
        val done = CompletableDeferred<Unit>()
        executeJavaScript(script, object : WebViewOutcomeReceiver<String?, JavaScriptExecutionException> {
            override fun onResult(result: String?) { done.complete(Unit) }
            override fun onError(error: JavaScriptExecutionException) { done.completeExceptionally(IOException(error)) }
        })
        done.await()
    }

    private companion object {
        /** Until the user asks for a translation, this is all there is in the page. */
        const val LINK = """(()=>{
if(window!==top)return;
const port=mybrowserTranslate;
port.onmessage=async e=>{
 const m=JSON.parse(e.data),t=globalThis.__mbTranslate;
 if(!t)return;
 if(m.what==='sample')port.postMessage(m.id+'\n'+t.sample());
 else if(m.what==='next')port.postMessage(m.id+'\n'+await t.next());
 else if(m.what==='start')t.start();
 else if(m.what==='restore')t.restore();
 else if(m.what==='apply')t.apply(m.value.id,m.value.texts);
};
port.postMessage('hello')})()"""
    }
}

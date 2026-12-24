package com.lokal.browser.web

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SealedFolder
import com.lokal.browser.data.strings
import com.lokal.browser.profiles.WebProfiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Base64

/**
 * "Save the page": its files go into a [SavedCopy]. They are asked for by a script inside the page (assets/page-save.js, a world of its own):
 * only the page itself is surely let to them — by its cookies, its login, its check for robots. A game is kept with its scripts and everything
 * they mention, any other page — as it looks now. Main thread only.
 */
class PageSaver(web: WebView, private val events: Events) {
    interface Events {
        val url: String
        val title: String
        fun onMessage(text: String)
    }

    sealed interface State {
        data object None : State
        data class Working(val files: Int, val size: Long) : State
        data class Done(val size: Long) : State
        data class Failed(val why: String) : State
    }

    var state by mutableStateOf<State>(State.None)
        private set

    private class Message(val text: JSONObject?, val data: ByteArray?)

    private val scope: CoroutineScope = MainScope()
    private var job: Job? = null
    /** Frames of the page that is open now, the main one is the first. */
    private val frames = LinkedHashSet<JavaScriptReplyProxy>()
    private var working: JavaScriptReplyProxy? = null
    private var messages = Channel<Message>(Channel.UNLIMITED)

    init { if (isSupported) attach(web) }

    @SuppressLint("RequiresFeature")
    private fun attach(web: WebView) {
        val everywhere = setOf("*")
        val world = WebViewCompat.getExecutionWorld(web, "mybrowser-save")
        WebViewCompat.addWebMessageListener(web, "mybrowserSave", everywhere, world) { _, message, _, isMain, frame ->
            if (message.type == WebMessageCompat.TYPE_ARRAY_BUFFER) { if (frame == working) messages.trySend(Message(null, message.arrayBuffer)) }
            else if (message.data == "hello") {
                if (isMain) {
                    frames.clear()
                    if (state is State.Working) fail("Страница открылась заново, сохранение прервано")
                }
                frames += frame
            } else if (frame == working) message.data?.let { messages.trySend(Message(JSONObject(it), null)) }
        }
        WebViewCompat.addJavaScriptOnEvent(web, LINK, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, everywhere, world)
    }

    fun start() {
        if (!isSupported) return events.onMessage("Обновите Android System WebView, чтобы сохранять страницы")
        if (state is State.Working) return
        if (frames.isEmpty()) return events.onMessage("Страница ещё не открылась")
        state = State.Working(0, 0)
        job = scope.launch {
            val id = ProfileInfo.newId()
            val folder = AppData.savedFolder(id)
            var saved = false
            try {
                val key = ByteArray(32).also(SecureRandom()::nextBytes)
                val writer = SavedCopy.Writer(SealedFolder(folder, key))
                val url = events.url
                val title = events.title
                val app = collect(writer, folder)
                if (writer.isNew(url.substringBefore('#'))) throw IOException("The page itself is missing")
                withContext(Dispatchers.IO) { writer.finish() }
                val size = withContext(Dispatchers.IO) { folder.listFiles().orEmpty().sumOf { it.length() } }
                val page = SavedPage(id, url, title.ifBlank { shortAddress(url) }, System.currentTimeMillis(), size, app, Base64.getEncoder().encodeToString(key))
                AppData.changeSaved { it.with(page) }
                saved = true
                state = State.Done(size)
                delay(DONE_MS)
                if (state is State.Done) state = State.None
            } catch (e: NoRoom) {
                failed("На телефоне не хватает места")
            } catch (e: IOException) {
                failed("Не получилось сохранить страницу")
            } finally {
                if (!saved) Thread { folder.deleteRecursively() }.start()
            }
        }
    }

    fun cancel() {
        working?.say("stop")
        job?.cancel()
        job = null
        working = null
        state = State.None
    }

    private fun failed(why: String) {
        working?.say("stop")
        working = null
        state = State.Failed(why)
    }

    private fun fail(why: String) {
        cancel()
        state = State.Failed(why)
    }

    fun close() {
        cancel()
        scope.cancel()
    }

    private class NoRoom : IOException()

    /** True — with the scripts. */
    private suspend fun collect(writer: SavedCopy.Writer, folder: java.io.File): Boolean {
        val script = withContext(Dispatchers.IO) { BrowserApp.instance.assets.open("page-save.js").use { it.readBytes() }.toString(Charsets.UTF_8) }
        val main = frames.first()
        // A game may live in a frame of another site. Frames that are gone don't answer.
        val alive = frames.toList().filter { frame -> withTimeoutOrNull(if (frame == main) 20_000 else 2_000) { frame.load(script) } == true }
        if (main !in alive) throw IOException("The page does not answer")
        val app = alive.map { frame ->
            begin(frame)
            frame.say("kind")
            withTimeoutOrNull(10_000) { messages.receive().text?.optBoolean("app") } == true
        }.any { it }
        for (frame in if (app) alive else listOf(main)) {
            begin(frame)
            frame.say("collect", JSONObject().put("app", app).put("main", frame == main))
            receive(frame, writer, folder)
        }
        working = null
        return app
    }

    private fun begin(frame: JavaScriptReplyProxy) {
        messages = Channel(Channel.UNLIMITED)
        working = frame
    }

    private suspend fun receive(frame: JavaScriptReplyProxy, writer: SavedCopy.Writer, folder: java.io.File) = coroutineScope {
        var file: SavedCopy.Writer.File? = null
        var part = 0
        val address = events.url
        try {
            while (true) {
                val message = withTimeoutOrNull(SILENCE_MS) { messages.receive() } ?: throw IOException("The page went silent")
                val text = message.text
                if (text == null) {
                    withContext(Dispatchers.IO) { file?.write(message.data!!) }
                    frame.say("ok", part)
                    continue
                }
                val id = text.optInt("id")
                when (text.optString("what")) {
                    "file" -> {
                        val headers = text.optJSONObject("headers") ?: JSONObject()
                        val kept = SavedCopy.KEPT_HEADERS.mapNotNull { name -> headers.optString(name.lowercase()).ifEmpty { null }?.let { name to it } }.toMap()
                        file = withContext(Dispatchers.IO) {
                            folder.mkdirs()
                            if (folder.usableSpace < LEAVE_FREE) throw NoRoom()
                            writer.File(text.optJSONArray("urls").strings(), text.optString("type"), kept)
                        }
                        frame.say("ok", id)
                    }
                    "part" -> part = id // its bytes are the next message
                    "end" -> {
                        withContext(Dispatchers.IO) { file?.done() }
                        file = null
                        state = State.Working(writer.count, writer.size)
                        frame.say("ok", id)
                    }
                    "need" -> launch {
                        withContext(Dispatchers.IO) { download(text.optString("url"), address, writer) }
                        state = State.Working(writer.count, writer.size)
                        frame.say("ok", id)
                    }
                    "broken" -> throw IOException(text.optString("why"))
                    "finish" -> break
                }
            }
        } finally {
            file?.drop()
        }
    }

    /** A file of another site, which the page may show but not read. Without it the page is saved all the same. */
    private fun download(url: String, from: String, writer: SavedCopy.Writer) {
        if (!writer.isNew(url)) return
        var file: SavedCopy.Writer.File? = null
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", BrowserIdentity.userAgent)
                siteOf(from)?.let { c.setRequestProperty("Referer", "$it/") }
                WebProfiles.cookies.getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
                if (c.responseCode != 200) return
                file = writer.File(listOf(url), c.contentType.orEmpty(), emptyMap())
                c.inputStream.use { input ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        file.write(buffer, n)
                    }
                }
                file.done()
                file = null
            } finally {
                c.disconnect()
            }
        } catch (_: IOException) {
        } catch (_: ClassCastException) {
        } finally {
            file?.drop()
        }
    }

    private fun JavaScriptReplyProxy.say(what: String, value: Any = "") = postMessage(JSONObject().put("what", what).put("value", value).toString())

    @SuppressLint("RequiresFeature")
    private suspend fun JavaScriptReplyProxy.load(script: String): Boolean {
        val done = CompletableDeferred<Boolean>()
        executeJavaScript(script, object : WebViewOutcomeReceiver<String?, JavaScriptExecutionException> {
            override fun onResult(result: String?) { done.complete(true) }
            override fun onError(error: JavaScriptExecutionException) { done.complete(false) }
        })
        return done.await()
    }

    companion object {
        private const val DONE_MS = 4_000L
        /** The longest wait inside the script is 90 seconds. */
        private const val SILENCE_MS = 120_000L
        private const val LEAVE_FREE = 200L * 1024 * 1024

        val isSupported: Boolean by lazy { PageFiles.isSupported && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER) }

        /** Until the user saves the page, this is all there is in it. */
        private const val LINK = """(()=>{
const port=mybrowserSave;
port.onmessage=async e=>{
 const m=JSON.parse(e.data),s=globalThis.__mbSave;
 if(!s)return;
 if(m.what==='ok')s.answered(m.value);
 else if(m.what==='kind')port.postMessage(JSON.stringify(await s.kind()));
 else if(m.what==='collect')s.collect(m.value.app,m.value.main);
 else if(m.what==='stop')s.stop();
};
port.postMessage('hello')})()"""
    }
}

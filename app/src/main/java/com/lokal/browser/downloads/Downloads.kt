package com.lokal.browser.downloads

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Download
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.IncognitoSession
import com.lokal.browser.data.OpenProfile
import com.lokal.browser.data.PageStore
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.web.AppLinks
import com.lokal.browser.web.BrowserIdentity
import com.lokal.browser.web.PageFiles
import com.lokal.browser.web.SystemAsk
import com.lokal.browser.web.refererFor
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Downloads (docs/agents/DOWNLOADS.md): a site offers a file → the user agrees → it goes into the common "Downloads"
 * folder, three at a time, while [DownloadService] keeps the app awake. Main thread only, the work itself is on others.
 */
object Downloads {
    sealed interface Source {
        data object Web : Source
        class Bytes(val bytes: ByteArray) : Source
        class Page(val blob: PageFiles.Blob) : Source
    }

    /** A file the page wants to give. [name] null — known only from the server's answer. */
    class Offer(val url: String, val page: String, val name: String?, val mime: String, val size: Long?, val source: Source = Source.Web, val store: PageStore = OpenProfile)

    data class Progress(val got: Long, val size: Long?, val speed: Long)

    /** Waiting for the user's yes. */
    var offers by mutableStateOf(emptyList<Offer>())
        private set
    /** Those of the incognito session: newest first, only in memory, gone together with it. What is still on its way then stays to its end. */
    var incognito by mutableStateOf(emptyList<Download>())
        private set
    val progress = mutableStateMapOf<String, Progress>()

    private val workers = Executors.newFixedThreadPool(3) { Thread(it, "download") }
    private val aside = Executors.newSingleThreadExecutor { Thread(it, "download-aside") }
    private val running = ConcurrentHashMap<String, Job>()
    private val main = Handler(Looper.getMainLooper())
    private val app get() = BrowserApp.instance

    /** A download of this run of the app; its profile may no longer be the open one. */
    private class Known(val profile: String, val hidden: Boolean, val item: Download)

    private val known = LinkedHashMap<String, Known>()

    /** Those of this run, of all profiles; of one with a password — [nameless]. */
    val recent: List<Download> get() = known.values.map { it.item }
    fun nameless(id: String) = known[id]?.hidden == true

    /** A profile is open: what was going on in it when the app died is over, half-files are deleted; what still goes on shows its state. */
    fun afterOpen() {
        val halves = ArrayList<String>()
        AppData.changeDownloads { all ->
            all.map { d ->
                val now = if (d.active) known[d.id]?.item ?: d else d
                if (!now.active || running.containsKey(d.id)) now else {
                    now.file?.let(halves::add)
                    Download.afterRestart(listOf(now)).single()
                }
            }
        }
        if (halves.isNotEmpty()) aside.execute { halves.forEach { SavedFile.delete(app, Uri.parse(it)) } }
    }

    /** The profile is being closed for good or locked: its list can't be written after that. */
    fun stopOf(profile: String) {
        for ((id, k) in known.entries.toList()) if (k.profile == profile) {
            if (k.item.active) stop(id) { it.copy(state = Download.State.Failed, error = L.t("downloads.interrupted.profile_closed"), file = null) }
            known.remove(id)
        }
    }

    /** The incognito session is over: files are downloaded to the end, with the cookies they had, and nothing is remembered about them. */
    fun forgetSession(profile: String) {
        val (theirs, others) = offers.partition { it.store.profile == profile }
        offers = others
        theirs.forEach { (it.source as? Source.Page)?.blob?.close() }
        for ((id, k) in known.entries.toList()) if (k.profile == profile) {
            (running[id]?.cookies as? SessionCookies)?.end()
            if (!k.item.active) known[id] = Known(k.profile, true, k.item.nameless())
        }
        incognito = incognito.filter { it.active }
    }

    private fun Download.nameless() = copy(name = "", url = "", page = "", mime = "", file = null)

    fun extensionOf(mime: String): String? = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)

    fun offer(offer: Offer) { offers = offers + offer }

    fun answerOffers(agree: Boolean) {
        val all = offers
        offers = emptyList()
        if (agree) start(all) else all.forEach { (it.source as? Source.Page)?.blob?.close() }
    }

    fun start(all: List<Offer>) {
        val permission = when {
            Build.VERSION.SDK_INT >= 33 -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT < 29 -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> return all.forEach(::begin)
        }
        // Without notifications files are downloaded all the same.
        SystemAsk.permission(permission) { all.forEach(::begin) }
    }

    private fun begin(offer: Offer) {
        // It has ended while Android was asking the user something.
        if (offer.store.incognito && offer.store !== Incognito.session) return
        val scheme = offer.url.substringBefore(':')
        val name = offer.name ?: FileNames.guess(offer.url, null, null, offer.mime, ::extensionOf)
        val new = Download(
            HistoryEntry.newId(), name, if (offer.source == Source.Web) offer.url else "$scheme:", offer.page, offer.mime,
            Download.State.Waiting, System.currentTimeMillis(), offer.size,
        )
        if (offer.store.incognito) incognito = listOf(new) + incognito else AppData.changeDownloads { listOf(new) + it }
        run(new, offer.source, nameKnown = offer.name != null, offer.store)
    }

    fun retry(id: String) {
        val old = (incognito + AppData.downloads).firstOrNull { it.id == id && it.canRetry } ?: return
        val store = if (old in incognito) Incognito.session ?: return else OpenProfile
        change(id) { it.copy(state = Download.State.Waiting, error = null, file = null) }
        run(old, Source.Web, nameKnown = true, store)
    }

    private fun run(item: Download, source: Source, nameKnown: Boolean, store: PageStore) {
        known[item.id] = Known(store.profile, store.incognito || AppData.profile.hasPassword, item.copy(state = Download.State.Waiting, error = null, file = null))
        val manager = WebProfiles.cookies(store.profile)
        val jar = object : HttpDownload.Cookies {
            override fun get(url: String): String? = manager.getCookie(url)
            override fun set(url: String, cookie: String) = manager.setCookie(url, cookie)
        }
        val job = Job(item, source, nameKnown, if (store.incognito) SessionCookies(jar) else jar)
        running[item.id] = job
        workers.execute(job)
        DownloadService.start(app)
    }

    fun cancel(id: String) = stop(id) { it.copy(state = Download.State.Cancelled, file = null) }

    fun cancelAll() = recent.filter { it.active }.forEach { cancel(it.id) }

    /** Android doesn't let the service work any longer. */
    fun stopBySystem() = recent.filter { it.active }.forEach { d ->
        stop(d.id) { it.copy(state = Download.State.Failed, error = L.t("downloads.interrupted.by_android"), file = null) }
    }

    private fun stop(id: String, result: (Download) -> Download) {
        val job = running.remove(id) ?: return
        job.cancelled = true
        aside.execute { job.http?.disconnect() }
        change(id, result)
        progress.remove(id)
    }

    /** Off the list; the file stays. */
    fun forget(id: String) {
        incognito = incognito.filter { it.id != id || it.active }
        AppData.changeDownloads { all -> all.filter { it.id != id || it.active } }
    }

    fun forgetAll() {
        incognito = incognito.filter { it.active }
        AppData.changeDownloads { all -> all.filter { it.active } }
    }

    /** False — the file isn't there any more or there is nothing to open it with. */
    fun open(item: Download): OpenResult {
        val uri = item.file?.let(Uri::parse) ?: return OpenResult.Gone
        if (!SavedFile.exists(app, uri)) return OpenResult.Gone
        val mime = SavedFile.mimeOf(item.name) ?: item.mime.ifEmpty { "*/*" }
        if (mime == "application/vnd.android.package-archive") return OpenResult.Program
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (AppLinks.open(app, intent)) OpenResult.Opened else OpenResult.NoApp
    }

    enum class OpenResult { Opened, Gone, NoApp, Program }

    private fun change(id: String, update: (Download) -> Download) {
        val k = known[id]
        if (k != null) known[id] = Known(k.profile, k.hidden, update(k.item))
        if (k != null && IncognitoSession.isId(k.profile)) {
            incognito = incognito.map { if (it.id == id) update(it) else it }
            // The session is over already, and now the file is there too.
            if (Incognito.session?.profile != k.profile) forgetSession(k.profile)
            return
        }
        AppData.changeDownloadsOf(k?.profile ?: AppData.profile.id) { all -> all.map { if (it.id == id) update(it) else it } }
    }

    private class Job(private val item: Download, private val source: Source, private val nameKnown: Boolean, val cookies: HttpDownload.Cookies) : Runnable {
        @Volatile var cancelled = false
        @Volatile var http: HttpDownload? = null
        private var file: SavedFile? = null
        private var shownAt = 0L
        private var shownGot = 0L
        private var speed = 0L
        private var got = 0L

        override fun run() {
            if (cancelled) return finishSource()
            tell { it.copy(state = Download.State.Running) }
            try {
                when (source) {
                    Source.Web -> web()
                    is Source.Bytes -> create(item.name).write(source.bytes, source.bytes.size).also { got = source.bytes.size.toLong() }
                    is Source.Page -> page(source.blob)
                }
                if (cancelled) throw Cancelled()
                val name = file!!.finish()
                val done = file
                file = null
                tell(last = true, late = { done?.discard() }) { it.copy(state = Download.State.Done, name = name ?: it.name, size = got, file = done?.uri?.toString()) }
            } catch (e: Exception) {
                file?.discard()
                if (e is Cancelled) return
                // Not the network's or the phone's fault, but ours.
                if (e !is IOException) ErrorReports.report(e, unhandled = false)
                tell(last = true) { it.copy(state = Download.State.Failed, error = HttpDownload.errorText(e), file = null) }
            } finally {
                finishSource()
            }
        }

        private fun finishSource() { (source as? Source.Page)?.blob?.close() }

        private fun create(name: String): SavedFile = SavedFile.create(app, name, item.mime).also { f ->
            file = f
            tell { it.copy(name = name, file = f.uri.toString()) }
        }

        private fun web() {
            val load = HttpDownload(item.url, BrowserIdentity.userAgent, { refererFor(item.page, it) }, cookies, { cancelled })
            http = load
            load.run({ head ->
                create(if (nameKnown) item.name else FileNames.guess(head.url, head.disposition, null, head.mime, ::extensionOf))
            }, ::show)
        }

        private fun page(blob: PageFiles.Blob) {
            val sink = create(item.name)
            while (got < blob.size) {
                if (cancelled) throw Cancelled()
                val part = blob.read(got)?.takeIf { it.isNotEmpty() } ?: throw IOException("The page is gone")
                sink.write(part, part.size)
                show(got + part.size, blob.size)
            }
        }

        private fun show(now: Long, size: Long?) {
            got = now
            val time = SystemClock.elapsedRealtime()
            if (time - shownAt < 300 && now > 0) return
            if (shownAt > 0 && now >= shownGot) {
                val fresh = (now - shownGot) * 1000 / (time - shownAt).coerceAtLeast(1)
                speed = if (speed == 0L) fresh else (speed * 3 + fresh) / 4
            }
            shownAt = time
            shownGot = now
            val shown = Progress(now, size, speed)
            main.post { if (!cancelled) progress[item.id] = shown }
        }

        /** [late] — the user cancelled it a moment before. */
        private fun tell(last: Boolean = false, late: () -> Unit = {}, update: (Download) -> Download) {
            main.post {
                if (cancelled) return@post aside.execute(late)
                if (last) {
                    running.remove(item.id)
                    progress.remove(item.id)
                }
                change(item.id, update)
            }
        }
    }
}

/** "3,4 МБ" */
fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> L.t("size.bytes", "size" to bytes)
    bytes < 1024 * 1024 -> L.t("size.kilobytes", "size" to bytes / 1024)
    bytes < 1024L * 1024 * 1024 -> L.t("size.megabytes", "size" to L.number(bytes / 1048576.0, 1))
    else -> L.t("size.gigabytes", "size" to L.number(bytes / 1073741824.0, 2))
}

fun progressText(p: Downloads.Progress): String =
    (if (p.size != null) L.t("downloads.progress_of", "got" to sizeText(p.got), "total" to sizeText(p.size)) else sizeText(p.got)) + if (p.speed > 0) " · " + L.t("downloads.speed", "size" to sizeText(p.speed)) else ""

/** All running downloads as one, 0–100; null — not known. */
fun overallPercent(all: List<Downloads.Progress>, waiting: Int): Int? {
    if (all.isEmpty() || waiting > 0 || all.any { it.size == null }) return null
    val size = all.sumOf { it.size!! }
    return if (size <= 0) null else (all.sumOf { it.got } * 100 / size).toInt().coerceIn(0, 100)
}


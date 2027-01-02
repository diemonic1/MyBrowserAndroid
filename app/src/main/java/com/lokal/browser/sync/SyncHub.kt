package com.lokal.browser.sync

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.web.Eco
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** What the colour of the sync tells (SYNC.md, 7). The history, tabs and icons never change it. */
enum class SyncPhase {
    Off, /** Edits not sent yet. */ Edited, /** A pass the user has started. */ Working, Synced, Error;

    companion object {
        /** Pure, tested in SyncAppTest. */
        fun of(enabled: Boolean, byUser: Boolean, failed: Boolean, edited: Boolean): SyncPhase = when {
            !enabled -> Off
            byUser -> Working
            failed -> Error
            edited -> Edited
            else -> Synced
        }
    }
}

/** What the sync can't decide without the user. */
sealed interface SyncQuestion {
    val profile: ProfileInfo
    val key: String get() = "${javaClass.simpleName} ${profile.id}"
    data class MassDelete(override val profile: ProfileInfo, val count: Int) : SyncQuestion
    data class DeletedElsewhere(override val profile: ProfileInfo) : SyncQuestion
    /** The profile has a password only here ([SyncEngine.lostKeys]): the user brings it back, or takes it off here too. */
    data class LostPassword(override val profile: ProfileInfo) : SyncQuestion
}

/**
 * The sync in the running app (docs/agents/SYNC.md; PC SyncHub.cs): when a pass goes, turning it on and off, what to tell and to ask the
 * user. The pass itself — [SyncEngine], the app's data for it — [AppSyncHost]. Main thread only, unless said otherwise.
 */
object SyncHub {
    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private val rhythm = SyncRhythm { Eco.isOn }
    private var timer: Job? = null
    private var onScreen = false

    /** Null — not read yet, or [loadError]. */
    var settings by mutableStateOf<SyncSettings?>(null)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    private var stored = SyncSettings()

    val phase: SyncPhase get() = SyncPhase.of(isEnabled, byUser, error != null, edits != sentEdits)
    /** The pass going on or about to begin was started by the user. */
    private var byUser by mutableStateOf(false)
    /** Counts edits that aren't quiet; [sentEdits] — how many of them the last good pass has seen. */
    private var edits by mutableIntStateOf(0)
    private var sentEdits by mutableIntStateOf(0)
    /** What the passes have done, newest first. */
    var journal by mutableStateOf(emptyList<JournalEntry>())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Wall clock. */
    var lastAt by mutableStateOf<Long?>(null)
        private set
    var devices by mutableStateOf(emptyList<OtherDevice>())
        private set
    /** Profile → why it isn't synced. */
    var skipped by mutableStateOf(emptyMap<String, String>())
        private set
    var questions by mutableStateOf(emptyList<SyncQuestion>())
        private set
    /** Those put off: they are in the settings, but don't come up by themselves. */
    var putOff by mutableStateOf(emptyMap<String, Long>())
        private set

    val isEnabled: Boolean get() = settings?.enabled == true
    private val allowLocal: Boolean by lazy { BrowserApp.instance.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }

    private var engine: SyncEngine? = null
    private var host: AppSyncHost? = null
    /** An engine made for settings that are no longer in force is thrown away. */
    private var generation = 0
    private var creating = false
    /** Held by whoever works with the data and the cloud. */
    private val gate = Mutex()
    /** For the pass going on: it changes nothing any more and ends. Taken back only by the next one. */
    @Volatile private var cancelled = false
    /** Something has changed here since the last pass began. */
    private var edited = false
    private var again = false
    private var passing = false
    private val forgetLater = HashSet<String>()

    // ───────────────────────────── settings ─────────────────────────────

    private var starting: Job? = null

    /** At the start of the app. Not connected — nothing else happens. */
    fun init() {
        // Up to 1.0.97 the last pass had a notification; its line would stay in the settings of the phone.
        BrowserApp.instance.getSystemService(NotificationManager::class.java).deleteNotificationChannel("sync")
        AppData.onEdit = { quiet -> if (Looper.myLooper() == Looper.getMainLooper()) onEdit(quiet) else main.post { onEdit(quiet) } }
        starting = scope.launch {
            val enabled = withContext(Dispatchers.IO) { AppData.syncFiles.read(SyncSettings.FILE) != null && SyncSettings.isEnabled(SyncSettings.store(AppData.syncFiles).read()) }
            if (enabled) load()
            if (isEnabled) begin()
        }
    }

    /** The settings are wanted on the screen or for the sync. */
    suspend fun load() {
        if (settings != null) return
        try {
            val read = withContext(Dispatchers.IO) { SyncSettings.load(SyncSettings.store(AppData.syncFiles).read(), KeystoreBox, "${Build.MANUFACTURER} ${Build.MODEL}") }
            val was = withContext(Dispatchers.IO) { SyncJournal.fromJson(journalStore().read()) }
            val counted = withContext(Dispatchers.IO) { statsStore().read() }
            if (settings != null) return
            journal = was
            stats.load(counted)
            requests = stats.devices(read.deviceName)
            settings = read
            stored = read
            loadError = null
        } catch (e: IOException) {
            ErrorReports.report(e, unhandled = false)
            loadError = L.t("sync.error.settings_not_read")
        }
    }

    private val stats = RequestStats()
    /** Requests to the storage in this month, by devices; this one first. */
    var requests by mutableStateOf(emptyList<DeviceRequests>())
        private set

    private fun statsStore() = JsonStore(AppData.syncFiles, RequestStats.FILE)

    private fun saveStats() {
        requests = stats.devices(settings?.deviceName.orEmpty())
        val new = stats.toSave() ?: return
        scope.launch(Dispatchers.IO) {
            try { AppData.inOrder { statsStore().write(new) } } catch (e: IOException) { ErrorReports.report(e, unhandled = false) }
        }
    }

    private fun journalStore() = JsonStore(AppData.syncFiles, SyncJournal.FILE)

    /** A pass that has changed nothing writes nothing. */
    private fun note(report: SyncReport) {
        val new = SyncJournal.add(journal, JournalEntry(System.currentTimeMillis(), report))
        if (new === journal) return
        journal = new
        scope.launch(Dispatchers.IO) {
            try { AppData.inOrder { journalStore().write(SyncJournal.toJson(journal)) } } catch (e: IOException) { ErrorReports.report(e, unhandled = false) }
        }
    }

    /** What is typed; written by [save]. */
    fun edit(update: (SyncSettings) -> SyncSettings) { settings = settings?.let(update) }

    suspend fun seal(text: String): String = withContext(Dispatchers.IO) { KeystoreBox.seal(text) }

    suspend fun save() {
        val s = settings ?: return
        if (s == stored) return
        withContext(Dispatchers.IO) { SyncSettings.store(AppData.syncFiles).write(s.toJson()) }
        stored = s
    }

    private suspend fun connection(s: SyncSettings) = withContext(Dispatchers.IO) { s.connection(KeystoreBox, allowLocal) }

    suspend fun isPassword(text: String): Boolean = withContext(Dispatchers.IO) { settings?.password?.let(KeystoreBox::open) == text }

    private fun engine(c: SyncConnection, key: ByteArray, store: ObjectStore, s: SyncSettings, host: AppSyncHost, dry: Boolean = false, isCancelled: () -> Boolean = { false }) =
        SyncEngine(host, store, key, c.folder, s.deviceId, s.deviceName.trim().ifEmpty { Build.MODEL }, dry, place = c.place, isCancelled = isCancelled, requests = stats.takeUnless { dry })

    // ───────────────────────────── connecting ─────────────────────────────

    /** Writes a trial file, reads and deletes it, checks the password. Returns the other devices; [SyncException] — what is wrong. */
    suspend fun test(): List<OtherDevice> {
        val s = settings ?: return emptyList()
        val c = connection(s)
        c.problem()?.let { throw SyncException(it) }
        return withContext(Dispatchers.IO) { engine(c, c.deriveKey(), c.store(stats::count), s, AppSyncHost({ false })).run { test(); devices } }.also { saveStats() }
    }

    /** How much would be sent, in words. Everything stays in memory. */
    suspend fun measure(): String {
        val s = settings ?: return ""
        val c = connection(s)
        val store = MemoryStore()
        withContext(Dispatchers.IO) { engine(c, ByteArray(32), store, s, AppSyncHost({ false }), dry = true).run(true) }
        val locked = AppData.profiles.items.filter { it.hasPassword && it.id != AppData.profile.id }.map { it.name }
        return SyncTexts.size(store.files.mapValues { it.value.size.toLong() }, locked)
    }

    /** The user has agreed. */
    suspend fun enable() {
        edit { it.copy(enabled = true) }
        try {
            save()
        } catch (e: IOException) {
            edit { it.copy(enabled = false) }
            throw e
        }
        byUser = true
        begin()
    }

    private fun begin() {
        generation++
        engine = null
        edited = true
        error = null
        rhythm.forget()
        if (onScreen) rhythm.opened(now(), edited = true)
        schedule()
    }

    /** The data stay on the phone. [deleteCopy] — this phone's folder in the cloud goes; couldn't — throws, but the sync is off anyway. */
    suspend fun disable(deleteCopy: Boolean) {
        edit { it.copy(enabled = false) }
        generation++
        timer?.cancel()
        cut()
        gate.lock()
        try {
            save()
            val s = settings
            if (deleteCopy && s != null) {
                val c = connection(s)
                withContext(Dispatchers.IO) { engine(c, c.deriveKey(), c.store(stats::count), s, AppSyncHost({ false })).deleteOwn() }
            }
        } finally {
            engine = null
            host = null
            gate.unlock()
            rhythm.forget()
            byUser = false
            sentEdits = edits
            error = null
            AppData.forgetOtherTabs()
            lastAt = null
            devices = emptyList()
            skipped = emptyMap()
            questions = emptyList()
            putOff = emptyMap()
            answers.clear()
        }
    }

    /** The copy of another device in the cloud is deleted for good; waits for the pass going on. Couldn't — throws. */
    suspend fun removeDevice(id: String) {
        gate.lock()
        try {
            val s = settings
            if (s == null || !s.enabled) return
            cancelled = false
            val e = engine ?: connection(s).let { c -> withContext(Dispatchers.IO) { engine(c, c.deriveKey(), c.store(stats::count), s, AppSyncHost({ false })).apply { test() } } }
            withContext(Dispatchers.IO) { e.removeDevice(id) }
            devices = devices.filter { it.id != id }
        } finally {
            gate.unlock()
            saveStats()
        }
        syncNow() // its tabs leave the list too
    }

    // ───────────────────────────── when ─────────────────────────────

    private fun now() = SystemClock.elapsedRealtime()

    private fun onEdit(quiet: Boolean) {
        if (!isEnabled) return
        edited = true
        // The history and tabs change with every page and are sent five minutes later: the check of each minute is enough for them.
        if (!quiet) { edits++; rhythm.edited(now()); schedule() }
    }

    /** The last pass before the app is gone has something to do. */
    private val waits: Boolean get() = isEnabled && (edited || passing || engine?.waiting == true)

    /**
     * The app may be leaving the screen. By [onBackground] it is too late to ask for the [SyncJob]: swiped away from the list of recent
     * apps, the app may have 30 ms left then.
     */
    fun onPause() {
        if (!waits) return
        SyncJob.start()
        // Only something above the app (a question of the system), or its small window.
        main.postDelayed(notLeft, LEAVING_MS)
    }

    private const val LEAVING_MS = 3_000L
    private val notLeft = Runnable { if (onScreen) SyncJob.stop() }

    fun onResume() {
        main.removeCallbacks(notLeft)
        SyncJob.stop()
    }

    /** Without a network nobody waits for long. */
    private const val LONGEST_MS = 60_000L

    /** Returns when no pass is going, or it takes too long. */
    suspend fun waitForPass() {
        val until = now() + LONGEST_MS
        while ((creating || passing) && now() < until) delay(50)
    }

    fun onForeground() {
        onScreen = true
        if (!isEnabled) return
        rhythm.opened(now(), edited)
        schedule()
    }

    /** The last chance for some time: what waits is sent at once. In the background nothing goes by itself. */
    fun onBackground() {
        onScreen = false
        timer?.cancel()
        if (!waits) return SyncJob.stop()
        SyncJob.start()
        scope.launch {
            sendAll()
            if (!onScreen) { if (waits) SyncJob.later() else SyncJob.stop() }
        }
    }

    private suspend fun sendAll() {
        pass(force = true)
        // It may have left the work to the pass already going.
        waitForPass()
    }

    /** From the [SyncJob] when nobody here waits for it: the app was killed before it had sent everything, or there was no network. False — nothing to do. */
    fun sendLeft(): Boolean {
        if (onScreen) return false
        scope.launch {
            starting?.join()
            if (waits) sendAll()
            // Failed again: that is left to the next opening of the app.
            if (!onScreen) SyncJob.stop()
        }
        return true
    }

    /** The user wants everything to go now, the history and tabs too. */
    fun syncNow() {
        if (isEnabled) scope.launch { pass(force = true, user = true) }
    }

    /** Not handed to the engine yet. */
    private var call: String? = null

    /** The menu of the sync is opened: a pass here, and the other devices are called to send all they have (SYNC.md, 7). */
    fun callOthers() {
        if (!isEnabled) return
        call = Instant.now().toString()
        rhythm.watch(now())
        syncNow()
    }

    /** The menu is closed: once a minute again. */
    fun stopWatching() = rhythm.stopWatching()

    fun ecoChanged() {
        if (Eco.isOn || !onScreen || !isEnabled) return
        rhythm.ecoEnded(now())
        schedule()
    }

    private fun schedule() {
        timer?.cancel()
        if (!onScreen || !isEnabled) return
        timer = scope.launch {
            delay(rhythm.next - now())
            // Not in this job: the next schedule would cancel the pass.
            scope.launch { pass(force = false) }
        }
    }

    private fun canRun() = isEnabled && ProfileManager.busy == null

    /** [force] — nothing waits, also the history and tabs. */
    private suspend fun pass(force: Boolean, user: Boolean = false) {
        if (!canRun()) { byUser = false; return }
        if (user) byUser = true
        if (force) again = true
        rhythm.started(now())
        if (engine == null) {
            // Whoever makes it goes on with the pass.
            if (creating) return
            if (!create()) { byUser = false; return }
        }
        // The pass going on repeats itself; anyone else holds the gate only for a moment.
        if (!gate.tryLock()) { if (!passing) { rhythm.edited(now()); schedule() }; return }
        val e = engine
        val h = host
        if (!canRun() || e == null || h == null) { gate.unlock(); byUser = false; schedule(); return }
        val all = again
        again = false
        passing = true
        cancelled = false
        edited = false
        val seen = edits
        call?.let { e.call = it; call = null }
        // The same trouble again isn't news.
        val failedBefore = error
        val began = onScreen
        val asked = askedNow.apply { clear() }
        try {
            withContext(Dispatchers.IO) { e.run(all) }
            rhythm.succeeded(now())
            lastAt = System.currentTimeMillis()
            devices = e.devices
            skipped = e.skipped.toMap()
            sentEdits = seen
            error = null
            note(e.report())
            showQuestions(questions.filter { it is SyncQuestion.MassDelete && it.profile.id in asked } + deletedElsewhere(e) + lostPasswords(e))
        } catch (_: CancellationException) {
            edited = true
        } catch (x: Exception) {
            edited = true
            // Cut off in the middle, anything may be in its way.
            if (cancelled) Unit
            // Android had frozen the app in the background, and the connection died: that isn't a failure yet.
            else if (!began && onScreen) rhythm.opened(now(), edited = true)
            else {
                fail(x)
                note(e.report().copy(error = error.takeIf { it != failedBefore }))
            }
        } finally {
            h.passEnded()
            forgetLater.forEach(e::forget)
            forgetLater.clear()
            passing = false
            gate.unlock()
            saveStats()
        }
        if (again && isEnabled) pass(force = true) else { byUser = false; schedule() }
    }

    private fun fail(x: Exception) {
        rhythm.failed(now())
        error = when (x) {
            is SyncException -> x.message
            is JsonError -> L.t("sync.error.file_broken")
            is IOException -> L.t("sync.error.not_written")
            else -> L.t("sync.error.internal", "type" to x.javaClass.simpleName)
        }
        // Troubles of the network and of the storage are not errors of the app.
        if (x !is SyncException) ErrorReports.report(x, unhandled = false)
    }

    /** The key is derived from the password for over a second: outside the gate, so that nobody waits for it. */
    private suspend fun create(): Boolean {
        val s = settings ?: return false
        val mine = generation
        creating = true
        val failedBefore = error
        try {
            val c = connection(s)
            c.problem()?.let { throw SyncException(it) }
            val h = AppSyncHost({ cancelled }, ::massDelete)
            val e = withContext(Dispatchers.Default) { engine(c, c.deriveKey(), c.store(stats::count) { cancelled }, s, h, isCancelled = { cancelled }) }
            if (mine != generation) return false
            engine = e
            host = h
            return true
        } catch (x: Exception) {
            if (mine == generation) {
                fail(x)
                if (error != failedBefore) note(SyncReport(error = error))
                schedule()
            }
            return false
        } finally {
            creating = false
            if (mine != generation) schedule()
        }
    }

    // ───────────────────────────── extensions ─────────────────────────────

    /** Something read from the cloud outside a pass; null — the sync is off, or nobody has it. Waits for the pass going on. */
    private suspend fun <T> ask(action: (SyncEngine) -> T?): T? {
        if (!isEnabled) return null
        if (engine == null && !create()) throw SyncException(error ?: L.t("sync.error.busy"))
        gate.lock()
        try {
            val e = engine ?: return null
            cancelled = false
            return withContext(Dispatchers.IO) { action(e) }
        } finally {
            gate.unlock()
        }
    }

    suspend fun commonFile(hash: String): ByteArray? = ask { it.commonFile(hash) }
    suspend fun extensionData(profileId: String, extension: String): ByteArray? = ask { it.extensionData(profileId, extension) }

    // ───────────────────────────── profiles ─────────────────────────────

    /** The pass going on will change nothing more; it may still take a moment to leave. */
    fun cut() { cancelled = true }

    /** Returns when nobody works with the files of profiles. No new pass begins while [ProfileManager.busy]. */
    suspend fun pause() {
        cut()
        gate.lock()
        gate.unlock()
    }

    /** A profile was opened, closed, deleted, or its password has changed. Nothing of a closed one stays in memory. */
    fun profilesChanged() {
        val e = engine ?: return
        for (p in AppData.profiles.items) {
            e.recheck(p.id)
            if (p.id != AppData.profile.id) forget(e, p.id)
        }
        if (!isEnabled) return
        // Soon, but that isn't an edit yet; the user's own ones have already told of themselves.
        edited = true
        rhythm.edited(now())
        schedule()
    }

    private fun forget(e: SyncEngine, id: String) {
        if (gate.tryLock()) { e.forget(id); gate.unlock() } else forgetLater += id
    }

    /** The password this profile got on another device, if here it has none yet; slow only right after the start. */
    suspend fun sharedPassword(id: String): ProfileCrypto? {
        if (!isEnabled || AppData.profiles.of(id)?.hasPassword != false) return null
        val key = "pcrypto/$id"
        val e = engine
        val value = if (e?.isLoaded == true) e.commonValue(key) else withContext(Dispatchers.IO) {
            try { AppData.syncFiles.read(SyncEngine.COMMON)?.let { SyncState.fromJson(String(it)).items[key]?.shared } } catch (_: JsonError) { null }
        }
        return value?.let { ProfileCrypto.fromJson(JSONObject(it)) }
    }

    // ───────────────────────────── questions ─────────────────────────────

    private const val ASK_AGAIN_MS = 30 * 60_000L
    /** Profile → delete everywhere. */
    private val answers = ConcurrentHashMap<String, Boolean>()
    private val askedNow: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** From the pass: it doesn't wait for the answer, the profile is just left alone until there is one. */
    private fun massDelete(p: ProfileInfo, count: Int): Boolean? {
        answers.remove(p.id)?.let { return it }
        askedNow += p.id
        main.post { if (isEnabled) showQuestions(questions.filterNot { it is SyncQuestion.MassDelete && it.profile.id == p.id } + SyncQuestion.MassDelete(p, count)) }
        return null
    }

    private fun deletedElsewhere(e: SyncEngine) = e.deletedElsewhere("profile/").mapNotNull { AppData.profiles.of(it.removePrefix("profile/")) }
        .filterNot { it.isDefault }.map { SyncQuestion.DeletedElsewhere(it) }

    private fun lostPasswords(e: SyncEngine) = e.lostKeys().mapNotNull(AppData.profiles::of).filter { it.hasPassword }.map { SyncQuestion.LostPassword(it) }

    private fun showQuestions(new: List<SyncQuestion>) {
        questions = new
        putOff = putOff.filter { (key, at) -> new.any { it.key == key && (it !is SyncQuestion.MassDelete || now() - at < ASK_AGAIN_MS) } }
    }

    fun putOff(q: SyncQuestion) { putOff = putOff + (q.key to now()) }
    fun askNow(q: SyncQuestion) { putOff = putOff - q.key }

    fun answer(q: SyncQuestion, delete: Boolean) {
        questions = questions - q
        skipped = skipped - q.profile.id
        when (q) {
            is SyncQuestion.MassDelete -> { answers[q.profile.id] = delete; syncNow() }
            is SyncQuestion.DeletedElsewhere -> if (delete) ProfileManager.delete(q.profile.id) else {
                engine?.restoreProfile(q.profile.id)
                syncNow()
            }
            // Only "Restore password" gets here; it may have been taken off meanwhile.
            is SyncQuestion.LostPassword -> {
                if (AppData.profiles.of(q.profile.id)?.hasPassword == true) engine?.restoreProfile(q.profile.id)
                syncNow()
            }
        }
    }
}

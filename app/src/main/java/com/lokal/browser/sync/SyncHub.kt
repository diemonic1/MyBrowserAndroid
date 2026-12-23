package com.lokal.browser.sync

import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.profiles.ProfileManager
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
import java.util.concurrent.ConcurrentHashMap

enum class SyncPhase { Off, Waiting, Working, Synced, Error }

/** What the sync can't decide without the user. */
sealed interface SyncQuestion {
    val profile: ProfileInfo
    val key: String get() = "${javaClass.simpleName} ${profile.id}"
    data class MassDelete(override val profile: ProfileInfo, val count: Int) : SyncQuestion
    data class DeletedElsewhere(override val profile: ProfileInfo) : SyncQuestion
}

/**
 * The sync in the running app (docs/agents/SYNC.md; PC SyncHub.cs): when a pass goes, turning it on and off, what to tell and to ask the
 * user. The pass itself — [SyncEngine], the app's data for it — [AppSyncHost]. Main thread only, unless said otherwise.
 */
object SyncHub {
    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private val rhythm = SyncRhythm()
    private var timer: Job? = null
    private var onScreen = false

    /** Null — not read yet, or [loadError]. */
    var settings by mutableStateOf<SyncSettings?>(null)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    private var stored = SyncSettings()

    var phase by mutableStateOf(SyncPhase.Off)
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
    private val forgetLater = HashSet<String>()

    // ───────────────────────────── settings ─────────────────────────────

    /** At the start of the app. Not connected — nothing else happens. */
    fun init() {
        AppData.onEdit = { quiet -> if (Looper.myLooper() == Looper.getMainLooper()) onEdit(quiet) else main.post { onEdit(quiet) } }
        scope.launch {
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
            if (settings != null) return
            settings = read
            stored = read
            loadError = null
        } catch (e: IOException) {
            ErrorReports.report(e, unhandled = false)
            loadError = "Не получилось прочитать настройки синхронизации. Закройте браузер и откройте снова."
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
        SyncEngine(host, store, key, c.folder, s.deviceId, s.deviceName.trim().ifEmpty { Build.MODEL }, dry, place = c.place, isCancelled = isCancelled)

    // ───────────────────────────── connecting ─────────────────────────────

    /** Writes a trial file, reads and deletes it, checks the password. Returns the other devices; [SyncException] — what is wrong. */
    suspend fun test(): List<OtherDevice> {
        val s = settings ?: return emptyList()
        val c = connection(s)
        c.problem()?.let { throw SyncException(it) }
        return withContext(Dispatchers.IO) { engine(c, c.deriveKey(), c.store(), s, AppSyncHost({ false })).run { test(); devices } }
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
        begin()
    }

    private fun begin() {
        generation++
        engine = null
        edited = true
        phase = SyncPhase.Waiting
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
                withContext(Dispatchers.IO) { engine(c, c.deriveKey(), c.store(), s, AppSyncHost({ false })).deleteOwn() }
            }
        } finally {
            engine = null
            host = null
            gate.unlock()
            rhythm.forget()
            phase = SyncPhase.Off
            error = null
            lastAt = null
            devices = emptyList()
            skipped = emptyMap()
            questions = emptyList()
            putOff = emptyMap()
            answers.clear()
        }
    }

    // ───────────────────────────── when ─────────────────────────────

    private fun now() = SystemClock.elapsedRealtime()

    private fun onEdit(quiet: Boolean) {
        if (!isEnabled) return
        edited = true
        // The history and tabs change with every page and are sent once in two minutes: the check of each minute is enough for them.
        if (!quiet) { rhythm.edited(now()); schedule() }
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
        if (isEnabled && (edited || engine?.waiting == true)) scope.launch { pass(force = true) }
    }

    fun syncNow() {
        if (isEnabled) scope.launch { pass(force = true) }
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

    private suspend fun pass(force: Boolean) {
        if (!canRun()) return
        rhythm.started(now())
        if (engine == null) {
            if (creating || !create()) return
        }
        if (!gate.tryLock()) { if (force) again = true; return }
        val e = engine
        val h = host
        if (!canRun() || e == null || h == null) { gate.unlock(); schedule(); return }
        cancelled = false
        // The usual check of every minute isn't worth showing.
        if (force || phase != SyncPhase.Synced) phase = SyncPhase.Working
        edited = false
        val began = onScreen
        val asked = askedNow.apply { clear() }
        try {
            withContext(Dispatchers.IO) { e.run(force) }
            rhythm.succeeded(now())
            lastAt = System.currentTimeMillis()
            devices = e.devices
            skipped = e.skipped.toMap()
            phase = SyncPhase.Synced
            error = null
            showQuestions(questions.filter { it is SyncQuestion.MassDelete && it.profile.id in asked } + deletedElsewhere(e))
        } catch (_: CancellationException) {
            edited = true
            if (isEnabled) phase = SyncPhase.Waiting
        } catch (x: Exception) {
            edited = true
            // Cut off in the middle, anything may be in its way.
            if (cancelled) phase = SyncPhase.Waiting
            // Android had frozen the app in the background, and the connection died: that isn't a failure yet.
            else if (!began && onScreen) { phase = SyncPhase.Waiting; rhythm.opened(now(), edited = true) }
            else fail(x)
        } finally {
            h.passEnded()
            forgetLater.forEach(e::forget)
            forgetLater.clear()
            gate.unlock()
        }
        val more = again
        again = false
        if (more && isEnabled) pass(force = true) else schedule()
    }

    private fun fail(x: Exception) {
        rhythm.failed(now())
        phase = SyncPhase.Error
        error = when (x) {
            is SyncException -> x.message
            is JsonError -> "Файл синхронизации испорчен."
            is IOException -> "Не получилось записать данные на телефон. Проверьте, есть ли свободное место."
            else -> "Что-то сломалось внутри браузера (${x.javaClass.simpleName})."
        }
        // Troubles of the network and of the storage are not errors of the app.
        if (x !is SyncException) ErrorReports.report(x, unhandled = false)
    }

    /** The key is derived from the password for over a second: outside the gate, so that nobody waits for it. */
    private suspend fun create(): Boolean {
        val s = settings ?: return false
        val mine = generation
        creating = true
        if (phase != SyncPhase.Error) phase = SyncPhase.Working
        try {
            val c = connection(s)
            c.problem()?.let { throw SyncException(it) }
            val h = AppSyncHost({ cancelled }, ::massDelete)
            val e = withContext(Dispatchers.Default) { engine(c, c.deriveKey(), c.store { cancelled }, s, h, isCancelled = { cancelled }) }
            if (mine != generation) return false
            engine = e
            host = h
            return true
        } catch (x: Exception) {
            if (mine == generation) { fail(x); schedule() }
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
        if (engine == null && !create()) throw SyncException(error ?: "Синхронизация сейчас занята. Попробуйте ещё раз.")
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
        onEdit(false)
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
                // With all that belongs to it: without its keys the profile would go to the cloud unlocked.
                for (key in listOf("profile/", "pcrypto/", "avatar/")) engine?.restore(key + q.profile.id)
                engine?.recheck(q.profile.id)
                syncNow()
            }
        }
    }
}

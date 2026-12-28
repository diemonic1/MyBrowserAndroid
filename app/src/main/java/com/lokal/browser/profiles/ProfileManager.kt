package com.lokal.browser.profiles

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.MainName
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Session
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.downloads.SavedFile
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.L
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.web.Browser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * What is done with profiles (docs/agents/PROFILES.md): opening another one without restarting the app, creating, deleting, the password,
 * and closing a profile with a password by itself. One thing at a time, under a cover ([busy]). Main thread only.
 */
object ProfileManager {
    /** A profile with a password is closed after so long in the background. */
    private const val LOCK_MS = 5 * 60_000L

    /** What the cover over the whole app shows. */
    class Busy(val profile: ProfileInfo, val text: String?)

    var busy by mutableStateOf<Busy?>(null)
        private set

    /** Something to tell the user in passing. */
    var onMessage: (String) -> Unit = {}
    /** Another profile is open: the screens start over. */
    var onOpened: () -> Unit = {}

    /** How long the cover takes to come. */
    var coverMs = 0L

    private val scope = MainScope()
    private val main = Handler(Looper.getMainLooper())
    private var coveredAt = 0L

    /** At the start of the app. */
    fun init() {
        WebProfiles.deleteMarked()
        WebProfiles.restoreFresh()
        Thread({ SavedFile.cleanOnce(BrowserApp.instance) }, "unfinished files").start()
        Incognito.cleanFiles(BrowserApp.instance.cacheDir)
        val first = AppData.profiles.first
        AppData.show(AppData.prepare(if (first.isDefault || WebProfiles.supported) first.id else ProfileInfo.DEFAULT_ID))
        AppData.session?.let(Extensions::open)
        Downloads.afterOpen()
    }

    /** [key] — of a profile with a password, from [unlock]; it is wiped here or when the profile is closed. */
    fun switchTo(id: String, key: ByteArray? = null) {
        val info = AppData.profiles.of(id)
        if (info == null || id == AppData.profile.id || (!info.isDefault && !canOpenOthers())) { key?.fill(0); return }
        work(info, null, L.t("profiles.error.not_opened"), key) { open(id, key) }
    }

    /** False — the WebView is too old, the user is told so. */
    fun canOpenOthers(): Boolean {
        if (!WebProfiles.supported) onMessage(L.t("profiles.webview_too_old"))
        return WebProfiles.supported
    }

    fun create(name: String) {
        if (busy != null || !canOpenOthers()) return
        val new = ProfileInfo(WebProfiles.newId(), name)
        work(new, null, L.t("profiles.error.not_created")) {
            withContext(Dispatchers.IO) { AppData.changeProfiles { it.copy(items = it.items + new) } }
            WebProfiles.created(new.id)
            open(new.id, null)
        }
    }

    fun rename(id: String, name: String) = quick(L.t("profiles.error.not_renamed")) { AppData.changeProfiles { all -> all.change(id) { MainName.rename(it, name) } } }

    /** Null — back to the one counted from the id. */
    fun recolor(id: String, color: String?) = quick(L.t("profiles.error.color_not_saved")) { AppData.changeProfiles { all -> all.change(id) { it.copy(color = color) } } }

    /** The private key, or null — the password is wrong. */
    suspend fun unlock(info: ProfileInfo, password: String): ByteArray? =
        withContext(Dispatchers.Default) { OpenTrace.begin("the password"); info.crypto?.let { ProfileVault.unlock(it, password) }.also { OpenTrace.step("checked") } }

    fun setPassword(id: String, password: String) = encrypt(id) { ProfileVault.create(password) }

    /** The password was set on another device: the same keys, or the data in the cloud couldn't be read. [keys] are wiped. */
    fun takePassword(id: String, keys: ProfileVault.Keys) {
        if (busy != null) keys.privateKey.fill(0) else encrypt(id) { keys }
    }

    private fun encrypt(id: String, make: () -> ProfileVault.Keys) {
        val info = AppData.profiles.of(id)?.takeIf { !it.isDefault && !it.hasPassword } ?: return
        work(info, L.t("profiles.busy.encrypting"), L.t("profiles.error.not_encrypted")) {
            val keys = withContext(Dispatchers.Default) { make() }
            convert(id, keys.privateKey) {
                ProfileSealing.seal(AppData.filesOf(id), keys) {
                    AppData.changeProfiles { all -> all.change(id) { it.copy(crypto = keys.crypto, notifyInBackground = false) } }
                }
            }
            onMessage(L.t("profiles.password_set"))
        }
    }

    fun changePassword(id: String, key: ByteArray, password: String) {
        val info = AppData.profiles.of(id)?.takeIf { it.hasPassword } ?: return key.fill(0)
        work(info, L.t("profiles.busy.changing_password"), L.t("profiles.error.password_not_changed"), key) {
            try {
                val crypto = withContext(Dispatchers.Default) { ProfileVault.rewrap(info.crypto!!, key, password) }
                withContext(Dispatchers.IO) { AppData.changeProfiles { all -> all.change(id) { it.copy(crypto = crypto) } } }
            } finally {
                key.fill(0)
            }
            onMessage(L.t("profiles.password_changed"))
        }
    }

    fun removePassword(id: String, key: ByteArray) {
        val info = AppData.profiles.of(id)?.takeIf { it.hasPassword } ?: return key.fill(0)
        work(info, L.t("profiles.busy.decrypting"), L.t("profiles.error.password_not_removed"), key) {
            convert(id, key) {
                ProfileSealing.unseal(AppData.filesOf(id), key) { AppData.changeProfiles { all -> all.change(id) { it.copy(crypto = null) } } }
            }
            onMessage(L.t("profiles.password_removed"))
        }
    }

    /** Can't be undone: the user has confirmed it. The WebView's part goes at the next start ([WebProfiles.deleteMarked]). */
    fun delete(id: String) {
        val info = AppData.profiles.of(id)?.takeIf { !it.isDefault } ?: return
        work(info, L.t("profiles.busy.deleting"), L.t("profiles.error.not_deleted")) {
            Downloads.stopOf(id)
            if (AppData.profile.id == id) open(ProfileInfo.DEFAULT_ID, null)
            withContext(Dispatchers.IO) {
                AppData.changeProfiles { it.without(id) }
                AppData.inOrder {
                    VaultFiles.forget(AppData.filesOf(id))
                    AppData.deleteFolder(id)
                }
            }
            onMessage(L.t("profiles.deleted", "name" to info.name))
        }
    }

    /** Files of the profile are turned into others: meanwhile it can't be open. [key] is wiped, unless the profile opens with it again. */
    private suspend fun convert(id: String, key: ByteArray, action: () -> Unit) {
        val wasOpen = AppData.profile.id == id
        var kept = false
        ErrorReports.paused = true
        try {
            Downloads.stopOf(id)
            if (wasOpen) open(ProfileInfo.DEFAULT_ID, null)
            ErrorReports.paused = true
            withContext(Dispatchers.IO) { AppData.inOrder(action) }
        } finally {
            // Whether it worked or not, the user stays where they were.
            if (wasOpen && AppData.profile.id != id) {
                kept = AppData.profiles.of(id)?.hasPassword == true
                open(id, if (kept) key else null)
            }
            if (!kept) key.fill(0)
            ErrorReports.paused = AppData.profile.hasPassword
        }
    }

    private suspend fun open(id: String, key: ByteArray?) {
        if (key != null) ErrorReports.paused = true
        val next = try {
            withContext(Dispatchers.IO) { AppData.prepare(id, key) }
        } catch (e: Exception) {
            key?.fill(0)
            throw e
        }
        // The change itself must not be seen.
        delay(coveredAt + coverMs - SystemClock.uptimeMillis())
        OpenTrace.step("the cover is there")
        val old = replace(next)
        OpenTrace.step("shown")
        Choreographer.getInstance().run { postFrameCallback { postFrameCallback { OpenTrace.step("the second frame begins") } } }
        if (old != null) withContext(Dispatchers.IO) { AppData.close(old) }
        OpenTrace.step("the former one is written")
        ErrorReports.paused = AppData.profile.hasPassword
        remember()
    }

    /** All that is left of the open profile on the screen and in memory gives way to [next]. */
    private fun replace(next: Session): Session? {
        // Its list can be written only while it is open.
        if (AppData.profile.hasPassword) Downloads.stopOf(AppData.profile.id)
        onOpened()
        Browser.closeAll()
        Extensions.close()
        WebProfiles.prepare(next.id)
        val old = AppData.show(next)
        Extensions.open(next)
        Browser.forgetProfile()
        Downloads.afterOpen()
        return old
    }

    /** What to open at the next start. */
    private suspend fun remember() {
        val now = AppData.profile
        if (!now.hasPassword) withContext(Dispatchers.IO) {
            try {
                AppData.changeProfiles { it.copy(last = now.id) }
            } catch (e: IOException) {
                ErrorReports.report(e, unhandled = false)
            }
        }
    }

    private fun work(info: ProfileInfo, text: String?, failed: String, key: ByteArray? = null, action: suspend () -> Unit) {
        if (busy != null) { key?.fill(0); return }
        OpenTrace.begin(if (info.hasPassword) "with a password" else "without a password")
        busy = Busy(info, text)
        coveredAt = SystemClock.uptimeMillis()
        scope.launch {
            quickly(failed) {
                // The sync may be in the middle of its files.
                SyncHub.pause()
                OpenTrace.step("sync has stopped")
                action()
            }
            ErrorReports.paused = AppData.profile.hasPassword
            busy = null
            OpenTrace.step("the cover goes away")
            SyncHub.profilesChanged()
        }
    }

    private inline fun quickly(failed: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            if (e !is IOException) ErrorReports.report(e, unhandled = false)
            onMessage(failed)
        }
    }

    private fun quick(failed: String, action: () -> Unit) = quickly(failed, action)

    // Closing by itself.

    /** When the app left the screen; null — it is there. */
    private var leftAt: Long? = null

    private val alarm by lazy {
        PendingIntent.getBroadcast(BrowserApp.instance, 0, Intent(BrowserApp.instance, LockAlarm::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun onBackground() {
        val now = SystemClock.elapsedRealtime()
        leftAt = now
        if (busy == null && !AppData.profile.hasPassword) return
        // Android freezes an app in the background, and our own timer with it; the alarm wakes both.
        main.postDelayed(::lockIfTime, LOCK_MS)
        BrowserApp.instance.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + LOCK_MS, alarm)
    }

    fun onForeground() {
        main.removeCallbacksAndMessages(null)
        lockIfTime()
        leftAt = null
        BrowserApp.instance.getSystemService(AlarmManager::class.java).cancel(alarm)
    }

    internal fun lockIfTime() {
        val left = leftAt ?: return
        if (SystemClock.elapsedRealtime() - left >= LOCK_MS) lock()
    }

    /** Closes a profile with a password at once: nothing of it may be seen or stay in memory. */
    fun lock() {
        if (busy != null) {
            main.postDelayed(::lock, 1_000)
            return
        }
        if (!AppData.profile.hasPassword) return
        // There is no time to wait for the end of the pass; from now on it changes nothing and leaves by itself.
        SyncHub.cut()
        val old = replace(AppData.prepare(AppData.profiles.first.id))
        if (old != null) AppData.close(old)
        ErrorReports.paused = false
        SyncHub.profilesChanged()
    }

    /** The app is closed, the profile waits only for its last pass. */
    private var closing = false

    /** The app is closed: its tabs go to the cloud first, [lock] would break that off. */
    fun lockWhenSent() {
        if (!AppData.profile.hasPassword) return lock()
        closing = true
        scope.launch {
            SyncHub.waitForPass()
            finishClosing()
        }
    }

    /** Also when the app is opened again before that: without the password the profile isn't shown. */
    fun finishClosing() {
        if (!closing) return
        closing = false
        lock()
    }

    /** Wakes the app when it is time to close the profile. */
    class LockAlarm : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lockIfTime()
    }
}

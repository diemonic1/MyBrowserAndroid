package com.lokal.browser.updates

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.downloads.Cancelled
import com.lokal.browser.downloads.FileSink
import com.lokal.browser.downloads.HttpDownload
import com.lokal.browser.downloads.SinkError
import com.lokal.browser.l10n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Updating the app (docs/RELEASE.md): the check at the start, "Check for updates" in the settings, downloading. The installing itself is Android's own
 * window: it asks the user and refuses an APK signed with another key. Main thread; the window is ui/UpdateDialog.kt.
 */
object Updates {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        /** Only after a check by hand. */
        data object UpToDate : State
        data object CheckFailed : State
        /** [error] — why the last try to install did not work. */
        data class Available(val release: AppRelease, val error: String? = null) : State
        data class Downloading(val release: AppRelease) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set
    /** Of the download, 0–100. */
    var percent by mutableIntStateOf(0)
        private set

    private val scope: CoroutineScope = MainScope()
    private var download: Job? = null
    private var isStarted = false
    private val folder get() = File(BrowserApp.instance.cacheDir, "updates")

    val version: String get() = installed()?.versionName.orEmpty()
    private fun installed(): PackageInfo? = BrowserApp.instance.run { packageManager.getPackageInfo(packageName, 0) }
    @Suppress("DEPRECATION")
    private fun PackageInfo.build(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
    private fun isNewer(release: AppRelease) = release.build > (installed()?.build() ?: Long.MAX_VALUE)

    /** Once for a start of the app, when its window is there. Quiet: without a network nothing is said. */
    fun onStart() {
        if (isStarted) return
        isStarted = true
        scope.launch {
            delay(5_000) // the page comes first
            // An APK left from the previous update.
            if (state !is State.Downloading) withContext(Dispatchers.IO) { folder.deleteRecursively() }
            if (!AppData.settings.checkUpdates || state != State.Idle) return@launch
            val release = try { withContext(Dispatchers.IO) { AppReleases.latest() } } catch (e: IOException) { return@launch log("The check failed", e) }
            if (release != null && isNewer(release) && state == State.Idle) state = State.Available(release)
        }
    }

    fun checkNow() {
        if (state != State.Idle) return
        state = State.Checking
        scope.launch {
            val found = try {
                val release = withContext(Dispatchers.IO) { AppReleases.latest() }
                if (release != null && isNewer(release)) State.Available(release) else State.UpToDate
            } catch (e: IOException) {
                log("The check failed", e)
                State.CheckFailed
            }
            if (state == State.Checking) state = found
        }
    }

    /** "Later", "Cancel", a tap outside. */
    fun close() {
        download?.cancel()
        download = null
        state = State.Idle
    }

    fun install(release: AppRelease) {
        if (state is State.Downloading) return
        percent = 0
        state = State.Downloading(release)
        download = scope.launch {
            val error = try {
                val apk = withContext(Dispatchers.IO) { fetch(release, this) }
                if (!isActive) return@launch
                openInstaller(apk)
            } catch (_: Cancelled) {
                return@launch
            } catch (e: IOException) {
                if (!isActive) return@launch
                log("The update was not downloaded", e)
                HttpDownload.errorText(e)
            }
            // The window stays: the user may refuse in Android's window and come back.
            state = State.Available(release, error)
        }
    }

    /** The APK checked and ready; an [IOException] if it could not be downloaded. */
    private fun fetch(release: AppRelease, job: CoroutineScope): File? {
        val file = File(folder, "MyBrowser_v${release.version}.apk")
        if (file.exists() && isGood(file, release)) return file // the user has already downloaded it and refused to install
        folder.deleteRecursively()
        if (!folder.mkdirs()) throw SinkError(IOException("No folder for the update"))
        val part = File(folder, "part")
        var out = FileOutputStream(part)
        try {
            HttpDownload(release.apk, "MyBrowser", { null }, NoCookies, { !job.isActive }).run({
                object : FileSink {
                    override fun reset() { out.close(); out = FileOutputStream(part) }
                    override fun write(bytes: ByteArray, count: Int) = try { out.write(bytes, 0, count) } catch (e: IOException) { throw SinkError(e) }
                }
            }) { got, size ->
                val now = if (size != null && size > 0) (got * 100 / size).toInt().coerceIn(0, 100) else 0
                if (now != percent) scope.launch { percent = now }
            }
        } finally {
            out.close()
        }
        if (!part.renameTo(file)) throw SinkError(IOException("The update was not renamed"))
        return file.takeIf { isGood(it, release) }
    }

    /** The file is whole and is a newer version of this very app. */
    private fun isGood(file: File, release: AppRelease): Boolean {
        if (release.sha256 != null && !AppReleases.hasSum(file, release.sha256)) return false
        val app = BrowserApp.instance
        val inside = app.packageManager.getPackageArchiveInfo(file.path, 0) ?: return false
        return inside.packageName == app.packageName && inside.build() > (installed()?.build() ?: Long.MAX_VALUE)
    }

    /** Null — Android's window is open. */
    private fun openInstaller(apk: File?): String? {
        if (apk == null) return L.t("updates.error.bad_file")
        val app = BrowserApp.instance
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            app.startActivity(intent)
            null
        } catch (e: ActivityNotFoundException) {
            log("No installer", e)
            L.t("updates.error.no_installer")
        }
    }

    private object NoCookies : HttpDownload.Cookies {
        override fun get(url: String): String? = null
        override fun set(url: String, cookie: String) = Unit
    }

    private fun log(what: String, e: Exception) { Log.w("MyBrowser", "Updates: $what", e) }
}

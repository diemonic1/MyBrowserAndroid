package com.lokal.browser.errors

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.webkit.WebViewCompat
import java.io.File
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Anonymous error reports to BugSnag, only with the user's consent; rules in docs/agents/ERRORS.md, as on the PC.
 * BugSnag's own SDK isn't used on purpose: it adds the phone's data and decides by itself what to send.
 */
object ErrorReports {
    private const val TAG = "MyBrowser"

    private lateinit var app: Context
    private lateinit var queue: ErrorQueue
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "error-reports").apply { isDaemon = true } }

    /** A profile with a password is open: nothing is reported about it. */
    @Volatile
    var paused = false
        set(value) {
            field = value
            markPrivate()
        }

    /** An incognito session goes on: the same. */
    @Volatile
    var incognito = false
        set(value) {
            field = value
            markPrivate()
        }

    private val silent get() = paused || incognito
    private fun markPrivate() { if (::queue.isInitialized) queue.isPrivate = silent }

    /** At the start of the app, before anything else can fail. */
    fun init(context: Context) {
        app = context.applicationContext
        queue = ErrorQueue(File(app.filesDir, "error-reports"), ERROR_REPORTS_KEY)
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            report(e, fatal = true)
            system?.uncaughtException(thread, e)
        }
    }

    /** Consent is given (at the start or just now): send what waits and see whether the app died last time. */
    fun allow() {
        queue.open()
        val wasPrivate = queue.isPrivate
        queue.isPrivate = silent
        worker.execute {
            runCatching { findDeaths(wasPrivate) }.onFailure { Log.w(TAG, "exit reasons", it) }
            queue.send()
        }
    }

    fun forbid() = queue.close()

    /**
     * [unhandled] — nobody expected it; [fatal] — the app is about to close, sending is waited for up to 3 seconds;
     * [kind] — a name instead of the exception's type.
     */
    fun report(error: Throwable, unhandled: Boolean = true, fatal: Boolean = false, kind: String? = null) {
        if (!queue.isOpen || silent || (!fatal && isOrdinary(error))) return
        try {
            val now = System.currentTimeMillis()
            if (!queue.add(ErrorEvent.of(error, source(), now, unhandled, fatal, kind, names()), now)) return
            val sent = worker.submit { queue.send() }
            if (fatal) runCatching { sent.get(3, TimeUnit.SECONDS) }
        } catch (own: Exception) {
            Log.w(TAG, "error report", own)
        }
    }

    /** No network or a cancelled job are not errors of the app. */
    private fun isOrdinary(e: Throwable) = e is CancellationException || e is UnknownHostException || e is SocketException ||
        e is SocketTimeoutException || e is SSLException

    private fun findDeaths(wasPrivate: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = System.currentTimeMillis()
        val known = queue.checkedUntil
        queue.checkedUntil = now
        if (wasPrivate || known == null) return
        val manager = app.getSystemService(ActivityManager::class.java)
        for (exit in manager.getHistoricalProcessExitReasons(app.packageName, 0, 20)) {
            if (exit.timestamp <= known) continue
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "NativeCrash ${exit.status}"
                ApplicationExitInfo.REASON_ANR -> "NotResponding"
                else -> continue // REASON_CRASH — a Kotlin exception, it has a report with the place already
            }
            queue.add(ErrorEvent.ofExit(kind, exit.description, source(), exit.timestamp, names()), now)
        }
    }

    private fun source() = ErrorSource(
        appVersion = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty(),
        osVersion = Build.VERSION.RELEASE,
        apiLevel = Build.VERSION.SDK_INT,
        webView = runCatching { WebViewCompat.getCurrentWebViewPackage(app)?.versionName }.getOrNull(),
    )

    /** The phone's name often has its owner's in it. */
    private fun names() = listOfNotNull(runCatching { Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull())
}

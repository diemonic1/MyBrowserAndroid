package com.lokal.browser.downloads

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lokal.browser.MainActivity
import com.lokal.browser.R
import com.lokal.browser.data.Download
import com.lokal.browser.l10n.L

/** Keeps downloads going with the app in the background (VideoPlayer_Android data/DownloadService.kt): one notification for all of them. */
class DownloadService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    /** What was already over when the service started. */
    private var before = emptySet<String>()
    private val tick = object : Runnable {
        override fun run() {
            if (Downloads.recent.none { it.active }) return finish()
            manager.notify(PROGRESS, progress())
            main.postDelayed(this, 1000)
        }
    }

    private val manager get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) Downloads.cancelAll()
        createChannel(manager)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(PROGRESS, progress(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(PROGRESS, progress())
        } catch (_: IllegalStateException) {
            // Not allowed from the background: files go on while the app is alive.
        }
        if (wake == null) {
            before = Downloads.recent.filter { !it.active }.map { it.id }.toSet()
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyBrowser:downloads").apply { acquire() }
            @Suppress("DEPRECATION")
            wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MyBrowser:downloads").apply { acquire() }
        }
        main.removeCallbacks(tick)
        main.post(tick)
        return START_NOT_STICKY
    }

    private fun finish() {
        val over = Downloads.recent.filter { !it.active && it.id !in before && it.state != Download.State.Cancelled }
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (over.isNotEmpty()) manager.notify(RESULT, result(over))
        isRunning = false
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloads.stopBySystem()
        finish()
    }

    override fun onDestroy() {
        isRunning = false
        main.removeCallbacks(tick)
        wake?.release()
        wifi?.release()
        super.onDestroy()
    }

    private fun openList(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_DOWNLOADS), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun base(title: String, text: String) = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_download)
        .setContentTitle(title).setContentText(text).setContentIntent(openList()).setSilent(true)

    private fun progress(): Notification {
        val active = Downloads.recent.filter { it.active }
        val known = active.mapNotNull { Downloads.progress[it.id] }
        val percent = overallPercent(known, active.size - known.size)
        val text = if (known.isEmpty()) L.t("downloads.connecting") else progressText(
            Downloads.Progress(known.sumOf { it.got }, if (percent == null) null else known.sumOf { it.size ?: 0 }, known.sumOf { it.speed }),
        )
        val cancel = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return base(active.singleOrNull()?.let { if (Downloads.nameless(it.id)) L.t("downloads.notification.running_file") else it.name } ?: L.t("downloads.notification.running_count", "count" to active.size), text)
            .setProgress(100, percent ?: 0, percent == null).setOngoing(true).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, if (active.size > 1) L.t("downloads.cancel_all") else L.t("downloads.cancel"), cancel).build()
    }

    private fun result(over: List<Download>): Notification {
        val failed = over.count { it.state == Download.State.Failed }
        val title = when {
            failed == 0 -> if (over.size == 1) L.t("downloads.notification.done_file") else L.t("downloads.notification.done_count", "count" to over.size)
            over.size == 1 -> L.t("downloads.notification.failed_file")
            else -> L.t("downloads.notification.failed_count", "count" to failed, "total" to over.size)
        }
        return base(title, over.filterNot { Downloads.nameless(it.id) }.joinToString(", ") { it.name }).setAutoCancel(true).build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val PROGRESS = 1
        private const val RESULT = 2
        private const val CANCEL = "com.lokal.browser.CANCEL_DOWNLOADS"
        private var isRunning = false

        private fun createChannel(manager: NotificationManager) =
            manager.createNotificationChannel(NotificationChannel(CHANNEL, L.t("downloads.title"), NotificationManager.IMPORTANCE_LOW))

        /** The channel's name is seen in the phone's settings; the notification of a running download renews itself every second. */
        fun languageChanged(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) != null) createChannel(manager)
        }

        fun start(context: Context) {
            if (isRunning) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
                isRunning = true
            } catch (_: IllegalStateException) {
                // From the background (Android 12+): the file is downloaded while the app is alive.
            }
        }
    }
}

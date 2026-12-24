package com.lokal.browser.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lokal.browser.MainActivity
import com.lokal.browser.R

/**
 * Keeps the app alive while the last pass goes. Swiped away from the list of recent apps, a process without a foreground service is killed
 * within half a second, and what was being sent is lost. [SyncHub] starts and stops it. Main thread only.
 */
class SyncService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        starting = false
        try {
            // First of all, even if it is no longer wanted: the system punishes a service that hasn't done it.
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, notification())
        } catch (_: IllegalStateException) {
            // Not allowed now: the pass goes on while the app is alive.
        }
        if (!wanted) { finish(); return START_NOT_STICKY }
        if (wake == null) wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyBrowser:sync").apply { acquire(LONGEST_MS) }
        main.removeCallbacksAndMessages(null)
        main.postDelayed(::finish, LONGEST_MS)
        return START_NOT_STICKY
    }

    private fun finish() {
        wanted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        if (running === this) running = null
        main.removeCallbacksAndMessages(null)
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    /** Android 12+ shows it only if the pass takes over ten seconds. */
    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Синхронизация", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_sync).setContentTitle("Вкладки отправляются в облако").setContentIntent(open)
            .setSilent(true).setOngoing(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).build()
    }

    companion object {
        private const val CHANNEL = "sync"
        private const val ID = 3
        /** Without a network the app must not hang on for long. */
        const val LONGEST_MS = 60_000L
        private var running: SyncService? = null
        private var wanted = false
        /** Asked for, but [onStartCommand] hasn't come yet: stopped now, the service would bring the app down. */
        private var starting = false

        fun start(context: Context) {
            if (wanted) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, SyncService::class.java))
                wanted = true
                starting = true
            } catch (_: IllegalStateException) {
                // From the background (Android 12+).
            }
        }

        fun stop() {
            wanted = false
            if (!starting) running?.finish()
        }
    }
}

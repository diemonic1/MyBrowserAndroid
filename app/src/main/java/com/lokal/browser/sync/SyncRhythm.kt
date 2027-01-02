package com.lokal.browser.sync

/** When the next pass is (SYNC.md, 7; PC SyncHub.cs). Only while the app is on the screen. Times — milliseconds of any clock. [isEco] — the power saving mode: an ordinary pass is rarer. Tested in SyncAppTest. */
class SyncRhythm(private val isEco: () -> Boolean = { false }) {
    var next = Long.MAX_VALUE
        private set
    /** In a row. */
    var failures = 0
        private set
    private var doneAt: Long? = null
    private var watchUntil = Long.MIN_VALUE

    /** The app is opened, or the sync has just been turned on. Coming back every few seconds isn't a reason to ask the cloud each time. */
    fun opened(now: Long, edited: Boolean = false) {
        failures = 0
        next = maxOf(now + SOON, if (edited) 0 else doneAt?.plus(OFTEN) ?: 0)
    }

    /** One edit after another go together. After a failure its own pause is waited for, not every edit. */
    fun edited(now: Long) { if (failures == 0) next = minOf(next, now + AFTER_EDIT) }

    fun started(now: Long) { next = now + if (now < watchUntil) WATCH else if (isEco()) EVERY_ECO else EVERY }

    /** The power saving mode was turned off: its long pause isn't waited out. */
    fun ecoEnded(now: Long) { if (failures == 0 && next != Long.MAX_VALUE) next = minOf(next, now + EVERY) }

    /** The others are called: their answers are looked for more often, but not for long — they see the call within a minute. */
    fun watch(now: Long) { watchUntil = now + WATCH_FOR }
    fun stopWatching() { watchUntil = Long.MIN_VALUE }

    fun succeeded(now: Long) { failures = 0; doneAt = now }

    /** No network or the storage is down: more and more seldom. */
    fun failed(now: Long) {
        failures++
        next = now + minOf(600L, 30L shl minOf(failures, 5)) * 1000
    }

    fun forget() { next = Long.MAX_VALUE; failures = 0; doneAt = null; stopWatching() }

    companion object {
        const val SOON = 1_000L
        const val OFTEN = 30_000L
        const val AFTER_EDIT = 5_000L
        const val EVERY = 60_000L
        const val EVERY_ECO = 600_000L
        const val WATCH = 5_000L
        const val WATCH_FOR = 120_000L
    }
}

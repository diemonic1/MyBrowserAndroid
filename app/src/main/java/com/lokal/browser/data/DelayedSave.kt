package com.lokal.browser.data

import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Writes a file that changes often: no more than once in [delayMs], on the thread of [executor]. */
class DelayedSave(private val store: JsonStore, private val delayMs: Long, private val executor: ScheduledExecutorService) {
    private val writing = Any()
    private var waiting: (() -> JSONObject)? = null
    private var scheduled = false

    /** [make] is called later on another thread: it must only use data that no longer changes. */
    @Synchronized
    fun put(make: () -> JSONObject) {
        waiting = make
        if (scheduled) return
        scheduled = true
        executor.schedule(::flush, delayMs, TimeUnit.MILLISECONDS)
    }

    /** What waits isn't needed any more. */
    @Synchronized
    fun drop() { waiting = null }

    /** Writes now, if there is something to write. Couldn't — throws, and the data wait for the next time. */
    fun flush() = synchronized(writing) {
        take()?.let {
            try {
                store.write(it())
            } catch (e: IOException) {
                putBack(it)
                throw e
            }
        }
        Unit
    }

    @Synchronized
    private fun putBack(make: () -> JSONObject) {
        if (waiting == null) waiting = make
    }

    @Synchronized
    private fun take(): (() -> JSONObject)? {
        scheduled = false
        return waiting.also { waiting = null }
    }
}

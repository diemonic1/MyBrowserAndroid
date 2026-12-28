package com.lokal.browser.profiles

/**
 * How long each step of opening a profile takes (PC Core/OpenTrace.cs): only names of steps and milliseconds, never a name, an id or an address.
 * Goes to logcat of a debug build and nowhere else: `adb logcat -d -s MBOpen`. Any thread.
 */
object OpenTrace {
    /** Null — nobody listens (an ordinary build, tests). */
    @Volatile var out: ((String) -> Unit)? = null
    @Volatile private var start = 0L

    fun begin(what: String) {
        start = System.nanoTime()
        out?.invoke("=== $what")
    }

    fun step(text: String) {
        val write = out ?: return
        write("${(System.nanoTime() - start) / 1_000_000}".padStart(6) + "  " + text)
    }
}

package com.lokal.browser.ext

import com.lokal.browser.sync.JsonText

/** A place where code of an extension runs: a frame of a page, its window, the background. */
abstract class ExtContext(val kind: Kind, /** Of a page in a tab. */ val tab: Int = -1, val frame: Int = 0) {
    enum class Kind { Content, Page, Background }
    val isContent get() = kind == Kind.Content
    /** The address; from the page itself, but its site is checked with the engine. */
    var url = ""
    /** The same, but of an empty frame (`about:blank`) — that of the page around it. */
    open val address: String get() = url
    /** Events it has listeners for. */
    val listens = HashSet<String>()
    /** For `webNavigation`. Whose child a frame is, isn't known: all of them are called children of the page. */
    fun navigation(url: String) = JsonText.of(
        "tabId" to "$tab", "frameId" to "$frame", "parentFrameId" to if (frame == 0) "-1" else "0", "url" to JsonText.quote(url), "timeStamp" to "${System.currentTimeMillis()}", "processId" to "1",
        "transitionType" to "\"link\"", "transitionQualifiers" to "[]", "documentLifecycle" to "\"active\"", "frameType" to if (frame == 0) "\"outermost_frame\"" else "\"sub_frame\"",
    )
    /** Gets the text of a JSON object. */
    abstract fun send(json: String)
}

/**
 * Messages between the parts of one extension: `runtime.sendMessage`, `tabs.sendMessage`, ports. Each extension has a router of its own, so
 * another one's part can't get here at all. Payloads are JSON texts and pass through untouched. Pure, tested in ExtRouterTest.
 */
class ExtRouter {
    val contexts = LinkedHashSet<ExtContext>()

    private class Asked(val left: MutableSet<ExtContext>, var heard: Boolean, val answer: (String?, String?) -> Unit)
    private val asked = HashMap<Int, Asked>()
    private var next = 0

    private class Port(val owner: ExtContext, val others: MutableSet<ExtContext>, var heard: Boolean = false, val waiting: MutableSet<ExtContext> = HashSet(others))
    private val ports = HashMap<String, Port>()

    /** Everybody but the sender; not to pages of sites: they are written to through `tabs`. */
    fun ofExtension(from: ExtContext): List<ExtContext> = contexts.filter { it !== from && !it.isContent }
    fun ofTab(tab: Int, frame: Int?): List<ExtContext> = contexts.filter { it.isContent && it.tab == tab && (frame == null || it.frame == frame) }

    /** [answer] — the reply (null — `undefined`) or an error. */
    fun message(text: String, sender: String, to: List<ExtContext>, answer: (String?, String?) -> Unit) {
        if (to.isEmpty()) return answer(null, NOBODY)
        val id = ++next
        asked[id] = Asked(to.toMutableSet(), false, answer)
        for (c in to) c.send(JsonText.of("t" to "\"message\"", "q" to "$id", "m" to JsonText.quote(text), "s" to sender))
    }

    /** From whom the message went to: `none` — nobody listens there, `done` — listened and won't answer, `answer` — the reply. */
    fun replied(from: ExtContext, id: Int, what: String, text: String?) {
        val a = asked[id] ?: return
        if (from !in a.left) return
        if (what == "answer") {
            asked.remove(id)
            return a.answer(text, null)
        }
        a.left -= from
        if (what == "done") a.heard = true
        if (a.left.isEmpty()) {
            asked.remove(id)
            a.answer(null, if (a.heard) null else NOBODY)
        }
    }

    // ───────────────────────────── ports ─────────────────────────────

    fun connect(from: ExtContext, port: String, name: String, sender: String, to: List<ExtContext>) {
        if (port in ports) return
        if (to.isEmpty()) return from.send(closed(port, NOBODY))
        ports[port] = Port(from, to.toMutableSet())
        for (c in to) c.send(JsonText.of("t" to "\"connect\"", "p" to JsonText.quote(port), "n" to JsonText.quote(name), "s" to sender))
    }

    /** Whether anybody there listens for ports. */
    fun accepted(from: ExtContext, port: String, yes: Boolean) {
        val p = ports[port]?.takeIf { it.waiting.remove(from) } ?: return
        if (yes) p.heard = true else p.others -= from
        if (p.others.isEmpty()) { ports.remove(port); p.owner.send(closed(port, if (p.heard) null else NOBODY)) }
    }

    fun post(from: ExtContext, port: String, text: String) {
        val p = ports[port] ?: return
        val to = if (from === p.owner) p.others.toList() else if (from in p.others) listOf(p.owner) else return
        for (c in to) c.send(JsonText.of("t" to "\"post\"", "p" to JsonText.quote(port), "m" to JsonText.quote(text)))
    }

    fun disconnect(from: ExtContext, port: String) {
        val p = ports[port] ?: return
        if (from === p.owner) {
            ports.remove(port)
            p.others.forEach { it.send(closed(port, null)) }
        } else if (p.others.remove(from) && p.others.isEmpty()) {
            ports.remove(port)
            p.owner.send(closed(port, null))
        }
    }

    private fun closed(port: String, error: String?) = JsonText.of("t" to "\"closed\"", "p" to JsonText.quote(port), "e" to error?.let(JsonText::quote))

    /** The page or the window is gone: nobody waits for it any more. */
    fun remove(c: ExtContext) {
        if (!contexts.remove(c)) return
        for (id in asked.keys.toList()) if (c in asked[id]?.left.orEmpty()) replied(c, id, "done", null)
        for ((id, p) in ports.toMap()) if (p.owner === c || c in p.others) disconnect(c, id)
    }

    fun clear() {
        contexts.clear()
        asked.clear()
        ports.clear()
    }

    companion object { const val NOBODY = "Could not establish connection. Receiving end does not exist." }
}

/** `chrome.alarms`. [periodMs] — null: once. Pure. */
data class ExtAlarm(val name: String, val at: Long, val periodMs: Long?) {
    /** The next one after it has gone off at [now]: what was missed while the browser was closed isn't made up for. */
    fun after(now: Long): ExtAlarm? = periodMs?.let { p -> copy(at = if (at + p > now) at + p else now + p) }

    companion object {
        /** Chrome doesn't let them go off more often than twice a minute. */
        const val MIN_MS = 30_000L

        fun create(name: String, now: Long, whenMs: Double?, delayMinutes: Double?, periodMinutes: Double?): ExtAlarm {
            fun ms(minutes: Double) = (minutes * 60_000).toLong().coerceIn(MIN_MS, 10L * 365 * 24 * 3_600_000)
            val period = periodMinutes?.let(::ms)
            return ExtAlarm(name, whenMs?.toLong()?.coerceAtLeast(now) ?: (now + (delayMinutes?.let(::ms) ?: period ?: MIN_MS)), period)
        }
    }
}

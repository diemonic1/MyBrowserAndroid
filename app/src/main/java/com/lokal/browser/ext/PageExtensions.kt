package com.lokal.browser.ext

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptExecutionWorld
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewOutcomeReceiver
import com.lokal.browser.sync.JsonError
import com.lokal.browser.sync.JsonText

/**
 * Extensions on a page of a tab. Each has its own isolated world there: neither the page nor another extension sees its variables, its
 * `chrome` or the port to the app. Main thread.
 */
@SuppressLint("RequiresFeature")
class PageExtensions(private val web: WebView, tabId: String, /** The page is of incognito: only for the extensions allowed there. */ val incognito: Boolean) {
    val tab = Extensions.numberOf(tabId, incognito)

    /** A frame where scripts of an extension run. */
    private class Frame(tab: Int, number: Int, val proxy: JavaScriptReplyProxy) : ExtContext(Kind.Content, tab, number) {
        var parent: String? = null
        override val address get() = if (PageRule.isEmptyFrame(url)) parent.orEmpty() else url
        override fun send(json: String) = proxy.postMessage(json)
    }

    /** What an extension has put into this WebView. The port lives on after it is turned off: an old page must hear that it's over. */
    private class Link(val origins: Set<String>) {
        var ext: RunningExtension? = null
        var version = -1
        val scripts = ArrayList<ScriptHandler>()
        val frames = HashMap<String, Frame>()
    }
    private val links = HashMap<String, Link>()
    private var closed = false
    private var lastFrame = 0
    private var lastRun = 0
    private val runs = HashMap<Int, (String?) -> Unit>()

    /** Works from the next page on, like in Chrome. */
    fun attach(ext: RunningExtension) {
        if (closed || incognito && !ext.incognito) return
        val origins = ext.origins ?: setOf("*")
        var link = links[ext.id]
        if (link?.ext === ext && link.version == ext.version) return
        // Only its list of scripts has changed: those already on the page go on.
        if (link?.ext === ext) removeScripts(link) else link?.let(::detach)
        if (origins.isEmpty()) return
        val world = WebViewCompat.getExecutionWorld(web, worldOf(ext.id))
        if (link == null || link.origins != origins) {
            if (link != null) WebViewCompat.removeWebMessageListener(web, world, RunningExtension.PORT)
            link = Link(origins).also { it.frames += links[ext.id]?.frames.orEmpty(); links[ext.id] = it }
            val mine = link
            WebViewCompat.addWebMessageListener(web, RunningExtension.PORT, origins, world) { _, message, from, isMain, proxy ->
                message.data?.let { onMessage(mine, it, from.toString(), isMain, proxy) }
            }
        }
        link.ext = ext
        link.version = ext.version
        fun add(code: String, event: Int, where: JavaScriptExecutionWorld, sites: Set<String>) { link.scripts += WebViewCompat.addJavaScriptOnEvent(web, code, event, sites, where) }
        val start = WebViewCompat.INJECTION_EVENT_DOCUMENT_START
        add(ext.bootstrap("content", incognito = incognito), start, world, origins)
        val pageWorld by lazy { WebViewCompat.getExecutionWorld(web, JavaScriptExecutionWorld.PAGE_WORLD_NAME) }
        for ((i, g) in ext.groups.withIndex()) {
            val sites = g.rule.origins() ?: setOf("*")
            for (path in g.js) when {
                // Nothing of ours is there to check the address with, so each script does it itself.
                g.mainWorld -> add("(()=>{if(!${ruleCheck(g)})return;\n${ext.text(path)}\n})()", if (g.runAt == RunAt.Start) start else WebViewCompat.INJECTION_EVENT_DOCUMENT_END, pageWorld, sites)
                // Not inside a function: files of one extension share what they declare. The error stays in its world.
                g.runAt != RunAt.Idle -> add("if(!self.__mb||!__mb.fits($i))throw'not here';\n${ext.text(path)}\n//# sourceURL=${ext.base}$path", if (g.runAt == RunAt.Start) start else WebViewCompat.INJECTION_EVENT_DOCUMENT_END, world, sites)
            }
        }
    }

    fun detach(id: String) { links[id]?.let(::detach) }

    private fun removeScripts(link: Link) {
        link.scripts.forEach(ScriptHandler::remove)
        link.scripts.clear()
    }

    private fun detach(link: Link) {
        removeScripts(link)
        link.ext?.let { ext -> link.frames.values.forEach(ext.router::remove) }
        link.ext = null
        link.frames.clear()
    }

    /** The profile is closed, the page of incognito goes on: extensions of the next profile will come to it. */
    fun detachAll() {
        links.values.forEach(::detach)
        runs.clear()
    }

    fun close() {
        if (closed) return
        closed = true
        links.values.forEach(::detach)
        runs.clear()
        Extensions.pages -= this
    }

    private fun onMessage(link: Link, text: String, from: String, isMain: Boolean, proxy: JavaScriptReplyProxy) {
        try {
            val o = JsonText.fields(text)
            val id = o["c"] ?: return
            val m = JsonText.string(o["m"]) ?: return
            val call = o["i"]?.toIntOrNull() ?: 0
            val args = o["a"]?.let(JsonText::elements).orEmpty()
            val ext = link.ext
            if (closed || ext == null) return over(proxy, call)
            if (m == "hello") return hello(link, ext, id, args, from, isMain, proxy)
            // Of a page from before it was turned off and on again.
            val frame = link.frames[id] ?: return over(proxy, call)
            when (m) {
                "idle" -> runIdle(ext, frame)
                "ran" -> args.getOrNull(0)?.toIntOrNull()?.let { runs.remove(it)?.invoke(JsonText.string(args.getOrNull(1))) }
                "inject" -> inject(ext, frame, call, JsonText.string(args.getOrNull(0)).orEmpty())
                else -> ext.api.handle(frame, m, call, args)
            }
        } catch (_: JsonError) {
            // Nothing of ours.
        }
    }

    private fun over(proxy: JavaScriptReplyProxy, call: Int) {
        if (call > 0) proxy.postMessage(JsonText.of("t" to "\"result\"", "i" to "$call", "e" to "\"Extension context invalidated.\""))
    }

    private fun hello(link: Link, ext: RunningExtension, id: String, args: List<String>, from: String, isMain: Boolean, proxy: JavaScriptReplyProxy) {
        val url = JsonText.string(args.getOrNull(0)).orEmpty()
        // A page of another extension inside a site.
        if (from.endsWith(RunningExtension.HOST)) return
        // The engine knows better whose frame it is.
        if (!PageRule.isEmptyFrame(url) && ExtManifest.originOf(url) != ExtManifest.originOf("$from/")) return
        if (isMain) {
            // Another document: the frames of the former one are gone.
            for (old in link.frames.values) if (old.proxy !== proxy) ext.router.remove(old)
            link.frames.clear()
        }
        val frame = Frame(tab, if (isMain) 0 else ++lastFrame, proxy)
        frame.url = url
        frame.parent = JsonText.string(args.getOrNull(1))
        link.frames[id] = frame
        ext.router.contexts += frame
        ext.event("webNavigation.onCommitted", "[${frame.navigation(url)}]")
    }

    /** The page has changed its address by itself. */
    fun moved(url: String) = links.values.forEach { link ->
        val ext = link.ext ?: return@forEach
        val frame = link.frames.values.firstOrNull { it.frame == 0 } ?: return@forEach
        frame.url = url
        ext.event("webNavigation.onHistoryStateUpdated", "[${frame.navigation(url)}]")
    }
    fun loaded() = links.values.forEach { link -> link.frames.values.firstOrNull { it.frame == 0 }?.let { link.ext?.event("webNavigation.onCompleted", "[${it.navigation(it.url)}]") } }

    private fun runIdle(ext: RunningExtension, frame: Frame) {
        for (g in ext.groups) if (g.runAt == RunAt.Idle && !g.mainWorld && g.rule.fits(frame.url, frame.frame == 0, frame.parent))
            for (path in g.js) frame.proxy.run("${ext.text(path)}\n//# sourceURL=${ext.base}$path")
    }

    private fun JavaScriptReplyProxy.run(code: String) = executeJavaScript(code, NOTHING)

    /** A file of the extension that it wants to be a part of the page, but the page's own rules forbade it (chrome.js, at the end). */
    private fun inject(ext: RunningExtension, frame: Frame, call: Int, address: String) {
        val path = PackagePath.ofEncoded(address)
        val error = if (frame.frame == 0 && path != null && ext.manifest.isAccessible(path, frame.url) && ext.files.has(path)) null else "Not accessible"
        fun done() = frame.send(JsonText.of("t" to "\"result\"", "i" to "$call", "e" to error?.let(JsonText::quote)))
        if (error == null) web.evaluateJavascript(ext.text(path!!)) { done() } else done()
    }

    /** `scripting.executeScript`: [files] or [code] — an expression. */
    fun execute(ext: RunningExtension, frames: List<Int>?, all: Boolean, main: Boolean, files: List<String>?, code: String?, allowed: (ExtContext) -> Boolean, done: (String?, String?) -> Unit) {
        val where = links[ext.id]?.frames?.values.orEmpty().filter { allowed(it) && if (frames != null) it.frame in frames else it.frame == 0 || all }
        fun result(frame: Int, value: String?) = JsonText.of("frameId" to "$frame", "result" to value?.let(JsonText::quote))
        if (main) {
            // Into the page's own world the app gets only in the main frame.
            files?.forEach { web.evaluateJavascript(ext.text(it), null) }
            if (code == null) return done("[${result(0, null)}]", null)
            return web.evaluateJavascript(code) { value -> done("[${result(0, value)}]", null) }
        }
        if (where.isEmpty()) return done(null, "The page isn't ready for scripts")
        val results = arrayOfNulls<String>(where.size)
        var left = where.size
        for ((i, f) in where.withIndex()) {
            files?.forEach { f.proxy.run(ext.text(it)) }
            val run = ++lastRun
            fun end(value: String?) { results[i] = result(f.frame, value); if (--left == 0) done(results.joinToString(",", "[", "]"), null) }
            runs[run] = ::end
            f.proxy.run("__mb.run($run,async()=>${code ?: "undefined"})")
            // The frame may go away in the middle, and a tab that isn't shown may sleep. Not by the WebView's own `post`: it does nothing off the screen.
            Extensions.main.postDelayed({ runs.remove(run)?.invoke(null) }, RUN_MS)
        }
    }

    private fun ruleCheck(g: ContentScripts): String = "($CHECK)(${g.rule.toJson()})"

    companion object {
        private const val RUN_MS = 30_000L
        fun worldOf(id: String) = "mybrowser-ext-$id"

        /** The same as `fits` in chrome.js. */
        private const val CHECK = "r=>{if(self!==top&&!r.all)return false;let u=location.href;if(/^(about|blob|data):/.test(u)){if(!r.blank)return false;try{u=parent.location.href}catch(e){return false}}" +
            "u=u.split('#')[0];const a=l=>l.some(x=>new RegExp(x).test(u)),p=new URL(u).hostname.split('.'),h=l=>l.length>0&&p.some((_,i)=>l.includes(p.slice(i).join('.')));return(a(r.m)||h(r.mh))&&!a(r.x)&&!h(r.xh)&&(!r.g.length||a(r.g))&&!a(r.y)}"

        private val NOTHING = object : WebViewOutcomeReceiver<String, JavaScriptExecutionException> {
            override fun onResult(result: String) {}
            // The page is gone, or the script has failed: its own console has it.
            override fun onError(error: JavaScriptExecutionException) {}
        }
    }
}

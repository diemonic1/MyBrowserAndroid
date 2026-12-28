package com.lokal.browser.ext

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.Session
import com.lokal.browser.l10n.L
import com.lokal.browser.l10n.LanguageMatch
import com.lokal.browser.sync.JsonText
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.SoftReference
import java.util.concurrent.ConcurrentHashMap

/**
 * An enabled extension of the open profile: its files, storage, scripts for pages, the background. Made off the main thread by [open], used on
 * the main one. What it may ask for — [ExtApi].
 */
class RunningExtension private constructor(
    val installed: InstalledExtension, val files: ExtPackage, val manifest: ExtManifest, val storage: ExtStorage, private val session: Session,
    alarms: List<ExtAlarm>, /** Registered by the extension itself, as it gave them. */ registered: List<JSONObject>,
    /** What it lets the browser load; null — it has no such rules. */ val rules: ExtRules?,
) {
    val id = installed.id
    val base = baseOf(id)
    val router = ExtRouter()
    val api = ExtApi(this)

    var closed = false
        private set

    /** The user lets it work in incognito. Without that nothing of incognito may reach it: neither pages nor requests, tabs or events. Read on the engine's threads too. */
    @Volatile var incognito = false

    // ───────────────────────────── scripts of pages ─────────────────────────────

    var registered: List<JSONObject> = registered
        private set
    var groups: List<ContentScripts> = groupsOf(registered)
        private set
    /** Changes with [groups]: pages made earlier have to be given the new ones. */
    var version = 0
        private set

    private fun groupsOf(own: List<JSONObject>) = manifest.content + own.mapNotNull { ExtManifest.read(it, it.optString("id")) }

    fun register(all: List<JSONObject>) {
        registered = all
        groups = groupsOf(all)
        version++
        save("scripts") { JSONObject().put("Items", JSONArray().also { a -> all.filter { it.optBoolean("persistAcrossSessions", true) }.forEach(a::put) }) }
    }

    /** Sites where the extension has anything to do; null — everywhere, empty — nowhere. */
    val origins: Set<String>? get() {
        val patterns = groups.flatMap { it.rule.matches } + if ("scripting" in manifest.permissions) manifest.hosts else emptyList()
        if ("scripting" in manifest.permissions && "activeTab" in manifest.permissions) return null
        return patterns.map { it.origins() ?: return null }.flatten().toSet()
    }

    /** The file as a script or a style; what isn't there is just skipped, as in Chrome. */
    fun text(path: String): String = texts[path]?.get() ?: (try { files.text(path).orEmpty() } catch (_: ExtensionError) { "" }).also { texts[path] = SoftReference(it) }
    /** Scripts of an ad blocker are megabytes, and every tab needs them. */
    private val texts = ConcurrentHashMap<String, SoftReference<String>>()

    fun css(text: String) = text.replace("chrome-extension://__MSG_@@extension_id__/", base).replace("__MSG_@@extension_id__", id)

    /** The script that makes `chrome` in a world ([kind]: `content`, `page`, `background`). */
    fun bootstrap(kind: String, popup: Boolean = false, nonce: String? = null, incognito: Boolean = false): String {
        val content = kind == "content"
        val config = JsonText.of(
            "id" to JsonText.quote(id), "base" to JsonText.quote(base), "port" to "\"$PORT\"", "kind" to "\"$kind\"", "lang" to JsonText.quote(language),
            "manifest" to manifestText, "messages" to messagesText, "permissions" to JsonText.list(manifest.permissions),
            "hosts" to if (content) null else JsonText.list(manifest.hosts.map { it.text }),
            "hostRules" to if (content) null else JsonText.list(manifest.hosts.map { it.regex }),
            "rules" to if (content) groups.joinToString(",", "[", "]") { it.rule.toJson() } else "[]",
            "styles" to if (content) groups.withIndex().filter { it.value.css.isNotEmpty() }.joinToString(",", "[", "]") { (i, g) -> JsonText.of("rule" to "$i", "css" to JsonText.quote(css(g.css.joinToString("\n", transform = ::text)))) } else null,
            "popup" to "$popup", "incognito" to "$incognito", "nonce" to nonce?.let(JsonText::quote), "worker" to manifest.backgroundScripts.firstOrNull()?.let { JsonText.quote(base + it) },
        )
        return "$script($config)"
    }

    private val language = LanguageMatch.chrome(L.language)
    /** As strings: they are parsed on the page only when asked for. */
    private val manifestText = JsonText.quote(manifest.toJson())
    private val messagesText = JsonText.quote(JSONObject().also { all ->
        for ((name, m) in manifest.messages) all.put(name, JSONObject().put("message", m.optString("message")).putOpt("placeholders", m.optJSONObject("placeholders")))
    }.toString())

    val icon: Bitmap? by lazy { iconOf(files, manifest) }

    // ───────────────────────────── data ─────────────────────────────

    private fun save(name: String, make: () -> JSONObject) { if (!closed) session.saveExtension("ext/$id/$name.json", make) }

    fun saveStorage(area: String) { storage.all(area).let { items -> save(area) { ExtStorage.toJson(items) } } }

    var alarms: Map<String, ExtAlarm> = alarms.associateBy { it.name }
        set(value) {
            field = value
            save("alarms") { JSONObject().put("Items", JSONArray().also { a -> for (x in value.values) a.put(JSONObject().put("Name", x.name).put("At", x.at).putOpt("Period", x.periodMs)) }) }
            Extensions.alarmsChanged()
        }

    // ───────────────────────────── the background ─────────────────────────────

    private var background: ExtWeb? = null
    private var ready = false
    private val waiting = ArrayList<() -> Unit>()
    /** What the background listens to: it is woken for these. */
    val wakeFor = HashSet<String>()

    /** Runs [action] when the background, if there is one, is up. */
    fun withBackground(action: () -> Unit) {
        if (closed) return
        if (!manifest.hasBackground || ready) return action()
        waiting += action
        if (background != null) return
        background = ExtWeb(BrowserApp.instance, this, ExtContext.Kind.Background, manifest.backgroundPage ?: BACKGROUND).also { web ->
            // A script that never ends its beginning mustn't keep the others waiting.
            web.web.postDelayed({ if (background === web) backgroundReady() }, START_MS)
        }
    }

    fun backgroundReady() {
        if (ready || background == null) return
        ready = true
        val all = waiting.toList()
        waiting.clear()
        all.forEach { it() }
    }

    /** It starts again when there is work for it. */
    fun stopBackground() {
        val web = background ?: return
        background = null
        ready = false
        waiting.clear()
        web.close()
    }

    /** To everybody who listens; [wake] — also to the background that is asleep. */
    fun event(name: String, args: String, wake: Boolean = false) {
        val json = JsonText.of("t" to "\"event\"", "n" to JsonText.quote(name), "a" to args)
        fun send() { for (c in router.contexts.toList()) if (!c.isContent && (wake || name in c.listens)) c.send(json) }
        if (wake || name in wakeFor && !ready) withBackground(::send) else send()
    }

    // ───────────────────────────── the button ─────────────────────────────

    /** `what` and the tab (null — any) → the value. */
    private var button by mutableStateOf(emptyMap<Pair<String, Int?>, String>())
    fun button(what: String, tab: Int?): String? = button[what to tab] ?: button[what to null]
    fun setButton(what: String, tab: Int?, value: String) { button = button + ((what to tab) to value) }
    fun popup(tab: Int?): String? = button("popup", tab)?.let { ExtManifest.path(it.removePrefix(base)) } ?: if (button("popup", tab) == null) manifest.popup else null

    /** The tab the user has just used the extension on (`activeTab`), while it stays at this address. */
    var activeTab: Pair<Int, String>? = null

    /** The tab it was last told of as shown. */
    var shownTab: Int? = null

    /** The tab is closed, or the extension may not know of it any more. */
    fun forgetTabs(which: (Int) -> Boolean) {
        button = button.filterKeys { (_, tab) -> tab == null || !which(tab) }
        activeTab = activeTab?.takeUnless { which(it.first) }
    }

    /** Nothing of it is left in memory, whatever is still running can't reach anything. */
    fun close() {
        if (closed) return
        closed = true
        stopBackground()
        router.clear()
        storage.wipe()
        texts.clear()
        Extensions.io.execute { files.close() }
    }

    companion object {
        const val PORT = "mybrowserExt"
        const val BACKGROUND = "_generated_background_page.html"
        const val HOST = ".mb-ext.invalid"
        private const val START_MS = 10_000L

        fun baseOf(id: String) = "https://$id$HOST/"

        private val script: String by lazy { BrowserApp.instance.assets.open("ext/chrome.js").use { String(it.readBytes()) }.trim() }

        /** Not on the main thread. */
        fun open(e: InstalledExtension, pack: java.io.File, session: Session, rulesFolder: java.io.File): RunningExtension {
            val files = ExtPackage(pack)
            try {
                val manifest = ExtManifest.parse(files::read)
                fun read(name: String) = com.lokal.browser.data.JsonStore(session.files, "ext/${e.id}/$name.json").read()
                lateinit var running: RunningExtension
                val storage = ExtStorage("unlimitedStorage" in manifest.permissions) { area -> running.saveStorage(area) }
                for (area in listOf("local", "sync")) storage.load(area, ExtStorage.fromJson(read(area)))
                fun items(name: String) = read(name).optJSONArray("Items").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) } }
                val alarms = items("alarms").map { ExtAlarm(it.optString("Name"), it.optLong("At"), if (it.has("Period")) it.optLong("Period") else null) }
                val rules = if (!manifest.hasRules) null else ExtRules(manifest, files::open, rulesFolder, read("rules")) { state ->
                    com.lokal.browser.ext.Extensions.main.post { running.save("rules") { state } }
                }
                running = RunningExtension(e, files, manifest, storage, session, alarms, items("scripts"), rules)
                return running
            } catch (x: Exception) {
                files.close()
                throw x
            }
        }

        fun iconOf(files: ExtPackage, m: ExtManifest): Bitmap? = try {
            m.icon?.let { files.read(it, 2 * 1024 * 1024) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        } catch (_: ExtensionError) { null }
    }
}

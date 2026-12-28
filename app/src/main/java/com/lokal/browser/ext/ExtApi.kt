package com.lokal.browser.ext

import com.lokal.browser.data.AppData
import com.lokal.browser.profiles.WebProfiles
import com.lokal.browser.sync.JsonError
import com.lokal.browser.sync.JsonText
import com.lokal.browser.web.Browser
import com.lokal.browser.web.BrowserIdentity
import com.lokal.browser.web.isWebUrl
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Base64

/**
 * What the scripts of an extension ask for (assets/ext/chrome.js). A script on a page of a site has only what Chrome gives it: the storage,
 * messages, its own files; everything else is for the extension's own pages. Main thread.
 */
class ExtApi(private val ext: RunningExtension) {
    private class Refused(message: String) : Exception(message)
    private fun no(message: String): Nothing = throw Refused(message)

    /** A message of [c] as it came: `{"c":…,"i":number of the call or 0,"m":what,"a":[…]}`. */
    fun handle(c: ExtContext, m: String, call: Int, args: List<String>) {
        var answered = false
        val answer = { value: String?, error: String? ->
            if (call > 0 && !answered) c.send(JsonText.of("t" to "\"result\"", "i" to "$call", "r" to value, "e" to error?.let(JsonText::quote)))
            answered = true
        }
        try {
            if (c.isContent && m !in FOR_CONTENT) no("Access to this API is denied for content scripts")
            if (m.startsWith("dnr.") && !ext.manifest.hasRules) no("The extension has no permission 'declarativeNetRequest'")
            permission(m)?.let { if (it !in ext.manifest.permissions) no("The extension has no permission '$it'") }
            run(c, m, args) { value, error -> if (!ext.closed) answer(value, error) }
        } catch (e: Refused) {
            answer(null, e.message)
        } catch (e: ExtStorage.Failure) {
            answer(null, e.message)
        } catch (e: ExtensionError) {
            answer(null, "Could not load the file")
        } catch (_: JsonError) {
            answer(null, "Bad arguments")
        } catch (_: JSONException) {
            answer(null, "Bad arguments")
        } catch (_: IndexOutOfBoundsException) {
            answer(null, "Bad arguments")
        } catch (_: IllegalArgumentException) {
            answer(null, "Bad arguments")
        }
    }

    private fun permission(m: String): String? = when (m.substringBefore('.')) { "storage" -> "storage"; "alarms" -> "alarms"; "scripting" -> "scripting"; "webNavigation" -> "webNavigation"; else -> null }

    private fun run(c: ExtContext, m: String, a: List<String>, done: (String?, String?) -> Unit) {
        fun text(i: Int): String? = JsonText.string(a.getOrNull(i))
        fun number(i: Int): Int? = a.getOrNull(i)?.toIntOrNull()
        fun decimal(i: Int): Double? = a.getOrNull(i)?.toDoubleOrNull()
        fun list(i: Int): List<String>? = a.getOrNull(i)?.takeIf { it != "null" }?.let(JsonText::elements)?.mapNotNull(JsonText::string)
        fun obj(i: Int): JSONObject = a.getOrNull(i)?.takeIf { it.startsWith("{") }?.let(::JSONObject) ?: JSONObject()
        fun ok(value: String? = null) = done(value, null)
        /** What a part of the extension has answered goes as a text: `undefined` is no JSON. */
        fun reply(value: String?, error: String?) = done(value?.let(JsonText::quote), error)

        when (m) {
            "listen" -> text(0)?.let { c.listens += it; if (c.kind == ExtContext.Kind.Background) ext.wakeFor += it }
            "bye" -> ext.router.remove(c)
            "ready" -> if (c.kind == ExtContext.Kind.Background) ext.backgroundReady()

            // ── messages ──
            "runtime.send" -> {
                val message = text(0) ?: "null"
                val sender = sender(c)
                ext.withBackground { ext.router.message(message, sender, ext.router.ofExtension(c), ::reply) }
            }
            "reply" -> number(0)?.let { ext.router.replied(c, it, text(1).orEmpty(), text(2)) }
            "tabs.send" -> ext.router.message(text(1) ?: "null", sender(c), ext.router.ofTab(number(0) ?: no("Bad tab"), number(2)), ::reply)
            "runtime.connect" -> {
                val port = text(0) ?: return
                val name = text(1).orEmpty()
                val sender = sender(c)
                ext.withBackground { ext.router.connect(c, port, name, sender, ext.router.ofExtension(c)) }
            }
            "tabs.connect" -> ext.router.connect(c, text(0) ?: return, text(1).orEmpty(), sender(c), ext.router.ofTab(number(2) ?: -1, number(3)))
            "port.accept" -> ext.router.accepted(c, text(0).orEmpty(), a.getOrNull(1) == "true")
            // Through the same door as the connection: it may still be waiting for the background.
            "port.post" -> ext.withBackground { ext.router.post(c, text(0).orEmpty(), text(1) ?: "null") }
            "port.close" -> ext.withBackground { ext.router.disconnect(c, text(0).orEmpty()) }
            "runtime.options" -> { Extensions.openPage(ext, ext.manifest.options ?: no("No options page")); ok() }
            "runtime.reload" -> Extensions.restart(ext)
            "incognito.allowed" -> ok("${ext.incognito}")
            "incognito.shown" -> ok("${Extensions.tabs(ext).any { it.active && it.incognito }}")

            // ── storage ──
            "storage.get", "storage.keys", "storage.bytes", "storage.set", "storage.remove", "storage.clear", "storage.access" -> {
                val area = text(0).orEmpty()
                if (c.isContent && (m == "storage.access" || area == "session" && !ext.storage.sessionForPages)) no("Access to storage is not allowed from this context.")
                val s = ext.storage
                fun changed(changes: Map<String, ExtStorage.Change>) { if (changes.isNotEmpty()) tellChanged(area, changes); ok() }
                when (m) {
                    "storage.get" -> {
                        val found = s.get(area, list(1))
                        val make = { JsonText.of(found.map { it.key to JsonText.quote(it.value) }) }
                        // Lists of an ad blocker, asked for by every new site.
                        if (found.values.sumOf { it.length } < 30_000) ok(make()) else Extensions.io.execute { make().let { text -> Extensions.main.post { ok(text) } } }
                    }
                    "storage.keys" -> ok(JsonText.list(s.all(area).keys))
                    "storage.bytes" -> ok("${s.bytes(area, list(1))}")
                    "storage.set" -> changed(s.set(area, JsonText.fields(a[1]).mapNotNull { (k, v) -> JsonText.string(v)?.also(JsonText::parse)?.let { k to it } }.toMap()))
                    "storage.remove" -> changed(s.remove(area, list(1).orEmpty()))
                    "storage.clear" -> changed(s.clear(area))
                    else -> { if (area == "session") s.sessionForPages = text(1) == "TRUSTED_AND_UNTRUSTED_CONTEXTS"; ok() }
                }
            }

            // ── rules for requests ──
            "dnr.lists" -> rules(done) { JsonText.list(it.enabledLists()) }
            "dnr.setLists" -> rules(done) { it.setLists(list(0).orEmpty(), list(1).orEmpty()); null }
            "dnr.off" -> rules(done) { it.offIn(text(0).orEmpty()).toString() }
            "dnr.setOff" -> rules(done) { it.setOff(text(0).orEmpty(), numbers(a.getOrNull(1)), numbers(a.getOrNull(2))); null }
            "dnr.own" -> rules(done) { it.own(a[0] == "true").joinToString(",", "[", "]") }
            "dnr.change" -> rules(done) { it.change(a[0] == "true", numbers(a.getOrNull(1)), a.getOrNull(2)?.takeIf { r -> r != "null" }?.let(JsonText::elements).orEmpty()); null }

            "webNavigation.frames" -> ok(ext.router.ofTab(number(0) ?: -1, null).joinToString(",", "[", "]") { it.navigation(it.url) })

            // ── tabs ──
            "tabs.query" -> ok(tabs(obj(0)))
            "tabs.get" -> ok(Extensions.tabs(ext).firstOrNull { it.number == number(0) }?.let { tabJson(it) } ?: no("No tab with id: ${a.getOrNull(0)}."))
            "tabs.getCurrent" -> ok()
            "tabs.create" -> {
                val o = obj(0)
                val url = o.optString("url")
                val own = if ("://" in url) url.takeIf { it.startsWith(ext.base) } else resolve(url, o.optString("page"))
                if (own != null) { Extensions.openPage(ext, own.removePrefix(ext.base)); ok("{\"id\":-1,\"index\":0,\"windowId\":1,\"active\":true}") }
                else if (isWebUrl(url)) { Extensions.openTab(ext, url, incognito(o)); ok(Extensions.tabs(ext).firstOrNull { it.active }?.let { tabJson(it) }) }
                else no("This address can't be opened")
            }
            "tabs.update" -> {
                val tab = tab(number(0))
                val url = obj(1).optString("url")
                if (url.isNotEmpty() && !isWebUrl(url)) no("This address can't be opened")
                if (url.isNotEmpty()) (Browser.pageOf(tab.id) ?: no("The tab is asleep")).load(url)
                else if (obj(1).optBoolean("active")) Extensions.onShowTab(tab.id)
                ok(tabJson(tab))
            }
            "tabs.remove" -> { a.getOrNull(0)?.let(JsonText::elements)?.forEach { n -> Extensions.onCloseTab(tab(n.toIntOrNull()).id) }; ok() }
            "tabs.reload" -> { Browser.pageOf(tab(number(0)).id)?.reload(); ok() }

            // ── the button ──
            "action.set" -> { ext.setButton(text(0).orEmpty(), number(1), text(2).orEmpty()); ok() }
            "action.get" -> ok(JsonText.quote(ext.button(text(0).orEmpty(), number(1)) ?: when (text(0)) { "title" -> ext.manifest.actionTitle; "popup" -> ext.manifest.popup.orEmpty(); else -> "" }))
            "action.open" -> { if (Extensions.onScreen) Extensions.press(ext.id, Browser.current?.incognito == true); ok() }
            "permissions.contains" -> obj(0).let { o ->
                fun items(name: String) = o.optJSONArray(name).let { x -> (0 until (x?.length() ?: 0)).map { x!!.optString(it) } }
                val hosts = ext.manifest.hosts.map { it.text }
                ok("${items("permissions").all { it in ext.manifest.permissions } && items("origins").all { it in hosts || "<all_urls>" in hosts || "*://*/*" in hosts }}")
            }

            // ── alarms ──
            "alarms.create" -> { ExtAlarm.create(text(0).orEmpty(), System.currentTimeMillis(), decimal(1), decimal(2), decimal(3)).let { ext.alarms += it.name to it }; ok() }
            "alarms.get" -> ok(ext.alarms[text(0).orEmpty()]?.let(::alarmJson))
            "alarms.all" -> ok(ext.alarms.values.joinToString(",", "[", "]", transform = ::alarmJson))
            "alarms.clear" -> { val had = text(0).orEmpty() in ext.alarms; if (had) ext.alarms -= text(0).orEmpty(); ok("$had") }
            "alarms.clearAll" -> { val had = ext.alarms.isNotEmpty(); if (had) ext.alarms = emptyMap(); ok("$had") }

            // ── scripting ──
            "scripting.run", "scripting.css" -> {
                val o = obj(0)
                val tab = tab(o.optInt("tab", -1))
                val frames = o.optJSONArray("frames")?.let { f -> (0 until f.length()).map { f.optInt(it) } }
                val page = Browser.pageOf(tab.id)?.extensions ?: no("The tab is asleep")
                // Frames of other sites need a permission of their own.
                fun allowed(f: ExtContext) = f.frame == 0 || ext.manifest.mayReach(f.address) || ext.activeTab == tab.number to tab.url && ExtManifest.originOf(f.address) == ExtManifest.originOf(tab.url)
                if (!ext.manifest.mayReach(tab.url) && ext.activeTab != tab.number to tab.url) no("Cannot access contents of the page. Extension manifest must request permission to access the respective host.")
                if (m == "scripting.run") page.execute(ext, frames, o.optBoolean("all"), main = a.getOrNull(1) == "true", files = list(2)?.map(::file), code = text(3), ::allowed, done)
                else {
                    val css = (list(2)?.joinToString("\n") { ext.text(file(it)) } ?: text(3).orEmpty()).let(ext::css)
                    for (f in ext.router.ofTab(tab.number, null)) if (allowed(f) && if (frames != null) f.frame in frames else f.frame == 0 || o.optBoolean("all"))
                        f.send(JsonText.of("t" to if (a.getOrNull(1) == "true") "\"css\"" else "\"uncss\"", "x" to JsonText.quote(css)))
                    ok()
                }
            }
            "scripting.register", "scripting.update" -> {
                val new = JSONArray(a[0]).let { x -> (0 until x.length()).mapNotNull(x::optJSONObject) }
                val old = ext.registered.associateBy { it.optString("id") }
                for (o in new) {
                    val id = o.optString("id")
                    if (id.isEmpty() || id.startsWith("_")) no("Script's ID is invalid")
                    if (m == "scripting.register" && id in old) no("Duplicate script ID '$id'")
                    if (m == "scripting.update" && id !in old) no("Nonexistent script ID '$id'")
                }
                val changed = new.associate { o -> o.optString("id") to (old[o.optString("id")]?.let { was -> JSONObject(was.toString()).also { for (k in o.keys()) it.put(k, o.get(k)) } } ?: o) }
                ext.register((old + changed).values.toList())
                Extensions.scriptsChanged(ext)
                ok()
            }
            "scripting.registered" -> list(0).let { ids -> ok(ext.registered.filter { ids == null || it.optString("id") in ids }.joinToString(",", "[", "]")) }
            "scripting.unregister" -> list(0).let { ids -> ext.register(if (ids == null) emptyList() else ext.registered.filter { it.optString("id") !in ids }); Extensions.scriptsChanged(ext); ok() }

            "fetch" -> fetch(obj(0), done)
            else -> no("Unknown call")
        }
    }

    /** What the extension wants itself: `incognito` of `windows.create`; null — as the user browses now. */
    private fun incognito(o: JSONObject): Boolean? {
        if (!o.has("incognito") || o.isNull("incognito")) return null
        if (o.optBoolean("incognito") && !ext.incognito) no("Incognito mode is disabled.")
        return o.optBoolean("incognito")
    }

    private fun numbers(array: String?): List<Int> = array?.takeIf { it != "null" }?.let(JsonText::elements)?.mapNotNull { JsonText.long(it)?.toInt() }.orEmpty()

    /** On a thread of its own: making rules ready may take seconds. */
    private fun rules(done: (String?, String?) -> Unit, action: (ExtRules) -> String?) {
        val rules = ext.rules ?: return done(null, "No rules")
        Extensions.rulesWork.execute {
            val (value, error) = try { action(rules) to null } catch (e: IOException) { null to "Internal error." } catch (e: IllegalArgumentException) { null to (e.message ?: "Bad rules") }
            Extensions.main.post { done(value, error) }
        }
    }

    private fun file(path: String) = ExtManifest.path(path)?.takeIf(ext.files::has) ?: no("Could not load file: '$path'.")

    /** A path of an own page: from the page that opens it, or from the root. */
    private fun resolve(url: String, page: String): String? =
        try { java.net.URI(if (page.startsWith(ext.base)) page else ext.base).resolve(url).toString().takeIf { it.startsWith(ext.base) } } catch (_: IllegalArgumentException) { null }

    private fun tellChanged(area: String, changes: Map<String, ExtStorage.Change>) {
        val json = JsonText.of("t" to "\"changed\"", "a" to JsonText.quote(area), "c" to JsonText.quote(ExtStorage.changesJson(changes)))
        for (c in ext.router.contexts.toList())
            if (("storage.onChanged" in c.listens || "storage.$area.onChanged" in c.listens) && (area != "session" || !c.isContent || ext.storage.sessionForPages)) c.send(json)
    }

    private fun fetch(o: JSONObject, done: (String?, String?) -> Unit) {
        // Always the profile's own: cookies of incognito are for its pages only, even for an extension allowed there.
        val cookies = WebProfiles.cookies(AppData.profile.id)
        val headers = o.optJSONArray("headers").let { h -> (0 until (h?.length() ?: 0)).mapNotNull { h!!.optJSONArray(it) }.map { it.optString(0) to it.optString(1) } }
        val body = if (o.isNull("body")) null else try { Base64.getDecoder().decode(o.optString("body")) } catch (_: IllegalArgumentException) { no("Bad body") }
        val r = ExtFetch.Request(o.optString("url"), o.optString("method", "GET"), headers, body, o.optBoolean("cookies"), o.optString("redirect"))
        Extensions.io.execute {
            val (value, error) = try { ExtFetch(ext.manifest, BrowserIdentity.userAgent, cookies::getCookie).run(r) to null } catch (e: IOException) { null to (e.message ?: "Network error") }
                catch (e: IllegalArgumentException) { null to "Bad request" } catch (e: SecurityException) { null to "Not allowed" }
            Extensions.main.post { done(value, error) }
        }
    }

    // ───────────────────────────── what the scripts see of tabs ─────────────────────────────

    private fun tab(number: Int?): Extensions.Tab = Extensions.tabs(ext).let { all -> if (number == null) all.firstOrNull { it.active } else all.firstOrNull { it.number == number } } ?: no("No tab with id: $number.")

    /** The address and the title are only for those who may see them. */
    fun tabJson(t: Extensions.Tab): String {
        val visible = "tabs" in ext.manifest.permissions || ext.manifest.mayReach(t.url) || ext.activeTab == t.number to t.url
        return JsonText.of(
            "id" to "${t.number}", "index" to "${t.index}", "windowId" to "1", "active" to "${t.active}", "highlighted" to "${t.active}", "pinned" to "false", "incognito" to "${t.incognito}",
            "discarded" to "${!t.live}", "audible" to "false", "groupId" to "-1", "status" to if (t.loading) "\"loading\"" else "\"complete\"",
            "url" to if (visible) JsonText.quote(t.url) else null, "title" to if (visible) JsonText.quote(t.title) else null,
        )
    }

    private fun tabs(q: JSONObject): String {
        val patterns = (if (q.optJSONArray("url") != null) q.getJSONArray("url").let { a -> (0 until a.length()).map(a::optString) } else listOfNotNull(q.optString("url").ifEmpty { null })).map(MatchPattern::parse)
        fun fits(name: String, value: Boolean) = !q.has(name) || q.optBoolean(name) == value
        return Extensions.tabs(ext).filter { t ->
            fits("active", t.active) && fits("highlighted", t.active) && fits("currentWindow", true) && fits("lastFocusedWindow", true) && fits("pinned", false) &&
                (q.optInt("windowId", 1) in setOf(1, -2)) && (q.optString("status").ifEmpty { null }?.let { it == if (t.loading) "loading" else "complete" } ?: true) &&
                (patterns.isEmpty() || patterns.any { it?.matches(t.url) == true })
        }.joinToString(",", "[", "]", transform = ::tabJson)
    }

    private fun sender(c: ExtContext): String = JsonText.of(
        "id" to JsonText.quote(ext.id), "url" to JsonText.quote(c.url), "origin" to JsonText.quote(ExtManifest.originOf(c.url) ?: "null"),
        "frameId" to if (c.isContent) "${c.frame}" else null, "tab" to if (c.isContent) Extensions.tabs(ext).firstOrNull { it.number == c.tab }?.let(::tabJson) else null,
    )

    private fun alarmJson(a: ExtAlarm) = JsonText.of("name" to JsonText.quote(a.name), "scheduledTime" to "${a.at}", "periodInMinutes" to a.periodMs?.let { "${it / 60_000.0}" })

    /** An alarm has gone off. */
    fun ring(a: ExtAlarm) = ext.event("alarms.onAlarm", "[${alarmJson(a)}]", wake = true)

    companion object {
        /** `hello`, `idle`, `ran` and `inject` — [PageExtensions]. */
        private val FOR_CONTENT = setOf(
            "listen", "bye", "incognito.allowed", "runtime.send", "reply", "runtime.connect", "port.accept", "port.post", "port.close",
            "storage.get", "storage.keys", "storage.bytes", "storage.set", "storage.remove", "storage.clear", "storage.access",
        )
    }
}

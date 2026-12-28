package com.lokal.browser.ext

import com.lokal.browser.data.stringOrNull
import com.lokal.browser.data.objects
import com.lokal.browser.data.strings
import com.lokal.browser.l10n.L
import com.lokal.browser.l10n.LanguageMatch
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** What the user is told when an extension can't be installed. */
class ExtensionError(message: String) : IOException(message)

enum class RunAt { Start, End, Idle }

/** Scripts and styles for pages: from the manifest, or registered by the extension itself ([id]). */
class ContentScripts(val id: String?, val rule: PageRule, val js: List<String>, val css: List<String>, val runAt: RunAt, val mainWorld: Boolean)

/**
 * A manifest as the browser needs it (PC ExtensionPackage.cs, `ReadInfo`). Optional permissions are given at once, as on the PC. Texts are
 * already in the language of the app, if the extension has it. Pure, tested in ExtManifestTest.
 */
class ExtManifest(private val json: JSONObject, language: String = L.language, read: (String) -> ByteArray?) {
    val version3 = json.optInt("manifest_version", 2) >= 3
    private val action: JSONObject? = json.optJSONObject("action") ?: json.optJSONObject("browser_action") ?: json.optJSONObject("page_action")

    /** Name (lower case) → its record in `messages.json`: English, then the extension's own language, then that of the app over them. */
    val messages: Map<String, JSONObject> = LinkedHashMap<String, JSONObject>().apply {
        for (lang in LanguageMatch.extensionFolders(json.stringOrNull("default_locale"), language)) {
            val text = read("_locales/$lang/messages.json") ?: continue
            val o = try { JSONObject(clean(text)) } catch (_: JSONException) { continue }
            for (key in o.keys()) o.optJSONObject(key)?.let { put(key.lowercase(), it) }
        }
    }

    val name: String = local("name").ifEmpty { L.t("extensions.unnamed") }
    val description: String = local("description")
    val version: String = json.optString("version", "0")
    val key: String? = json.stringOrNull("key")
    val hasAction = action != null
    val popup: String? = action?.stringOrNull("default_popup")?.let(::path)
    val actionTitle: String = action?.stringOrNull("default_title")?.let(::translate).orEmpty()
    val options: String? = (json.optJSONObject("options_ui")?.stringOrNull("page") ?: json.stringOrNull("options_page"))?.let(::path)

    val permissions: Set<String>
    /** Sites whose data the extension may get. */
    val hosts: List<MatchPattern>
    init {
        val all = listOf("permissions", "optional_permissions", "host_permissions", "optional_host_permissions").flatMap { json.optJSONArray(it).strings() }
        hosts = all.distinct().mapNotNull(MatchPattern::parse)
        permissions = all.filterTo(LinkedHashSet()) { "://" !in it && it != "<all_urls>" }
    }

    val content: List<ContentScripts> = json.optJSONArray("content_scripts").objects().mapNotNull { read(it, null) }

    /** The page with the background scripts of version 2, the scripts themselves, or the service worker. */
    val backgroundPage: String?
    val backgroundScripts: List<String>
    val backgroundModule: Boolean
    init {
        val b = json.optJSONObject("background")
        backgroundPage = b?.stringOrNull("page")?.let(::path)
        backgroundScripts = b?.stringOrNull("service_worker")?.let { listOfNotNull(path(it)) } ?: b?.optJSONArray("scripts").strings().mapNotNull(::path)
        backgroundModule = b?.optString("type") == "module"
    }
    /** The author may have forbidden it. `split` works like `spanning`: one background serves both the profile and incognito. */
    val mayIncognito = json.optString("incognito") != "not_allowed"
    val hasBackground = backgroundPage != null || backgroundScripts.isNotEmpty()

    val icon: String?
    init {
        val all = (json.optJSONObject("icons") ?: action?.optJSONObject("default_icon"))?.let { o -> o.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to o.optString(k) } }.toList() }.orEmpty()
        icon = (all.filter { it.first >= 96 }.minByOrNull { it.first } ?: all.maxByOrNull { it.first })?.second?.let(::path) ?: action?.stringOrNull("default_icon")?.let(::path)
    }

    /** Files that sites may load: file pattern → which sites; no sites — all of them (version 2). */
    private val accessible: List<Pair<List<Regex>, List<MatchPattern>?>> = json.optJSONArray("web_accessible_resources").let { a ->
        fun globs(items: List<String>) = items.map { Regex("^" + MatchPattern.wildcards(it.trimStart('/')) + "$") }
        if (version3) a.objects().map { globs(it.optJSONArray("resources").strings()) to it.optJSONArray("matches").strings().mapNotNull { p -> MatchPattern.parse(p.replace(Regex("(://[^/]*)/.*"), "$1/*")) } }
        else listOf(globs(a.strings()) to null)
    }

    /** [page] — the site that asks for the file. As in Chrome, only the site counts here, whatever the path in the pattern is. */
    fun isAccessible(file: String, page: String): Boolean {
        val site = originOf(page) ?: return false
        return accessible.any { (files, sites) -> files.any { it.matches(file) } && (sites == null || sites.any { it.matches("$site/") }) }
    }

    /** Lists of `declarativeNetRequest` rules: name → file; and those that are on from the beginning. */
    val ruleLists: Map<String, String>
    val ruleListsOn: Set<String>
    init {
        val all = json.optJSONObject("declarative_net_request")?.optJSONArray("rule_resources").objects().filter { RULES.any(permissions::contains) }
        ruleLists = all.mapNotNull { o -> path(o.optString("path"))?.let { o.optString("id") to it } }.toMap()
        ruleListsOn = all.filter { it.optBoolean("enabled") }.map { it.optString("id") }.filterTo(LinkedHashSet()) { it in ruleLists }
    }
    val hasRules: Boolean get() = RULES.any(permissions::contains)

    private val csp = json.optJSONObject("content_security_policy")
    /** Rules for the extension's own pages: only its own code, however the manifest puts it. */
    val policy: String = listOfNotNull("script-src 'self' 'wasm-unsafe-eval'; object-src 'self'".takeIf { version3 },
        csp?.stringOrNull("extension_pages") ?: json.stringOrNull("content_security_policy") ?: "script-src 'self'; object-src 'self'").joinToString(", ")
    val sandboxPolicy: String = csp?.stringOrNull("sandbox")?.takeIf { "allow-same-origin" !in it && it.trim().startsWith("sandbox") }
        ?: "sandbox allow-scripts allow-forms allow-popups allow-modals; script-src 'self' 'unsafe-inline' 'unsafe-eval'; child-src 'self'"
    val sandboxed: Set<String> = json.optJSONObject("sandbox")?.optJSONArray("pages").strings().mapNotNullTo(HashSet(), ::path)

    /** What `runtime.getManifest()` returns: with the texts put in. */
    fun toJson(): String = localized(json).toString()

    private fun localized(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().also { o -> for (k in value.keys()) o.put(k, localized(value.get(k))) }
        is org.json.JSONArray -> org.json.JSONArray().also { a -> for (i in 0 until value.length()) a.put(localized(value.get(i))) }
        is String -> if ("__MSG_" in value) translate(value) else value
        else -> value
    }

    private fun local(key: String) = translate(json.stringOrNull(key).orEmpty()).trim()
    fun translate(text: String) = MSG.replace(text) { m -> messages[m.groupValues[1].lowercase()]?.stringOrNull("message").orEmpty() }

    fun mayReach(url: String) = hosts.any { it.matches(url) }

    companion object {
        private val RULES = listOf("declarativeNetRequest", "declarativeNetRequestWithHostAccess")
        private val MSG = Regex("__MSG_([\\w@]+)__")

        fun parse(read: (String) -> ByteArray?): ExtManifest {
            val text = read("manifest.json") ?: throw ExtensionError(L.t("extensions.error.no_manifest"))
            val json = try { JSONObject(clean(text)) } catch (_: JSONException) { throw ExtensionError(L.t("extensions.error.bad_manifest")) }
            if (json.has("theme") || json.has("app")) throw ExtensionError(L.t("extensions.error.theme_or_app"))
            return ExtManifest(json, read = read)
        }

        /** Comments are allowed in Chrome's manifests; org.json reads them itself, but not the mark at the beginning. */
        private fun clean(bytes: ByteArray) = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")

        /** A path inside the package; null — it leads elsewhere. */
        fun path(address: String): String? = PackagePath.of(address.substringBefore('?').substringBefore('#'))

        /** A group of scripts from the manifest or from `scripting.registerContentScripts` ([id]). Null — nothing it could run on. */
        fun read(o: JSONObject, id: String?): ContentScripts? {
            fun strings(vararg names: String) = names.flatMap { o.optJSONArray(it).strings() }
            val matches = strings("matches").mapNotNull(MatchPattern::parse)
            if (matches.isEmpty()) return null
            return ContentScripts(
                id,
                PageRule(
                    matches, strings("exclude_matches", "excludeMatches").mapNotNull(MatchPattern::parse), strings("include_globs"), strings("exclude_globs"),
                    o.optBoolean("all_frames") || o.optBoolean("allFrames"),
                    listOf("match_about_blank", "matchAboutBlank", "match_origin_as_fallback", "matchOriginAsFallback").any(o::optBoolean),
                ),
                strings("js").mapNotNull(::path), strings("css").mapNotNull(::path),
                when (o.optString("run_at").ifEmpty { o.optString("runAt") }) { "document_start" -> RunAt.Start; "document_end" -> RunAt.End; else -> RunAt.Idle },
                o.optString("world") == "MAIN",
            )
        }

        /** Only the name of the site, without the port. */
        fun hostOf(url: String): String? = HOST.find(url)?.groupValues?.get(1)?.lowercase()
        private val HOST = Regex("^https?://(?:[^/?#@]*@)?(\\[[^\\]/?#]*]|[^/:?#@]+)", RegexOption.IGNORE_CASE)

        /** `https://site:port`; null — not a site. */
        fun originOf(url: String): String? = Regex("^https?://[^/?#@]+", RegexOption.IGNORE_CASE).find(url)?.value?.lowercase()
    }
}

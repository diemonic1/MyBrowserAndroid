package com.lokal.browser.ext

import com.lokal.browser.data.strings
import com.lokal.browser.sync.JsonText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * `declarativeNetRequest` of one running extension: which of its lists are on, rules it has added itself, the ready indexes. Changes come from one
 * thread at a time ([Extensions.rulesWork]), requests are decided on the engine's threads. Pure, tested in ExtRulesTest.
 */
class ExtRules(
    private val manifest: ExtManifest, private val open: (String) -> java.io.InputStream?, /** Indexes of the lists of this very package. */ private val folder: File,
    saved: JSONObject = JSONObject(), private val save: (JSONObject) -> Unit = {},
) {
    /** What the engine's threads see: always as a whole. */
    private class Ready(val lists: List<Pair<RuleIndex, Set<Int>?>>)
    @Volatile private var ready = Ready(emptyList())

    private var enabled: Set<String>
    private val off: MutableMap<String, Set<Int>> = HashMap()
    private val dynamic = LinkedHashMap<Int, String>()
    private val session = LinkedHashMap<Int, String>()
    private var dynamicIndex: RuleIndex? = null
    private var sessionIndex: RuleIndex? = null
    private val static = HashMap<String, RuleIndex>()

    init {
        // As in Chrome: a new version starts with its own lists, rules added by the extension stay.
        val same = saved.optString("Version") == manifest.version
        enabled = if (same && saved.has("Enabled")) saved.optJSONArray("Enabled").strings().filterTo(LinkedHashSet()) { it in manifest.ruleLists } else manifest.ruleListsOn
        if (same) saved.optJSONObject("Off")?.let { o -> for (k in o.keys()) off[k] = o.optJSONArray(k).let { a -> (0 until (a?.length() ?: 0)).mapTo(HashSet()) { a!!.optInt(it) } } }
        saved.optJSONArray("Dynamic").strings().forEach { r -> idOf(r)?.let { dynamic[it] = r } }
    }

    private fun idOf(rule: String): Int? = JsonText.long(JsonText.fields(rule)["id"])?.toInt()

    /** Makes the lists ready: takes seconds the first time, then a moment. Not on the main thread. */
    @Synchronized
    fun prepare() {
        dynamicIndex = dynamic.values.takeIf { it.isNotEmpty() }?.let(RuleIndex::of)
        for (id in enabled) load(id)
        publish()
    }

    private fun fileOf(id: String) = File(folder, ExtensionId.text(java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray())) + ".rules")

    private fun load(id: String) {
        if (id in static) return
        val file = fileOf(id)
        static[id] = try { RuleIndex.open(file) } catch (_: IOException) {
            val path = manifest.ruleLists[id] ?: return
            (open(path) ?: return).use { RuleIndex.build(it, file) }
            RuleIndex.open(file)
        }
    }

    private fun publish() {
        static.keys.retainAll(enabled)
        ready = Ready(static.map { it.value to off[it.key]?.takeIf(Set<Int>::isNotEmpty) } + listOfNotNull(dynamicIndex, sessionIndex).map { it to null })
    }

    private fun save() = save(JSONObject().put("Version", manifest.version).put("Enabled", JSONArray(enabled.toList())).put("Dynamic", JSONArray(dynamic.values.toList()))
        .put("Off", JSONObject().also { o -> for ((k, v) in off) if (v.isNotEmpty()) o.put(k, JSONArray(v.toList())) }))

    /** No list has to be built: it takes a moment. */
    val isBuilt: Boolean @Synchronized get() = enabled.all { fileOf(it).isFile }
    val isEmpty: Boolean get() = ready.lists.isEmpty()
    val count: Int get() = ready.lists.sumOf { it.first.size }

    // ───────────────────────────── what the extension asks for ─────────────────────────────

    @Synchronized fun enabledLists(): Set<String> = enabled

    @Synchronized
    fun setLists(on: List<String>, offNow: List<String>) {
        for (id in on + offNow) if (id !in manifest.ruleLists) throw IllegalArgumentException("Invalid ruleset id: $id.")
        val new = enabled - offNow.toSet() + on
        if (new.size > MAX_LISTS) throw IllegalArgumentException("The number of enabled static rulesets exceeds the enabled ruleset count limit.")
        for (id in new) load(id)
        enabled = new
        publish()
        save()
    }

    @Synchronized fun offIn(list: String): Set<Int> = off[list].orEmpty()

    @Synchronized
    fun setOff(list: String, disable: List<Int>, enable: List<Int>) {
        if (list !in manifest.ruleLists) throw IllegalArgumentException("Invalid ruleset id: $list.")
        off[list] = off[list].orEmpty() - enable.toSet() + disable
        publish()
        save()
    }

    @Synchronized fun own(session: Boolean): List<String> = (if (session) this.session else dynamic).values.toList()

    @Synchronized
    fun change(session: Boolean, remove: List<Int>, add: List<String>) {
        val rules = if (session) this.session else dynamic
        val new = LinkedHashMap(rules)
        remove.forEach(new::remove)
        for (r in add) {
            val id = idOf(r) ?: throw IllegalArgumentException("Rule has no id.")
            if (new.put(id, r) != null) throw IllegalArgumentException("Rule with id $id does not have a unique ID.")
        }
        if (new.size > MAX_OWN) throw IllegalArgumentException("Dynamic rule count exceeded.")
        val index = new.values.takeIf { it.isNotEmpty() }?.let(RuleIndex::of)
        rules.clear()
        rules.putAll(new)
        if (session) sessionIndex = index else dynamicIndex = index
        publish()
        if (!session) save()
    }

    // ───────────────────────────── requests ─────────────────────────────

    /** The rule for the request, or null. [frames] — pages the request comes from: the tab's one and the frame's own. */
    fun decide(r: NetRequest, frames: List<NetRequest>): RuleMatch? {
        val lists = ready.lists
        if (lists.isEmpty()) return null
        val best = RuleMatch()
        // A page that is let through whole: its rule stands against those for the request.
        for (f in frames) for ((index, off) in lists) index.find(f, best, onlyFrames = true, off)
        for ((index, off) in lists) index.find(r, best, off = off)
        return best.takeIf { it.action != null }
    }

    companion object {
        const val MAX_LISTS = 100
        const val MAX_OWN = 60_000
    }
}

/** What to do with a request, after all the extensions: any of them can stop it. */
object Verdict {
    /** Null — let it go. */
    fun of(found: List<Pair<RunningExtension, RuleMatch>>): Pair<RunningExtension, RuleMatch>? =
        found.firstOrNull { it.second.action == RuleAction.Block } ?: found.lastOrNull { it.second.action == RuleAction.Redirect }
}

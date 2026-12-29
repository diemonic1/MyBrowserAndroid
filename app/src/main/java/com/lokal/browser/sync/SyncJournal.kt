package com.lokal.browser.sync

import com.lokal.browser.data.objects
import com.lokal.browser.data.stringOrNull
import com.lokal.browser.l10n.L
import org.json.JSONArray
import org.json.JSONObject

/** What is counted in the journal of the sync. */
enum class SyncKind {
    Bookmarks, HomeButtons, Settings, Profiles, Extensions, Sites, Icons, StartPage, History, Tabs, Requests, Other;

    val title: String get() = when (this) {
        Bookmarks -> L.t("sync.kind.bookmarks")
        HomeButtons -> L.t("sync.kind.home_buttons")
        Settings -> L.t("sync.kind.settings")
        Profiles -> L.t("sync.kind.profiles")
        Extensions -> L.t("sync.kind.extensions")
        Sites -> L.t("sync.kind.apps")
        Icons -> L.t("sync.kind.icons")
        StartPage -> L.t("sync.kind.start_page")
        History -> L.t("sync.kind.history")
        Tabs -> L.t("sync.kind.tabs")
        Requests -> L.t("sync.kind.close_requests")
        Other -> L.t("sync.kind.other")
    }

    companion object {
        /** Kinds of changed records. A bookmark brings the order of its folder along: that isn't one more change. */
        fun count(keys: Collection<String>): Map<SyncKind, Int> {
            val (orders, items) = keys.partition { it.startsWith("bmo/") || it == "sites" || it == PhoneRecords.BUTTONS }
            val found = sortedMapOf<SyncKind, Int>()
            for (key in items) found.merge(of(key), 1, Int::plus)
            for ((kind, n) in orders.groupingBy(::of).eachCount()) found.putIfAbsent(kind, n)
            return found
        }

        private fun of(key: String): SyncKind = when (key.substringBefore('/')) {
            "bm", "bmo" -> Bookmarks
            "hb", PhoneRecords.BUTTONS -> HomeButtons
            "ui" -> Settings
            "profile", "pname", "pcrypto", "pcolor", "avatar" -> Profiles
            "ext", "exh", "pins" -> Extensions
            "site", "sites" -> Sites
            "h" -> History
            "f" -> if (key.startsWith("f/tablo/")) StartPage else Icons
            else -> Other
        }
    }
}

/** What one pass has done; only numbers, neither names nor addresses. [got] — by the names of devices. */
data class SyncReport(
    val sent: Map<SyncKind, Int> = emptyMap(), val got: Map<String, Map<SyncKind, Int>> = emptyMap(),
    /** Tabs closed here because another device asked. */
    val closed: Int = 0, val error: String? = null,
) {
    val isEmpty: Boolean get() = sent.isEmpty() && got.isEmpty() && closed == 0 && error == null

    fun lines(): List<String> = buildList {
        fun counts(kinds: Map<SyncKind, Int>) = kinds.entries.joinToString(", ") { "${it.key.title} — ${it.value}" }
        if (sent.isNotEmpty()) add(L.t("sync.journal.sent", "items" to counts(sent)))
        for ((device, kinds) in got) add(L.t("sync.journal.received", "device" to device, "items" to counts(kinds)))
        if (closed > 0) add(L.t("sync.journal.tabs_closed", "count" to closed))
        error?.let { add(L.t("sync.journal.error", "error" to it)) }
    }
}

data class JournalEntry(val at: Long, val report: SyncReport)

/** The last passes that have changed something, newest first (`data/sync/journal.json`). Pure, tested in SyncJournalTest. */
object SyncJournal {
    const val FILE = "journal.json"
    const val MAX = 50

    fun add(all: List<JournalEntry>, entry: JournalEntry): List<JournalEntry> = if (entry.report.isEmpty) all else (listOf(entry) + all).take(MAX)

    fun toJson(all: List<JournalEntry>): JSONObject {
        fun counts(kinds: Map<SyncKind, Int>) = JSONObject().also { o -> for ((k, n) in kinds) o.put(k.name, n) }
        return JSONObject().put("Items", JSONArray(all.map { (at, r) ->
            JSONObject().put("At", at).put("Sent", counts(r.sent)).put("Got", JSONObject().also { o -> for ((d, k) in r.got) o.put(d, counts(k)) }).put("Closed", r.closed).putOpt("Error", r.error)
        }))
    }

    fun fromJson(o: JSONObject): List<JournalEntry> {
        fun keys(x: JSONObject?) = x?.keys()?.asSequence()?.toList().orEmpty()
        fun counts(x: JSONObject?) = keys(x).mapNotNull { k -> SyncKind.entries.firstOrNull { it.name == k }?.let { it to x!!.optInt(k) } }.toMap(sortedMapOf<SyncKind, Int>())
        return o.optJSONArray("Items").objects().map { e ->
            val got = e.optJSONObject("Got")
            JournalEntry(e.optLong("At"), SyncReport(counts(e.optJSONObject("Sent")), keys(got).associateWith { counts(got!!.optJSONObject(it)) }, e.optInt("Closed"), e.stringOrNull("Error")))
        }
    }
}

package com.lokal.browser.sync

import com.lokal.browser.data.objects
import com.lokal.browser.data.stringOrNull
import com.lokal.browser.web.isWebUrl
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** An open tab as devices tell each other about it. [id] — null from an old version: such a tab can't be closed from here. */
data class SharedTab(val id: String?, val url: String, val title: String)

/** Tabs of another device as last read; [version] — of its file. */
data class DeviceTabs(val name: String, val version: String, val tabs: List<SharedTab>)

/** To close a tab on another device, if it is still at the same address. [at] — ms UTC. */
data class CloseRequest(val id: String, val url: String, val at: Long) {
    fun isFor(t: SharedTab) = id == t.id && url == t.url
}

/**
 * Tabs of the other devices in one profile and what they are asked to close (SYNC.md, 5.4; the files `t-…` and `q-…`). Kept with the
 * profile's files, so that the tabs are seen at once and without a network, and those of a profile with a password stay closed.
 * Pure, tested in OtherTabsTest.
 */
data class OtherTabs(
    /** By the ids of devices. */
    val devices: Map<String, DeviceTabs> = emptyMap(),
    val requests: Map<String, List<CloseRequest>> = emptyMap(),
    /** Device → the version of its requests already done here. */
    val answered: Map<String, String> = emptyMap(),
) {
    /** Devices that have tabs, without those already asked to be closed. */
    fun shown(): Map<String, DeviceTabs> = devices.mapValues { (id, d) ->
        val asked = requests[id].orEmpty()
        if (asked.isEmpty()) d else d.copy(tabs = d.tabs.filter { t -> asked.none { r -> r.isFor(t) } })
    }.filterValues { it.tabs.isNotEmpty() }

    fun ask(device: String, tab: SharedTab, now: Long): OtherTabs {
        val id = tab.id ?: return this
        val old = requests[device].orEmpty().filterNot { it.isFor(tab) }
        return copy(requests = requests + (device to old + CloseRequest(id, tab.url, now)))
    }

    /**
     * After a pass: [fresh] — devices whose files are known now, [silent] — those that haven't been read this time. A request is over
     * when the tab is gone or has moved on, when the device is gone, or after a month.
     */
    fun received(fresh: Map<String, DeviceTabs>, silent: Set<String>, answered: Map<String, String>, now: Long): OtherTabs {
        val devices = devices.filterKeys { it in silent } + fresh
        val left = requests.mapValues { (id, list) ->
            if (id in silent) list
            else list.filter { r -> now - r.at < KEEP_MS && devices[id]?.tabs.orEmpty().any { r.isFor(it) } }
        }.filterValues { it.isNotEmpty() }
        return OtherTabs(devices, left, answered)
    }

    /** The file `q-…`. */
    fun requestsText(): String = JsonText.of(requests.map { (id, list) ->
        id to list.joinToString(",", "[", "]") { JsonText.of("Id" to JsonText.quote(it.id), "Url" to JsonText.quote(it.url), "At" to "${it.at}") }
    })

    fun toJson(): JSONObject = JSONObject()
        .put("Devices", JSONObject().also { o -> for ((id, d) in devices) o.put(id, JSONObject().put("Name", d.name).put("File", d.version).put("Tabs", JSONArray(tabsText(d.tabs)))) })
        .put("Requests", JSONObject(requestsText()))
        .put("Answered", JSONObject(answered))

    companion object {
        const val FILE = "other-tabs.json"
        private val KEEP_MS = TimeUnit.DAYS.toMillis(30)
        private val ID = Regex("[A-Za-z0-9_-]{1,64}")

        /** The file `t-…`: only sites. */
        fun tabsText(tabs: List<SharedTab>): String = tabs.filter { isWebUrl(it.url) }.joinToString(",", "[", "]") {
            JsonText.of("Id" to it.id?.takeIf(ID::matches)?.let(JsonText::quote), "Url" to JsonText.quote(it.url), "Title" to JsonText.quote(it.title))
        }

        /** What another device has written; what isn't a tab of a site is left out. */
        fun readTabs(text: String): List<SharedTab> = orNull { JsonText.elements(text) }.orEmpty().mapNotNull { element ->
            orNull {
                val f = JsonText.fields(element)
                JsonText.string(f["Url"])?.takeIf(::isWebUrl)?.let { SharedTab(orNull { JsonText.string(f["Id"]) }?.takeIf(ID::matches), it, orNull { JsonText.string(f["Title"]) }.orEmpty()) }
            }
        }

        /** What another device asks this one to close. */
        fun readRequests(text: String, device: String): List<CloseRequest> = orNull { JsonText.fields(text)[device]?.let(JsonText::elements) }.orEmpty().mapNotNull { element ->
            orNull {
                val f = JsonText.fields(element)
                val id = JsonText.string(f["Id"])
                val url = JsonText.string(f["Url"])
                if (id == null || url == null) null else CloseRequest(id, url, JsonText.long(f["At"]) ?: 0)
            }
        }

        private fun <T> orNull(read: () -> T?): T? = try { read() } catch (_: JsonError) { null }

        fun fromJson(o: JSONObject): OtherTabs {
            fun <T> each(name: String, read: (JSONObject, String) -> T?): Map<String, T> =
                o.optJSONObject(name)?.let { all -> all.keys().asSequence().toList().mapNotNull { k -> read(all, k)?.let { k to it } }.toMap() }.orEmpty()
            return OtherTabs(
                each("Devices") { all, id -> all.optJSONObject(id)?.let { DeviceTabs(it.optString("Name"), it.optString("File"), readTabs(it.optJSONArray("Tabs")?.toString() ?: "[]")) } },
                each("Requests") { all, id -> all.optJSONArray(id).objects().map { CloseRequest(it.optString("Id"), it.optString("Url"), it.optLong("At")) }.ifEmpty { null } },
                each("Answered") { all, id -> all.stringOrNull(id) },
            )
        }
    }
}

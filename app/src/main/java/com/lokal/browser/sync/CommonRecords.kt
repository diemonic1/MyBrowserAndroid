package com.lokal.browser.sync

import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.Settings
import org.json.JSONException
import org.json.JSONObject

/**
 * Settings and profiles ↔ records of the common section (SYNC.md, 5.1; PC SyncHub.cs, `ApplyProfiles` and `ApplySettings`). Only settings
 * that mean here the same as on the PC; the rest pass through the phone untouched. Pure, tested in CommonRecordsTest.
 */
object CommonRecords {
    /** Values are JSON; [write] gives null for a value this version doesn't know. */
    private class Setting(val read: (Settings) -> String, val write: (Settings, String) -> Settings?)

    private fun engine(read: (Settings) -> SearchEngine, write: (Settings, SearchEngine) -> Settings) =
        Setting({ JsonText.quote(read(it).name) }) { s, v -> SearchEngine.entries.firstOrNull { it.name == JsonText.string(v) }?.let { write(s, it) } }

    private val SETTINGS = mapOf(
        "ui/SearchEngine" to engine({ it.searchEngine }) { s, v -> s.copy(searchEngine = v) },
        "ui/ImageSearchEngine" to engine({ it.imageSearchEngine }) { s, v -> s.copy(imageSearchEngine = v) },
        "ui/SuggestBookmarks" to Setting({ it.suggestBookmarks.toString() }) { s, v -> v.trim().toBooleanStrictOrNull()?.let { s.copy(suggestBookmarks = it) } },
    )

    /** Records of all sections this phone shows and applies. */
    fun supports(key: String): Boolean = key in SETTINGS || KNOWN.any(key::startsWith)
    /** All that belongs to a profile. Deleted with it, and comes back with it if the user keeps it here (`SyncHub.answer`). */
    val OF_PROFILE = listOf("profile/", "pcrypto/", "pcolor/", "avatar/")
    private val KNOWN = OF_PROFILE + listOf("bm/", "bmo/", "h/", "ext/", "f/tab-icons/", "f/bookmark-icons/")

    fun capture(settings: Settings, profiles: Profiles): Map<String, String> = LinkedHashMap<String, String>().apply {
        for ((key, s) in SETTINGS) put(key, s.read(settings))
        for (p in profiles.items) {
            put("profile/${p.id}", p.toSync().toString())
            p.crypto?.let { put("pcrypto/${p.id}", it.toJson().toString()) }
            // The counted one is never written: only what the user has chosen.
            p.color?.let { put("pcolor/${p.id}", JsonText.quote(it)) }
        }
    }

    /** Null — deleted: the setting is back to its first value. A value this version doesn't know changes nothing. */
    fun apply(settings: Settings, changes: Map<String, String?>): Settings {
        var new = settings
        for ((key, value) in changes) {
            val s = SETTINGS[key] ?: continue
            new = s.write(new, value ?: s.read(Settings())) ?: continue
        }
        return new
    }

    /**
     * New profiles and changes of old ones. Isn't done here on purpose: a profile deleted elsewhere (the user is asked), and a password with
     * other keys (the data have to be encrypted first — the user does it with "Задать пароль").
     */
    fun apply(profiles: Profiles, changes: Map<String, String?>): Profiles {
        var items = profiles.items
        val created = HashSet<String>()
        for ((key, value) in changes) {
            val id = key.removePrefix("profile/")
            if (id == key || value == null || !ProfileInfo.isValidId(id) || waits(profiles, key)) continue
            val o = parsed(value) ?: continue
            val old = items.firstOrNull { it.id == id }
            if (old == null) { created += id; items = items + ProfileInfo(id, o.optString("n"), o.optBoolean("b"), o.optString("c")) }
            else items = items.map { if (it === old) it.copy(name = o.optString("n"), notifyInBackground = o.optBoolean("b"), createdUtc = o.optString("c").ifEmpty { it.createdUtc }) else it }
        }
        for ((key, value) in changes) {
            val id = key.removePrefix("pcrypto/")
            if (id == key || value == null || id == ProfileInfo.DEFAULT_ID) continue
            val crypto = parsed(value)?.let(ProfileCrypto::fromJson)?.takeIf { it.publicKey.isNotEmpty() } ?: continue
            items = items.map { if (it.id == id && (id in created || it.crypto?.publicKey == crypto.publicKey)) it.copy(crypto = crypto) else it }
        }
        return profiles.copy(items = items)
    }

    /**
     * Chosen colours, after [apply]: a new profile comes together with its own. Not a colour — nothing changes. [shared] — as in [keeps].
     */
    fun applyColors(profiles: Profiles, changes: Map<String, String?>, shared: (key: String) -> String?): Profiles {
        var new = profiles
        for ((key, value) in changes) {
            val id = key.removePrefix("pcolor/")
            if (id == key || keeps(key, value, shared) || (value != null && color(value) == null)) continue
            new = new.change(id) { it.copy(color = value?.let(::color)) }
        }
        return new
    }

    /**
     * The record is deleted together with its whole profile, which lives here until the user decides: what is here stays, and the state of
     * the sync remembers it for "Оставить" ([SyncEngine.restore]). [shared] — what the cloud says of another record.
     */
    fun keeps(key: String, value: String?, shared: (key: String) -> String?): Boolean =
        value == null && OF_PROFILE.any(key::startsWith) && shared("profile/" + key.substringAfter('/')) == null

    /** The value of `pcolor/<id>`; null — not a colour. */
    fun color(value: String): String? = ProfileColor.normal(JsonText.string(value))

    /** After [apply] and [applyColors]: nothing more is to be done with this change. False — it will be offered again. */
    fun isDone(profiles: Profiles, key: String, value: String?): Boolean {
        if (waits(profiles, key)) return false
        val id = key.removePrefix("pcolor/")
        // A colour whose profile hasn't come yet.
        return id == key || value == null || color(value) == null || !ProfileInfo.isValidId(id) || profiles.of(id) != null
    }

    /** The profile was deleted here and its cookies go only at the next start of the app: until then it can't come back. */
    fun waits(profiles: Profiles, key: String): Boolean {
        val id = key.substringAfter('/')
        return OF_PROFILE.any(key::startsWith) && id in profiles.deleted && profiles.of(id) == null
    }

    private fun parsed(value: String): JSONObject? = try { JSONObject(value) } catch (_: JSONException) { null }
}

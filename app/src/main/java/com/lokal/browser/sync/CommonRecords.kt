package com.lokal.browser.sync

import com.lokal.browser.data.City
import com.lokal.browser.data.MainName
import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.Settings
import com.lokal.browser.data.WeatherSite
import org.json.JSONException
import org.json.JSONObject

/**
 * Settings and profiles ↔ records of the common section (SYNC.md, 5.1; PC SyncHub.cs, `ApplyProfiles` and `ApplySettings`). Only settings
 * that mean here the same as on the PC, and the weather of the phones, which the PC keeps and passes on; the rest pass through the phone
 * untouched. Pure, tested in SyncAppTest and WeatherSyncTest.
 */
object CommonRecords {
    /**
     * Values are JSON. [read] gives null where nothing is chosen: then there is no record. [write] gives null for a value this version doesn't
     * know; it gets null itself only if that is what [read] says of the first settings.
     */
    private class Setting(val read: (Settings) -> String?, val write: (Settings, String?) -> Settings?)

    private fun engine(read: (Settings) -> SearchEngine, write: (Settings, SearchEngine) -> Settings) =
        Setting({ JsonText.quote(read(it).name) }) { s, v -> SearchEngine.entries.firstOrNull { it.name == JsonText.string(v) }?.let { write(s, it) } }

    private fun flag(read: (Settings) -> Boolean, write: (Settings, Boolean) -> Settings) =
        Setting({ read(it).toString() }) { s, v -> v?.trim()?.toBooleanStrictOrNull()?.let { write(s, it) } }

    /** The weather of the main screen; the PC has no such settings, and the weather of its start page is another thing (`f/tablo/`). */
    private val WEATHER = mapOf(
        "ui/WeatherOn" to flag({ it.weatherOn }) { s, v -> s.copy(weatherOn = v) },
        "ui/WeatherCity" to Setting({ it.weatherCity?.toJson()?.toString() }) { s, v ->
            if (v == null) s.copy(weatherCity = null) else parsed(v)?.let(City::fromJson)?.takeIf { it.name.isNotBlank() }?.let { s.copy(weatherCity = it) }
        },
        "ui/WeatherFahrenheit" to flag({ it.weatherFahrenheit }) { s, v -> s.copy(weatherFahrenheit = v) },
        "ui/WeatherColored" to flag({ it.weatherColored }) { s, v -> s.copy(weatherColored = v) },
        "ui/WeatherSize" to Setting({ it.weatherSize.toString() }) { s, v -> Settings.WEATHER_SIZES.firstOrNull { JsonText.same(v, "$it") }?.let { s.copy(weatherSize = it) } },
        "ui/WeatherSite" to Setting({ JsonText.quote(it.weatherSite.name) }) { s, v -> WeatherSite.entries.firstOrNull { it.name == JsonText.string(v) }?.let { s.copy(weatherSite = it) } },
        "ui/WeatherSiteUrl" to Setting({ JsonText.quote(it.weatherSiteUrl) }) { s, v -> JsonText.string(v)?.let { s.copy(weatherSiteUrl = it) } },
    )
    /** How the weather looks where nobody has set it up ([Settings.first]). */
    private val UNTOUCHED_WEATHER = listOf(Settings(), Settings.first("en")).map { s -> WEATHER.mapValues { it.value.read(s) } }

    private val SETTINGS = mapOf(
        "ui/SearchEngine" to engine({ it.searchEngine }) { s, v -> s.copy(searchEngine = v) },
        "ui/ImageSearchEngine" to engine({ it.imageSearchEngine }) { s, v -> s.copy(imageSearchEngine = v) },
        "ui/SuggestBookmarks" to flag({ it.suggestBookmarks }) { s, v -> s.copy(suggestBookmarks = v) },
    ) + WEATHER

    /** Weather nobody has set up on this phone: it isn't sent until something in it is changed, or it would pass for a choice on the other phones. */
    fun isUntouchedWeather(key: String, local: Map<String, String>): Boolean = key in WEATHER && UNTOUCHED_WEATHER.any { was -> WEATHER.keys.all { local[it] == was[it] } }

    /**
     * Before the diff. The weather of this phone meets the shared one for the first time (the first sync, or the first one after the update):
     * what is in the cloud is put in line to be applied, as if an older version had received it, so the diff takes nothing here for an edit.
     * Returns the keys received, by documents.
     */
    fun awaitWeather(state: SyncState, documents: List<Map<String, SyncItem>>, now: Long): List<List<String>> {
        if (WEATHER.keys.any(state.items::containsKey)) return emptyList()
        return documents.map { items -> state.merge(items.filterKeys(WEATHER::containsKey), now) }
    }

    /** Records of all sections this phone shows and applies. */
    fun supports(key: String): Boolean = key in SETTINGS || key == TYPED_NAME || key == PhoneRecords.BUTTONS || KNOWN.any(key::startsWith)
    /** Only the main profile has it, and that one is never deleted: it isn't among [OF_PROFILE]. */
    const val TYPED_NAME = "pname/${ProfileInfo.DEFAULT_ID}"
    private const val MAIN = "profile/${ProfileInfo.DEFAULT_ID}"
    /** All that belongs to a profile. Deleted with it, and comes back with it if the user keeps it here ([restore]). */
    val OF_PROFILE = listOf("profile/", "pcrypto/", "pcolor/", "avatar/")
    private val KNOWN = OF_PROFILE + listOf("bm/", "bmo/", PhoneRecords.BUTTON, "h/", "ext/", "f/tab-icons/", "f/bookmark-icons/")

    fun capture(settings: Settings, profiles: Profiles): Map<String, String> = LinkedHashMap<String, String>().apply {
        for ((key, s) in SETTINGS) s.read(settings)?.let { put(key, it) }
        for (p in profiles.items) {
            put("profile/${p.id}", p.toSync().toString())
            p.crypto?.let { put("pcrypto/${p.id}", it.toJson().toString()) }
            // The counted one is never written: only what the user has chosen.
            p.color?.let { put("pcolor/${p.id}", JsonText.quote(it)) }
            if (p.isDefault) p.typedName?.let { put(TYPED_NAME, JsonText.quote(it)) }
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
     * other keys (the data have to be encrypted first — the user does it with "Set password").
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
            else items = items.map { if (it === old) it.copy(storedName = o.optString("n"), notifyInBackground = o.optBoolean("b"), createdUtc = o.optString("c").ifEmpty { it.createdUtc }) else it }
        }
        for ((key, value) in changes) {
            val id = key.removePrefix("pcrypto/")
            if (id == key || value == null || id == ProfileInfo.DEFAULT_ID) continue
            val crypto = parsed(value)?.let(ProfileCrypto::fromJson)?.takeIf { it.publicKey.isNotEmpty() } ?: continue
            items = items.map { if (it.id == id && (id in created || it.crypto?.publicKey == crypto.publicKey)) it.copy(crypto = crypto) else it }
        }
        if (TYPED_NAME in changes) changes[TYPED_NAME].let { value ->
            val typed = JsonText.string(value)
            if (value == null || typed != null) items = items.map { if (it.isDefault) it.copy(typedName = typed) else it }
        }
        return profiles.copy(items = items)
    }

    // ───────────────────────────── the name of the main profile (data/MainName; PC Core/MainName.cs) ─────────────────────────────

    private fun nameOf(profile: String?): String? = profile?.let(PhoneRecords::fieldsOrNull)?.let { JsonText.string(it["n"]) }

    /** This record is the main profile with a name nobody has typed: coming to the shared data for the first time, it is older than any typed one. */
    fun isUntouchedMain(key: String, local: Map<String, String>): Boolean =
        key == MAIN && nameOf(local[MAIN])?.let { MainName.isUntouched(it, JsonText.string(local[TYPED_NAME])) } == true

    /**
     * A default word typed again while its mark is already there: the mark is written once more, together with the name. Otherwise the mark of
     * another device, where another word was typed offline, would be the newer one and the name the older — and it would count as untouched.
     * Before the merge. Returns the keys of the records changed.
     */
    fun retypeName(state: SyncState, edits: List<ProfileEdit>, device: String): List<String> {
        val edit = edits.firstOrNull { it.key == MAIN && it.changed("n") } ?: return emptyList()
        val name = JsonText.string(edit.mine["n"])?.takeIf { it in MainName.WORDS } ?: return emptyList()
        val it = state.items[TYPED_NAME] ?: return emptyList()
        if (it.hasLocal || JsonText.string(it.shared) != name || it.time >= edit.time) return emptyList()
        it.change(it.value, edit.time, device)
        return listOf(TYPED_NAME)
    }

    // ───────────────────────────── fields of one record (PC Core/Sync/ProfileRecords.cs) ─────────────────────────────

    /** Fields of `profile/<id>` the user changes, each on its own. */
    private val FIELDS = listOf("n", "b")

    /** A profile's record changed here: how it was on this phone, how it is now and since when, and what the shared data said. */
    class ProfileEdit(val key: String, val base: Map<String, String>, val mine: Map<String, String>, val time: Long, val shared: SyncItem) {
        fun changed(field: String) = !JsonText.same(base[field], mine[field])
    }

    /** Living records of profiles before the diff: key → how it looks here and in the shared data. */
    fun profilesBefore(state: SyncState): Map<String, Pair<String, SyncItem>> =
        state.items.filter { (key, it) -> key.startsWith("profile/") && !it.deleted && it.expected != null }.mapValues { (_, it) -> it.expected!! to it.public() }

    /** Which of them have been changed here. After the diff, before the merge. */
    fun profileEdits(state: SyncState, before: Map<String, Pair<String, SyncItem>>, local: Map<String, String>): List<ProfileEdit> = before.mapNotNull { (key, was) ->
        val it = state.items[key]?.takeIf { !it.deleted && it.time != was.second.time } ?: return@mapNotNull null
        ProfileEdit(key, PhoneRecords.fieldsOrNull(was.first) ?: return@mapNotNull null, local[key]?.let(PhoneRecords::fieldsOrNull) ?: return@mapNotNull null, it.time, was.second)
    }

    /**
     * After the merge: the name and the notifications share one record, and a device that hasn't seen a rename writes it whole. What was changed
     * on one side only is taken from there; changed on both — the later wins, as with all records. Returns the keys of the records changed.
     */
    fun mergeFields(state: SyncState, edits: List<ProfileEdit>, documents: List<Map<String, SyncItem>>, now: Long, device: String): List<String> = edits.mapNotNull { e ->
        val it = state.items[e.key]?.takeIf { !it.deleted } ?: return@mapNotNull null
        var theirs = e.shared
        for (items in documents) items[e.key]?.let { r -> if (!r.deleted && isLater(r, theirs.time, theirs.device)) theirs = r }
        val result = LinkedHashMap(theirs.value?.let(PhoneRecords::fieldsOrNull) ?: return@mapNotNull null)
        val theyWin = isLater(theirs, e.time, device)
        for (field in FIELDS) if (e.changed(field) && (!theyWin || JsonText.same(e.base[field], result[field]))) e.mine[field]?.let { result[field] = it } ?: result.remove(field)
        val value = JsonText.of(result.toList())
        if (JsonText.same(value, it.value)) return@mapNotNull null
        val here = it.expected
        it.change(value, now, device)
        it.showHere(here)
        it.pending = it.hasLocal
        e.key
    }

    private fun isLater(it: SyncItem, time: Long, device: String) = it.time > time || (it.time == time && it.device > device)

    /**
     * The first sync with a cloud that has data, after the merge: here the name has been typed, there it hasn't — the typed one wins.
     * In everything else the cloud does. Returns the keys of the records changed.
     */
    fun keepTypedName(state: SyncState, local: Map<String, String>, now: Long, device: String): List<String> {
        val mine = nameOf(local[MAIN]) ?: return emptyList()
        val it = state.items[MAIN] ?: return emptyList()
        val shared = nameOf(it.shared) ?: return emptyList()
        val typed = state.items[TYPED_NAME]
        if (isUntouchedMain(MAIN, local) || !MainName.isUntouched(shared, JsonText.string(typed?.shared))) return emptyList()
        val here = it.expected
        it.change(JsonText.of((JsonText.fields(it.value!!) + ("n" to JsonText.quote(mine))).toList()), now, device)
        it.showHere(here)
        it.pending = it.hasLocal
        if (mine !in MainName.WORDS || typed == null || JsonText.string(typed.shared) == mine) return listOf(MAIN)
        typed.change(JsonText.quote(mine), now, device)
        return listOf(MAIN, TYPED_NAME)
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
     * the sync remembers it for "Keep" ([restore]). [shared] — what the cloud says of another record.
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

    // ───────────────────────────── a profile deleted on another device (PC Core/Sync/ProfileRecords.cs) ─────────────────────────────

    private fun isAlive(state: SyncState, id: String) = state.items["profile/$id"]?.deleted == false
    /** Deleted on another device, but still here. */
    private fun isGoneElsewhere(it: SyncItem) = it.deleted && it.hasLocal && it.local != null

    /** "Keep": the profile and all that belongs to it are alive again, for everyone. Returns the keys of the records brought back. */
    fun restore(state: SyncState, id: String, now: Long, device: String): List<String> = OF_PROFILE.map { it + id }.filter { key ->
        state.items[key]?.takeIf(::isGoneElsewhere)?.let { it.change(it.local, now, device) } != null
    }

    /** Records deleted together with their profile, of which the user hasn't been asked yet: key → when it was deleted. */
    fun deletedWithProfile(state: SyncState): Map<String, Long> {
        val found = HashMap<String, Long>()
        for ((profile, it) in state.items) if (profile.startsWith("profile/") && isGoneElsewhere(it))
            for (key in belongings(profile)) state.items[key]?.takeIf(::isGoneElsewhere)?.let { own -> found[key] = own.time }
        return found
    }

    /**
     * After the merge. The profile is alive again without an answer — renamed here, or kept on another device: what was deleted with it
     * ([before] — [deletedWithProfile] before the merge) comes back too. Or it was renamed here later than deleted there, and the name has won:
     * in the file of that device ([documents]) the profile is deleted in the same moment as the keys, so nobody took the password off
     * separately. Returns the keys of the records brought back.
     */
    fun restoreRevived(state: SyncState, before: Map<String, Long>, documents: List<Map<String, SyncItem>>, now: Long, device: String): List<String> {
        val back = ArrayList<String>()
        fun bring(key: String, deletedAt: Long) {
            val it = state.items[key] ?: return
            if (!isGoneElsewhere(it) || it.time != deletedAt || !isAlive(state, key.substringAfter('/'))) return
            it.change(it.local, now, device)
            back += key
        }
        for ((key, at) in before) bring(key, at)
        for (items in documents) for ((key, profile) in items) if (profile.deleted && key.startsWith("profile/"))
            for (own in belongings(key)) items[own]?.let { if (it.deleted && it.time == profile.time && it.device == profile.device) bring(own, it.time) }
        return back
    }

    /**
     * Profiles that have a password here, while their keys are deleted from the shared data and the profile itself is alive: the password was
     * taken off on another device, or an old version brought the profile back without its keys. The records can't tell which — the user decides.
     */
    fun lostKeys(state: SyncState): List<String> =
        state.items.filter { (key, it) -> key.startsWith("pcrypto/") && isGoneElsewhere(it) && isAlive(state, key.substringAfter('/')) }.map { it.key.substringAfter('/') }

    private fun belongings(profile: String) = OF_PROFILE.drop(1).map { it + profile.substringAfter('/') }

    private fun parsed(value: String): JSONObject? = try { JSONObject(value) } catch (_: JSONException) { null }
}

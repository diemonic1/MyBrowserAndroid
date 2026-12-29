package com.lokal.browser.sync

import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.data.Profiles
import com.lokal.browser.data.Settings
import org.json.JSONObject
import java.io.IOException

/** Files in memory that count writes. */
class MemFiles : ProfileFiles {
    val files = LinkedHashMap<String, ByteArray>()
    var writes = 0
    override fun read(path: String) = files[path]
    override fun write(path: String, data: ByteArray) { files[path] = data; writes++ }
    override fun delete(path: String) { if (files.remove(path) != null) writes++ }
    override fun list(prefix: String) = files.keys.filter { prefix.isEmpty() || it.startsWith("$prefix/") }
}

/** The cloud in memory: counts writes, knows the author of each, breaks when told to. */
class TestCloud : ObjectStore {
    val files = sortedMapOf<String, ByteArray>()
    val written = ArrayList<String>()
    val read = ArrayList<String>()
    var author = ""
    /** The write of a file whose name fits fails. */
    var failOn: (String) -> Boolean = { false }

    override fun get(key: String, etag: String?): Stored {
        read += key
        val data = files[key] ?: return Stored(null)
        val now = SyncCrypto.hash(data)
        return if (now == etag) Stored(null, etag, true) else Stored(data, now)
    }

    override fun put(key: String, data: ByteArray) {
        mine(key)
        if (failOn(key)) throw S3Exception("No connection to the storage.", code = "Network")
        files[key] = data
        written += key
    }

    override fun delete(key: String) { mine(key); if (files.remove(key) != null) written += "-$key" }
    override fun list(prefix: String) = files.keys.filter { it.startsWith(prefix) }
    private fun mine(key: String) = check(key.startsWith("mybrowser/devices/$author/")) { "$author writes to $key" }
}

/** What the PC has besides bookmarks: apps with their order, pinned extensions. A port of its SyncProfile for the tests; the phone has none of it. */
data class PcRecords(val phone: PhoneRecords, val sites: Map<String, String> = emptyMap(), val order: List<String> = emptyList()) : ProfileRecords {
    override val files get() = phone.files
    private fun shown() = sites.keys.sortedWith(compareBy({ order.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it }))
    override fun capture() = phone.capture() + sites.mapKeys { "site/${it.key}" } + if (sites.isEmpty()) emptyMap() else mapOf("sites" to JsonText.list(shown()))
    override fun captureHistory() = phone.captureHistory()
    override fun applyHistory(changes: Map<String, String?>) = copy(phone = phone.applyHistory(changes))

    override fun apply(changes: Map<String, String?>): PcRecords {
        val all = LinkedHashMap(sites)
        for ((key, value) in changes) if (key.startsWith("site/")) if (value == null) all.remove(key.drop(5)) else all[key.drop(5)] = value
        return PcRecords(phone.apply(changes), all, if ("sites" in changes) PhoneRecords.ids(changes["sites"]) else shown())
    }

    override fun adoptIds(remote: Map<String, SyncItem>): PcRecords {
        fun url(site: String) = JsonText.string(JsonText.fields(site)["Url"])!!.trimEnd('/').lowercase()
        val theirs = remote.filter { it.key.startsWith("site/") && it.value.shared != null }.entries.associate { url(it.value.value!!) to it.key.drop(5) }
        val ids = sites.mapValues { (id, site) -> theirs[url(site)]?.takeIf { it !in sites } ?: id }
        return PcRecords(phone.adoptIds(remote), sites.entries.associate { (id, site) -> ids.getValue(id) to site(ids.getValue(id), site) }, shown().map(ids::getValue))
    }

    companion object {
        private fun site(id: String, old: String) = JsonText.fields(old).let { it["Id"] = JsonText.quote(id); JsonText.of(it.toList()) }
        fun site(id: String, name: String, url: String) = """{"Id":"$id","Url":"$url","Name":"$name","Preload":false,"KeepAlive":false,"Extra":false}"""
    }
}

/** A device with one or more profiles, in memory. [pc] — knows apps, extensions and all settings, as Windows; otherwise it is this phone. */
class TestDevice(val cloud: TestCloud, val id: String, val pc: Boolean = false, private val clock: Clock, private val syncKey: ByteArray = KEY) : SyncHost {
    class Clock(var now: Long = 1_766_430_000_000)

    override val stateFiles = MemFiles()
    /** False — a version without typed default names of the main profile: it shows the name as it is written. */
    var knowsTypedNames = true
    /** False — a version without colours of profiles. */
    var knowsColors = true
    /** False — a version whose buttons of the main screen are its own. */
    var knowsButtons = true
    /** False — a version whose weather is its own. */
    var knowsWeather = true
    /** The real settings of a phone; so far only the weather of them is synced here, the others are in [settings]. */
    var own = Settings()
    private var savedOwn = own
    private val profiles = linkedMapOf(ProfileInfo.DEFAULT_ID to ProfileInfo(ProfileInfo.DEFAULT_ID, "Основной", createdUtc = "2026-01-01T00:00:00Z"))
    private val live = HashMap<String, ProfileRecords>()
    /** What is on the disk: a crash returns to it. */
    private var saved = emptyMap<String, ProfileRecords>()
    val settings = sortedMapOf<String, String>()
    private val savedSettings = sortedMapOf<String, String>()
    val files = LinkedHashMap<String, MemFiles>()
    val avatars = HashMap<String, ByteArray>()
    /** Keys of profiles whose password has been entered. */
    val keys = HashMap<String, ByteArray>()
    var open = ProfileInfo.DEFAULT_ID
    var tabs = listOf(SharedTab("t$id", "https://tab.ru/", "Tab"), SharedTab("blank", "about:blank", ""))
    /** Of the open profile. */
    var others = OtherTabs()
    var answer: Boolean? = null
    var asked = 0
    var dataWrites = 0
    /** Called once, just before the data are changed: the user got there first. */
    var meanwhile: (() -> Unit)? = null
    var failFlush = false
    var engine = engine()

    init { live[ProfileInfo.DEFAULT_ID] = empty(ProfileInfo.DEFAULT_ID) }

    fun engine(key: ByteArray = syncKey, store: ObjectStore = cloud, dry: Boolean = false, place: String = "", folder: String = "mybrowser") =
        SyncEngine(this, store, key, folder, id, "Device $id", dry, { clock.now }, place)

    private fun empty(profile: String): ProfileRecords =
        PhoneRecords(files.getOrPut(profile) { MemFiles() }, Bookmarks(), emptyList()).let { if (pc) PcRecords(it) else it }

    /** One pass, a minute later than anything before. */
    fun sync(force: Boolean = false) {
        clock.now += 60_000
        cloud.author = id
        engine.run(force)
    }

    /** The app is started again. */
    fun restart(key: ByteArray = syncKey) { own = Settings.fromJson(JSONObject(own.toJson().toString())); engine = engine(key) }

    /** The app is killed: what wasn't flushed is lost. */
    fun crash() {
        live.putAll(saved)
        settings.clear()
        settings.putAll(savedSettings)
        own = savedOwn
        restart()
    }

    fun records(profile: String = ProfileInfo.DEFAULT_ID) = live.getValue(profile)
    private fun phone(profile: String) = records(profile).let { (it as? PcRecords)?.phone ?: it as PhoneRecords }
    private fun set(profile: String, phone: PhoneRecords) { live[profile] = (records(profile) as? PcRecords)?.copy(phone = phone) ?: phone }

    // What the user does.
    fun bookmarks(profile: String = ProfileInfo.DEFAULT_ID) = phone(profile).bookmarks
    fun edit(profile: String = ProfileInfo.DEFAULT_ID, change: (Bookmarks) -> Bookmarks) = set(profile, phone(profile).run { copy(bookmarks = change(bookmarks)) })
    fun link(id: String, title: String = id, parent: String = "", profile: String = ProfileInfo.DEFAULT_ID) = edit(profile) { it.put(Bookmark(id, title, "https://$title.ru/", parent)) }
    fun folder(id: String, title: String = id, parent: String = "") = edit { it.put(Bookmark(id, title, null, parent)) }
    fun buttons() = phone(ProfileInfo.DEFAULT_ID).home
    fun setButtons(items: List<HomeButton>) = set(ProfileInfo.DEFAULT_ID, phone(ProfileInfo.DEFAULT_ID).copy(home = items))
    fun history(profile: String = ProfileInfo.DEFAULT_ID) = phone(profile).history
    fun setHistory(items: List<HistoryEntry>, profile: String = ProfileInfo.DEFAULT_ID) = set(profile, phone(profile).copy(history = items))
    fun sites() = (records() as PcRecords).sites
    fun editSites(change: (PcRecords) -> PcRecords) { live[ProfileInfo.DEFAULT_ID] = change(records() as PcRecords) }
    fun site(id: String, name: String, url: String) = editSites { it.copy(sites = it.sites + (id to PcRecords.site(id, name, url)), order = it.order + id) }
    fun addProfile(p: ProfileInfo) { profiles[p.id] = p; live[p.id] = empty(p.id) }
    fun removeProfile(id: String) { profiles.remove(id); live.remove(id); files.remove(id); engine.forget(id) }
    fun setPassword(id: String, crypto: ProfileCrypto?, key: ByteArray?) { profiles[id] = profiles.getValue(id).copy(crypto = crypto); if (key == null) keys.remove(id) else keys[id] = key }
    fun profile(id: String) = profiles[id]
    fun changeProfile(id: String, change: (ProfileInfo) -> ProfileInfo) { profiles[id] = change(profiles.getValue(id)) }

    /** The tree as text: what the user sees. */
    fun tree(folder: String = ""): String = bookmarks().inFolder(folder).joinToString(" ") { if (it.isFolder) "${it.title}(${tree(it.id)})" else it.title }

    /** The state of a record, from the disk. */
    fun item(key: String, file: String = SyncEngine.MAIN): SyncItem? {
        val from = if (file == SyncEngine.COMMON) stateFiles else files.getValue(ProfileInfo.DEFAULT_ID)
        return from.read(file)?.let { SyncState.fromJson(String(it)).items[key] }
    }

    /** The published record, as others will read it. */
    fun published(section: String, key: String): SyncItem? = SyncItem.readShared(String(content(section).drop(1).toByteArray()))[key]
    fun content(name: String, cloud: TestCloud = this.cloud): ByteArray = "mybrowser/devices/$id/$name".let { SyncCrypto.open(syncKey, it, cloud.files.getValue(it)) }
    fun manifest() = SyncManifest.fromJson(String(content("manifest")))
    fun ownFiles() = cloud.files.keys.filter { it.startsWith("mybrowser/devices/$id/") }.map { it.substringAfterLast('/') }

    fun writes() = stateFiles.writes + files.values.sumOf { it.writes } + dataWrites

    // SyncHost
    override fun supports(key: String): Boolean = when (key.substringBefore('/')) {
        "hb", "hbo" -> !pc && knowsButtons
        "bm", "bmo", "h", "profile", "pcrypto", "avatar" -> true
        "pcolor" -> knowsColors
        "pname" -> knowsTypedNames && key == CommonRecords.TYPED_NAME
        "f" -> pc || key.startsWith("f/tab-icons/") || key.startsWith("f/bookmark-icons/")
        "ui" -> if (isWeather(key)) !pc && knowsWeather && CommonRecords.supports(key) else key != "ui/Unknown" && (pc || key == "ui/SearchEngine")
        "ext", "site", "sites", "pins", "exh" -> pc
        else -> false
    }

    private fun isWeather(key: String) = key.startsWith("ui/Weather")

    override fun captureCommon(blobs: MutableMap<String, () -> ByteArray?>): Map<String, String> {
        val map = LinkedHashMap<String, String>(settings)
        if (!pc && knowsWeather) CommonRecords.capture(own, Profiles(emptyList())).filterKeys(::isWeather).let(map::putAll)
        for (p in profiles.values) {
            map["profile/${p.id}"] = p.toSync().toString()
            p.crypto?.let { map["pcrypto/${p.id}"] = it.toJson().toString() }
            if (knowsColors) CommonRecords.capture(Settings(), Profiles(listOf(p))).filterKeys { it.startsWith("pcolor/") }.let(map::putAll)
            if (knowsTypedNames && p.isDefault) p.typedName?.let { map[CommonRecords.TYPED_NAME] = JsonText.quote(it) }
            avatars[p.id]?.let { png -> SyncCrypto.hash(png).let { map["avatar/${p.id}"] = "\"b:$it\""; blobs[it] = { png } } }
        }
        return map
    }

    override fun applyCommon(changes: Map<String, String?>, shared: (String) -> String?, blob: (String) -> ByteArray?): Set<String> {
        for ((key, value) in changes) {
            check(supports(key)) { key }
            val id = key.substringAfter('/')
            when (key.substringBefore('/')) {
                "avatar" -> if (!CommonRecords.keeps(key, value, shared)) blob(value?.let(SyncEngine::hashOf) ?: "").let { if (it == null) avatars.remove(id) else avatars[id] = it }
                "ui", "ext" -> if (isWeather(key)) own = CommonRecords.apply(own, mapOf(key to value)) else if (value == null) settings.remove(key) else settings[key] = value
                "profile" -> if (value != null) JSONObject(value).let { v ->
                    val new = id !in profiles
                    profiles[id] = (profiles[id] ?: ProfileInfo(id, "")).copy(storedName = v.getString("n"), notifyInBackground = v.optBoolean("b"), createdUtc = v.getString("c"))
                    if (new) { live[id] = empty(id); changes["pcrypto/$id"]?.let { setPassword(id, ProfileCrypto.fromJson(JSONObject(it)), null) } }
                }
            }
        }
        val typed = CommonRecords.apply(Profiles(profiles.values.toList()), changes.filterKeys { it == CommonRecords.TYPED_NAME })
        val all = CommonRecords.applyColors(typed, changes, shared)
        for (p in all.items) profiles[p.id] = p
        dataWrites++
        return changes.keys.filterTo(HashSet()) { CommonRecords.isDone(all, it, changes[it]) }
    }

    override fun profiles() = profiles.values.toList()
    override fun read(profile: ProfileInfo): ProfileRecords? = if (profile.hasPassword && profile.id !in keys) null else live[profile.id]

    override fun commit(profile: ProfileInfo, old: ProfileRecords, new: ProfileRecords, history: Boolean): Boolean {
        meanwhile?.let { meanwhile = null; it() }
        if (live[profile.id] !== old) return false
        live[profile.id] = new
        dataWrites++
        return true
    }

    override fun filesChanged(profile: ProfileInfo, paths: List<String>) {}
    override fun flush() {
        if (failFlush) throw IOException("No room")
        saved = HashMap(live)
        savedSettings.clear()
        savedSettings.putAll(settings)
        savedOwn = own
    }
    override fun privateKey(profileId: String) = keys[profileId]?.copyOf()
    override fun tabs(profile: ProfileInfo) = tabs.takeIf { profile.id == open }
    override fun closeTabs(profile: ProfileInfo, requests: List<CloseRequest>): Int {
        val left = tabs.filterNot { t -> requests.any { it.id == t.id && it.url == t.url } }
        return (tabs.size - left.size).also { tabs = left }
    }
    override fun otherTabs(profile: ProfileInfo) = others.takeIf { profile.id == open }
    override fun commitOtherTabs(profile: ProfileInfo, old: OtherTabs, new: OtherTabs): Boolean {
        if (others !== old) return false
        others = new
        dataWrites++
        return true
    }
    override fun confirmMassDelete(profile: ProfileInfo, count: Int): Boolean? { asked++; return answer }

    companion object {
        val KEY = ByteArray(32) { it.toByte() }
    }
}

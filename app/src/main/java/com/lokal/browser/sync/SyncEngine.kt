package com.lokal.browser.sync

import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.ProfileVault
import com.lokal.browser.web.isWebUrl
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap

class OtherDevice(/** Its folder in the cloud. */ val id: String, val name: String, /** When it last sent something, ISO 8601. */ val utc: String)

/**
 * The sync itself, without a screen: PC Core/Sync/SyncEngine.cs, the protocol — SYNC.md. This device writes only to its own folder
 * `devices/<id>` and keeps there a full copy of the shared data; others' folders are only read. So simultaneous writes don't collide, and
 * nothing is ever deleted because a file is gone from the cloud.
 *
 * [folder] — without slashes at the ends. [dry] — only to count what would be sent: nothing on this device changes.
 */
class SyncEngine(
    private val host: SyncHost, private val store: ObjectStore, private val key: ByteArray, folder: String,
    private val device: String, private val deviceName: String, private val dry: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Which cloud the state of the sync belongs to. A state made in another one (the trial folder) isn't continued: what was deleted there
     * must not be deleted here, so the data join this cloud as if for the first time.
     */
    private val place: String = "",
    private val isCancelled: () -> Boolean = { false },
    private val requests: RequestStats? = null,
) {
    /** A file to be sent. [quiet] — it changes all the time (history, tabs): it waits for [QUIET_MS]. */
    private class Outgoing(val data: ByteArray, val publicKey: String?, val quiet: Boolean = false, /** For the journal. */ val count: Int = 0,
        /** The same content as in the cloud, only closed with another key ([reseal]): until it is there, the former file remains in force. */ val resealed: Boolean = false) {
        /** Of the data before encryption: the cipher is different every time. */
        val version: String by lazy { SyncCrypto.hash(data + publicKey.orEmpty().toByteArray()) }
    }

    private class Remote {
        var etag: String? = null
        var manifest = SyncManifest()
        /** The manifest has been read, not only seen in the list. */
        var isKnown = false
        /** The call of this device that has been answered here. */
        var answered: String? = null
        /** Group → the version of its index of pictures and the index. */
        val blobs = HashMap<String, Pair<String, Map<String, BlobPlace>>>()
    }

    private class Document(val device: String, val version: String, val items: Map<String, SyncItem>)

    /** What the engine remembers of a profile. */
    private class Opened(val files: ProfileFiles, val main: SyncState, val history: SyncState) {
        val written = HashMap<String, String>()
        /** Path → size, time and hash: files are read again only when changed. */
        val hashes = HashMap<String, Triple<Long, Long, String>>()
    }

    private val root = (if (folder.isEmpty()) "" else "$folder/") + "devices/"
    private val remotes = sortedMapOf<String, Remote>()
    private val packs = HashMap<String, ByteArray>()
    private val opened = ConcurrentHashMap<String, Opened>()
    /** Closed profiles already compared, and with which versions of others' files: not read again until something new appears. */
    private val checked = ConcurrentHashMap<String, String>()
    private val written = HashMap<String, String>()
    private val newBlobs = HashMap<String, Map<String, BlobPlace>>()
    private var published: Published? = null
    /** Names in the device's folder when it was last listed; null — cleaned up. */
    private var own: Set<String>? = null
    private var listedAt: Long? = null
    /** Quiet files that differ from those in the cloud → since when. */
    private val quietSince = HashMap<String, Long>()
    /** Files that go at once, quiet or not. */
    private val urgent = HashSet<String>()
    /** Packs replaced by others: deleted as soon as the manifest is written. */
    private val oldPacks = HashSet<String>()
    /** Section → records the user has changed since it was last sent; for the journal. */
    private val mine = HashMap<String, HashSet<String>>()
    @Volatile private var common: SyncState? = null

    /** Profiles not synced now, and why (id → text for the user). */
    val skipped: Map<String, String> get() = skippedNow
    private val skippedNow = ConcurrentHashMap<String, String>()
    /** Bytes sent since the engine was made. */
    @Volatile var sentBytes = 0L
        private set
    /** Changes of the history and tabs are waiting for their time. */
    @Volatile var waiting = false
        private set
    /** Calls the other devices to send all they have now; a new value goes with the next pass. */
    @Volatile var call: String? = null
    private var sentCall: String? = null
    /** The other devices as they last wrote about themselves. */
    @Volatile var devices: List<OtherDevice> = emptyList()
        private set

    private fun path(device: String, name: String) = "$root$device/$name"
    private fun check() { if (isCancelled()) throw CancellationException() }

    /** Data of a closed profile might have changed: compare it next time. */
    fun recheck(profileId: String) { checked.remove(profileId) }

    /** The profile is closed: nothing of it stays in memory. Not during [run]. */
    fun forget(profileId: String) { opened.remove(profileId); checked.remove(profileId) }

    // ───────────────────────────── what a pass has done ─────────────────────────────

    private val sent = sortedMapOf<SyncKind, Int>()
    private val got = LinkedHashMap<String, MutableMap<SyncKind, Int>>()
    private var closed = 0

    /** Of the last [run], also of one that has failed on the way. */
    @Synchronized
    fun report() = SyncReport(sent.toMap(), got.mapValues { it.value.toMap() }, closed)

    private fun noteGot(device: String, kinds: Map<SyncKind, Int>) {
        if (kinds.isEmpty()) return
        val name = remotes[device]?.manifest?.name?.ifEmpty { null } ?: device
        val all = got.getOrPut(name) { sortedMapOf() }
        for ((kind, n) in kinds) all.merge(kind, n, Int::plus)
    }

    // ───────────────────────────── one pass ─────────────────────────────

    /**
     * Reads what is new on other devices, merges, applies it here, sends its own. [force] — look for new devices now; [quiet] — the
     * history and tabs go too, without waiting for their time.
     */
    @Synchronized
    fun run(force: Boolean = false, quiet: Boolean = force) {
        sent.clear()
        got.clear()
        closed = 0
        loadPublished()
        readManifests(force)
        val calls = remotes.values.mapNotNull { r -> r.manifest.call?.takeIf { it != r.answered }?.let { r to it } }
        val output = LinkedHashMap<String, Outgoing>()
        try {
            syncCommon(output)
            val profiles = host.profiles()
            skippedNow.keys.retainAll(profiles.mapTo(HashSet()) { it.id })
            for (p in profiles) {
                check()
                syncProfile(p, output)
            }
            publish(output, quiet || calls.isNotEmpty())
            // Not earlier: a pass that has failed answers next time.
            for ((remote, call) in calls) remote.answered = call
            cleanUp()
        } finally {
            packs.clear()
        }
    }

    private fun newPublished() = Published(SyncCrypto.hash("published".toByteArray() + key))

    private fun loadPublished(): Published = published ?: run {
        val fresh = newPublished()
        val saved = readState(host.stateFiles, PUBLISHED, written)?.let { parsed(it, Published::fromJson) }
        (if (saved?.key == fresh.key) saved else fresh).also { published = it }
    }

    private fun readManifests(force: Boolean) {
        val published = published!!
        if (force || listedAt.let { it == null || now() - it !in 0..LIST_EVERY }) {
            val all = store.list(root)
            val here = path(device, "")
            val names = all.filter { it.startsWith(here) }.mapTo(HashSet()) { it.removePrefix(here) }
            own = names
            // Our files are gone (the cloud was cleared, another bucket): everything is sent again. Nothing is deleted here.
            if (MANIFEST !in names && published.files.isNotEmpty() && !published.unfinished) this.published = newPublished()
            else forgetLost(published, names)
            val found = all.filter { it.endsWith("/$MANIFEST") }.map { it.removePrefix(root).removeSuffix("/$MANIFEST") }.filter { it != device && '/' !in it }.toSet()
            remotes.keys.retainAll(found)
            for (id in found) remotes.getOrPut(id) { Remote() }
            listedAt = now()
        }
        for ((id, remote) in remotes) {
            check()
            val name = path(id, MANIFEST)
            val r = store.get(name, remote.etag)
            val data = r.data ?: continue
            val manifest = parsed(String(SyncCrypto.open(key, name, data)), SyncManifest::fromJson) ?: throw broken(name)
            if (manifest.format > SyncManifest.FORMAT)
                throw SyncException(L.t("sync.error.newer_version", "device" to manifest.name))
            remote.manifest = manifest
            remote.isKnown = true
            remote.etag = r.etag
            manifest.requests?.let { requests?.received(id, manifest.name, it) }
        }
        devices = remotes.map { (id, r) -> OtherDevice(id, r.manifest.name, r.manifest.utc) }
    }

    /** Some of our files disappeared, though the manifest is there: those are sent again. */
    private fun forgetLost(published: Published, names: Set<String>) {
        val files = published.files.keys.retainAll(names)
        val blobs = published.blobs.values.removeAll { index -> index.values.any { it.pack.isNotEmpty() && it.pack !in names } }
        if (!files && !blobs) return
        checked.clear() // closed profiles are read again: there is something to send
        published.unfinished = true
    }

    private fun broken(name: String) = SyncException(L.t("sync.error.cloud_file_broken", "name" to name))

    private fun <T> parsed(text: String, read: (String) -> T): T? = try { read(text) } catch (_: JsonError) { null }

    // ───────────────────────────── files ─────────────────────────────

    /** What is read is also what is written: a restart alone writes nothing. */
    private fun readState(files: ProfileFiles, name: String, written: MutableMap<String, String>): String? {
        val data = files.read(name) ?: return null
        written[name] = SyncCrypto.hash(data)
        return String(data)
    }

    /** A pass goes every minute: only what has changed gets to the disk. [before] — what has to be there earlier. */
    private fun writeState(files: ProfileFiles, name: String, text: String, written: MutableMap<String, String>, before: () -> Unit = {}) {
        if (dry) return
        val data = text.toByteArray()
        val hash = SyncCrypto.hash(data)
        if (written[name] == hash) return
        before()
        files.write(name, data)
        written[name] = hash
    }

    /** A file of another device; null — there is none, or it is closed with a key of a profile that isn't at hand. */
    private fun readRemote(device: String, name: String, privateKey: ByteArray?): ByteArray? {
        check()
        val path = path(device, name)
        val data = SyncCrypto.open(key, path, store.get(path).data ?: return null)
        // The first byte: whether the key of the profile closes it too.
        return when {
            data.isEmpty() -> null
            data[0].toInt() == 0 -> data.copyOfRange(1, data.size)
            privateKey == null -> null
            else -> try { ProfileVault.open(data.copyOfRange(1, data.size), privateKey) } catch (_: IOException) { null }
        }
    }

    private fun seal(name: String, file: Outgoing): ByteArray {
        val content = if (file.publicKey == null) byteArrayOf(0) + file.data else byteArrayOf(1) + ProfileVault.seal(file.data, file.publicKey)
        return SyncCrypto.seal(key, name, content)
    }

    /** Versions of the section on other devices not merged here yet. */
    private fun newDocuments(name: String, state: SyncState, privateKey: ByteArray?): List<Document> = remotes.mapNotNull { (id, remote) ->
        val version = remote.manifest.files[name]?.takeIf { it != state.seen[id] } ?: return@mapNotNull null
        val data = readRemote(id, name, privateKey) ?: return@mapNotNull null
        Document(id, version, parsed(String(data), SyncItem::readShared) ?: throw broken(path(id, name)))
    }

    /** Returns by devices what has come from them. */
    private fun mergeAll(state: SyncState, documents: List<Document>): Map<String, List<String>> = documents.associate { d ->
        val news = state.merge(d.items, now())
        state.seen[d.device] = d.version
        d.device to news
    }

    private fun noteMine(section: String, edits: List<String>) { if (edits.isNotEmpty() && !dry) mine.getOrPut(section) { HashSet() } += edits }

    /** What waits to be applied, without what waits only because this phone doesn't know it. */
    private fun wanted(state: SyncState): Map<String, String?> = state.items.filter { (key, it) -> it.pending && canApply(key) }.mapValues { it.value.shared }

    private fun canApply(key: String): Boolean = host.supports(key) && (!key.startsWith("f/") || isKnownFile(key.drop(2)))

    // ───────────────────────────── common ─────────────────────────────

    /** Whether the shared data have been read: before the first pass [commonValue] knows nothing. */
    val isLoaded: Boolean get() = common != null

    /** Shared data as this device knows them. */
    fun commonValue(itemKey: String): String? = common?.let { synchronized(it) { it.items[itemKey]?.shared } }

    /** Deleted on another device, but still alive here: `deletedElsewhere("profile/")` — profiles to ask the user about. */
    fun deletedElsewhere(prefix: String): List<String> =
        common?.let { c -> synchronized(c) { c.items.filter { (key, it) -> it.deleted && it.hasLocal && key.startsWith(prefix) }.keys.toList() } }.orEmpty()

    /**
     * To keep a profile deleted on another device, or to bring back its lost keys: it and all that belongs to it are alive again, for everyone.
     * In one piece: a pass never finds the profile without its keys.
     */
    fun restoreProfile(id: String) {
        val c = common ?: return
        synchronized(c) { noteMine("c", CommonRecords.restore(c, id, now(), device)) }
        recheck(id)
    }

    /** Profiles with a password whose keys are gone from the shared data: their files aren't sent ([CommonRecords.lostKeys]). */
    fun lostKeys(): List<String> = common?.let { synchronized(it) { CommonRecords.lostKeys(it) } }.orEmpty()

    private fun syncCommon(output: MutableMap<String, Outgoing>) {
        val state = common ?: (stateOf(readState(host.stateFiles, COMMON, written))).also { common = it }
        val documents = newDocuments("c", state, null)
        val blobs = HashMap<String, () -> ByteArray?>()
        val local = host.captureCommon(blobs)
        val pending = synchronized(state) {
            val gone = CommonRecords.deletedWithProfile(state)
            val join = state.isNew && documents.isNotEmpty()
            val profiles = CommonRecords.profilesBefore(state)
            for ((d, news) in documents.zip(CommonRecords.awaitWeather(state, documents.map { it.items }, now()))) noteGot(d.device, SyncKind.count(news))
            noteMine("c", state.diff(local, now(), device, join, PhoneRecords::keepUnknown))
            val edits = CommonRecords.profileEdits(state, profiles, local)
            noteMine("c", CommonRecords.retypeName(state, edits, device))
            for ((id, news) in mergeAll(state, documents)) noteGot(id, SyncKind.count(news))
            noteMine("c", CommonRecords.mergeFields(state, edits, documents.map { it.items }, now(), device))
            if (join) noteMine("c", CommonRecords.keepTypedName(state, local, now(), device))
            noteMine("c", CommonRecords.restoreRevived(state, gone, documents.map { it.items }, now(), device))
            wanted(state)
        }
        if (pending.isNotEmpty() && !dry) {
            val done = host.applyCommon(pending, ::commonValue) { blob("c", it, null) }
            val after = host.captureCommon(blobs)
            synchronized(state) {
                for (key in done) state.items[key]?.let {
                    if (it.pending && JsonText.same(it.shared, pending[key])) {
                        it.showHere(after[key])
                        it.pending = false
                    }
                }
            }
        }
        val (text, document) = synchronized(state) {
            state.isNew = false
            state.toJson() to state.document()
        }
        writeState(host.stateFiles, COMMON, text, written, host::flush)
        output["c"] = Outgoing(document.toByteArray(), null)
        pack("c", state, null, blobs, null, output)
    }

    // ───────────────────────────── a profile ─────────────────────────────

    private fun syncProfile(p: ProfileInfo, output: MutableMap<String, Outgoing>) {
        // Its password went with it: sent now, its files would be open to whoever knows the password of the sync.
        if ("profile/${p.id}" in deletedElsewhere("profile/")) {
            skippedNow[p.id] = L.t("sync.skipped.deleted_elsewhere", "name" to p.name)
            return
        }
        // Files in the cloud are closed with the key from the shared data; the profile here might not have caught up.
        val crypto = commonValue("pcrypto/${p.id}")?.let { ProfileCrypto.fromJson(JSONObject(it)) }
        if (crypto != null && p.crypto?.publicKey != crypto.publicKey) {
            skippedNow[p.id] = L.t("sync.skipped.password_elsewhere", "name" to p.name)
            // What this phone has sent before must not stay open until the password is entered here.
            reseal(p.id, crypto.publicKey, output)
            return
        }
        // A password here, but no keys in the shared data: the files would be closed only with the password of the sync.
        if (crypto == null && p.hasPassword) {
            skippedNow[p.id] = L.t("sync.skipped.password_only_here", "name" to p.name)
            return
        }
        skippedNow.remove(p.id)
        exchange(p, crypto, output)
        // The profile is closed, was closed on the way or waits for an answer: the rest of its files.
        if (crypto != null) reseal(p.id, crypto.publicKey, output)
    }

    private fun exchange(p: ProfileInfo, crypto: ProfileCrypto?, output: MutableMap<String, Outgoing>) {
        val privateKey = host.privateKey(p.id)
        try {
            var tabs = host.tabs(p)
            val versions = crypto?.publicKey.orEmpty() + remotes.entries.joinToString("|") { (id, r) -> "$id ${r.manifest.files["p-${p.id}"]} ${r.manifest.files["h-${p.id}"]}" }
            if (tabs == null && checked[p.id] == versions && "p-${p.id}" in published!!.files) return
            val files = host.read(p)?.files ?: return
            val known = opened[p.id]?.takeIf { it.files === files } ?: open(files).also { if (tabs != null) opened[p.id] = it }
            if (tabs == null) opened.remove(p.id)

            val blobs = HashMap<String, () -> ByteArray?>()
            // Both, even if the first one waits for an answer.
            val main = syncPart(p, known, history = false, blobs, privateKey)
            val history = syncPart(p, known, history = true, blobs, privateKey)
            if (!main || !history) return
            // Pictures that haven't come yet: such a profile is compared again.
            if (tabs == null && wanted(known.main).isEmpty()) checked[p.id] = versions

            val publicKey = crypto?.publicKey
            output["p-${p.id}"] = Outgoing(known.main.document().toByteArray(), publicKey)
            output["h-${p.id}"] = Outgoing(known.history.document().toByteArray(), publicKey, quiet = true)
            if (tabs != null) exchangeTabs(p, privateKey)?.let { others ->
                val asks = "q-${p.id}"
                if (others.requests.isNotEmpty() || asks in published!!.files) output[asks] = Outgoing(others.requestsText().toByteArray(), publicKey, count = others.requests.values.sumOf { it.size })
                // Some of them might have just been closed.
                tabs = host.tabs(p)
            }
            tabs?.let { all -> output["t-${p.id}"] = Outgoing(OtherTabs.tabsText(all).toByteArray(), publicKey, quiet = true, count = all.count { isWebUrl(it.url) }) }
            pack(p.id, known.main, publicKey, blobs, privateKey, output)
        } finally {
            privateKey?.fill(0)
        }
    }

    /**
     * The profile got a password on another device, or here while it was closed: its data can't be read or mustn't be sent until the password is
     * entered, but its files in our folder are still open to whoever knows the password of the sync. They are taken from there and closed with the
     * key of the profile — the public one is enough. The content stays the same, so nobody loses anything; the former packs go after the manifest
     * is written. What already goes with this pass isn't touched. PC `SealOwnAsync`.
     */
    private fun reseal(id: String, publicKey: String, output: MutableMap<String, Outgoing>) {
        if (dry) return
        val published = published!!
        val mark = sealOf(publicKey)
        if ((published.files.keys + own.orEmpty()).none { it.substringAfter('-') == id }) return

        /** Null — there is no such file, or it is closed already, with this key or with a former one: that one waits until the profile is opened. */
        fun content(name: String): ByteArray? {
            check()
            val path = path(device, name)
            val data = try { SyncCrypto.open(key, path, store.get(path).data ?: return null) } catch (_: SyncPasswordException) { return null }
            return if (data.isNotEmpty() && data[0].toInt() == 0) data.copyOfRange(1, data.size) else null
        }
        val before = HashMap(published.sealed)
        // Each by itself: a pass broken off by the closing of the profile leaves some of them behind. Not only those of the manifest: a sending
        // broken off leaves files it doesn't know of.
        for (name in listOf("p-", "h-", "t-", "q-").map { it + id }) if (name !in output && published.sealed[name] != mark) {
            val open = content(name)
            if (open == null) published.sealed[name] = mark else output[name] = Outgoing(open, publicKey, resealed = true)
        }
        resealPictures(id, publicKey, output, ::content)
        if (published.sealed != before) savePublished()
    }

    private fun resealPictures(id: String, publicKey: String, output: MutableMap<String, Outgoing>, content: (String) -> ByteArray?) {
        val published = published!!
        val name = "b-$id"
        val known = published.blobs[id]
        if (name in output || (if (known != null) sealOf(null) !in known else published.sealed[name] == sealOf(publicKey))) return
        val old = known ?: content(name)?.let { parsed(String(it), BlobPlace::read) } ?: run {
            // An index that can't be read mustn't be replaced by an empty one.
            if (name in published.files || name in own.orEmpty()) { published.sealed[name] = sealOf(publicKey); return }
            emptyMap()
        }
        val index = LinkedHashMap<String, BlobPlace>()
        index[sealOf(publicKey)] = BlobPlace("", 0, 0)
        for ((pack, places) in old.entries.filter { it.value.pack.startsWith("k-") }.groupBy { it.value.pack }) {
            val new = newPack()
            output[new] = Outgoing(content(pack) ?: continue, publicKey, resealed = true)
            for ((hash, place) in places) index[hash] = place.copy(pack = new)
        }
        // The last one: with it in the cloud, all this is done.
        output[name] = Outgoing(BlobPlace.write(index).toByteArray(), publicKey, resealed = true)
        newBlobs[id] = index
    }

    private fun newPack() = "k-" + UUID.randomUUID().toString().replace("-", "")

    /** Tabs of other devices, and what they ask to close here (SYNC.md, 5.4). Null — the profile has been closed. */
    private fun exchangeTabs(p: ProfileInfo, privateKey: ByteArray?): OtherTabs? {
        val known = host.otherTabs(p) ?: return null
        if (dry) return known
        val fresh = HashMap<String, DeviceTabs>()
        val answered = HashMap<String, String>()
        val asked = ArrayList<CloseRequest>()
        // Nothing can be said about these now: what was known of them stays.
        val silent = HashSet<String>()
        for ((id, remote) in remotes) {
            known.answered[id]?.let { answered[id] = it }
            if (!remote.isKnown) { silent += id; continue }
            val requests = remote.manifest.files["q-${p.id}"]
            if (requests != null && requests != known.answered[id]) readRemote(id, "q-${p.id}", privateKey)?.let { asked += OtherTabs.readRequests(String(it), device); answered[id] = requests }
            val version = remote.manifest.files["t-${p.id}"] ?: continue
            val old = known.devices[id]
            if (old?.version == version) { fresh[id] = old.copy(name = remote.manifest.name); continue }
            val tabs = readRemote(id, "t-${p.id}", privateKey)?.let { OtherTabs.readTabs(String(it)) }
            if (tabs == null) { silent += id; continue }
            fresh[id] = DeviceTabs(remote.manifest.name, version, tabs)
            if (old != null || tabs.isNotEmpty()) noteGot(id, mapOf(SyncKind.Tabs to tabs.size))
        }
        if (asked.isNotEmpty()) host.closeTabs(p, asked).let { if (it > 0) { closed += it; urgent += "t-${p.id}" } }
        repeat(COMMIT_TRIES) {
            check()
            val old = host.otherTabs(p) ?: return null
            val new = old.received(fresh, silent, answered, now())
            if (new == old || host.commitOtherTabs(p, old, new)) return new
        }
        return null
    }

    private fun stateOf(text: String?): SyncState =
        text?.let { parsed(it, SyncState::fromJson) }?.takeIf { it.place == place } ?: SyncState(isNew = true, place = place)

    private fun open(files: ProfileFiles): Opened {
        val hashes = HashMap<String, String>()
        fun load(name: String) = stateOf(readState(files, name, hashes))
        return Opened(files, load(MAIN), load(HISTORY)).also { it.written += hashes }
    }

    /** Compares a part of a profile. false — not this time: the user has to answer, or the profile has been closed. */
    private fun syncPart(p: ProfileInfo, known: Opened, history: Boolean, blobs: MutableMap<String, () -> ByteArray?>, privateKey: ByteArray?): Boolean {
        val state = if (history) known.history else known.main
        val documents = newDocuments((if (history) "h-" else "p-") + p.id, state, privateKey)
        val join = state.isNew && documents.isNotEmpty()
        // Read only now: the network might have taken long.
        var data = host.read(p)?.takeIf { it.files === known.files } ?: return false
        if (join && !history) {
            // The same bookmarks are already in the cloud: their ids are taken, or everything would double.
            val union = SyncState()
            for (d in documents) union.merge(d.items, now())
            data = if (dry) data.adoptIds(union.items) else change(p, known.files, history = false) { it.adoptIds(union.items) }?.second ?: return false
        }
        val local = (if (history) data.captureHistory() else data.capture()).toMutableMap()
        if (history) dropPushedOut(state, local)
        else {
            captureFiles(known, local, blobs)
            if (!mayDelete(p, state, local)) return false
        }
        noteMine((if (history) "h-" else "p-") + p.id, state.diff(local, now(), device, join, PhoneRecords::keepUnknown))
        val news = mergeAll(state, documents)
        if (history) trim(state)
        for ((id, keys) in news) noteGot(id, SyncKind.count(keys.filter { it in state.items }))

        if (!dry) {
            val (files, records) = wanted(state).entries.partition { it.key.startsWith("f/") }
            if (records.isNotEmpty()) {
                val changes = records.associate { it.key to it.value }
                // The user might have changed something while the network was busy: applied to what is there now.
                val (old, new) = change(p, known.files, history) { if (history) it.applyHistory(changes) else it.apply(changes) } ?: return false
                val before = if (history) old.captureHistory() else old.capture()
                val after = if (history) new.captureHistory() else new.capture()
                for ((key, it) in state.items) when {
                    key.startsWith("f/") -> {}
                    key in changes -> { it.showHere(after[key]); it.pending = false }
                    // Orders and folders that have changed on the way.
                    before[key] != after[key] -> it.showHere(after[key])
                }
            }
            applyFiles(p, known, state, files, privateKey)
        }
        state.isNew = false
        // First the data, then the state. A crash in between — the records are applied once more, no harm; the other way round old data would look like a new edit.
        writeState(known.files, if (history) HISTORY else MAIN, state.toJson(), known.written, host::flush)
        return true
    }

    /** Changes the profile's data; the work is done here, the host only swaps them. Returns the data before and after, or null — unavailable. */
    private fun change(p: ProfileInfo, files: ProfileFiles, history: Boolean, action: (ProfileRecords) -> ProfileRecords): Pair<ProfileRecords, ProfileRecords>? {
        repeat(COMMIT_TRIES) {
            check()
            val old = host.read(p)?.takeIf { it.files === files } ?: return null
            val new = action(old)
            if (new === old || host.commit(p, old, new, history)) return old to new
        }
        return null
    }

    /** More than half is gone at once: deleted, or a broken file? It isn't spread over the devices silently. */
    private fun mayDelete(p: ProfileInfo, state: SyncState, local: Map<String, String>): Boolean {
        fun counts(key: String) = key.startsWith("bm/") || key.startsWith("site/")
        val missing = state.missing(local)
        val gone = missing.count(::counts)
        val had = state.items.count { counts(it.key) && it.value.expected != null }
        if (dry || gone < MASS || gone * 2 < had) return true
        if (host.confirmMassDelete(p, gone) ?: return false) return true
        for (key in missing) state.items.getValue(key).let { it.hasLocal = true; it.local = null; it.pending = true }
        return true
    }

    /** The history is limited: old entries pushed out by new ones aren't deleted, just not kept any more. */
    private fun dropPushedOut(state: SyncState, local: Map<String, String>) {
        if (local.size < HISTORY_MAX) return
        val missing = state.missing(local).ifEmpty { return }
        val oldest = local.values.minOf(PhoneRecords::historyTime)
        for (key in missing) if (PhoneRecords.historyTime(state.items.getValue(key).value) <= oldest) state.items.remove(key)
    }

    private fun trim(state: SyncState) {
        val live = state.items.filter { !it.value.deleted }
        if (live.size <= HISTORY_MAX) return
        for ((key, _) in live.map { it.key to PhoneRecords.historyTime(it.value.value) }.sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first }).drop(HISTORY_MAX))
            state.items.remove(key)
    }

    // ───────────────────────────── icons and other files ─────────────────────────────

    private fun captureFiles(known: Opened, map: MutableMap<String, String>, blobs: MutableMap<String, () -> ByteArray?>) {
        val files = known.files
        for (path in FILE_DIRS.flatMap(files::list)) {
            if (!isKnownFile(path) || !host.supports("f/$path")) continue
            val stamp = (files as? FolderFiles)?.let { File(it.root, path) }?.let { it.length() to it.lastModified() }
            val same = known.hashes[path]?.takeIf { it.first == stamp?.first && it.second == stamp.second }
            val hash = same?.third ?: SyncCrypto.hash(files.read(path) ?: continue).also { if (stamp != null) known.hashes[path] = Triple(stamp.first, stamp.second, it) }
            map["f/$path"] = "\"b:$hash\""
            blobs[hash] = { files.read(path) }
        }
    }

    private fun applyFiles(p: ProfileInfo, known: Opened, state: SyncState, pending: List<Map.Entry<String, String?>>, privateKey: ByteArray?) {
        val done = ArrayList<String>()
        for ((key, value) in pending) {
            val path = key.drop(2)
            if (value == null) known.files.delete(path)
            else known.files.write(path, hashOf(value)?.let { blob(p.id, it, privateKey) } ?: continue) // the next time
            state.items.getValue(key).let { it.showHere(value); it.pending = false }
            done += path
        }
        if (done.isNotEmpty()) host.filesChanged(p, done)
    }

    /** A file by its hash, from the packs of other devices. */
    private fun blob(group: String, hash: String, privateKey: ByteArray?): ByteArray? {
        for ((id, remote) in remotes) {
            val name = "b-$group"
            val version = remote.manifest.files[name] ?: continue
            var index = remote.blobs[group]
            if (index?.first != version) {
                val data = readRemote(id, name, privateKey) ?: continue
                index = version to (parsed(String(data), BlobPlace::read) ?: continue)
                remote.blobs[group] = index
            }
            val place = index!!.second[hash]?.takeIf { it.pack.startsWith("k-") } ?: continue
            val path = path(id, place.pack)
            val pack = packs[path] ?: (readRemote(id, place.pack, privateKey) ?: continue).also {
                if (packs.values.sumOf { x -> x.size.toLong() } > PACKS_IN_MEMORY) packs.clear()
                packs[path] = it
            }
            if (place.offset < 0 || place.length < 0 || place.offset.toLong() + place.length > pack.size) continue
            val found = pack.copyOfRange(place.offset, place.offset + place.length)
            if (SyncCrypto.hash(found) == hash) return found
        }
        return null
    }

    /** A file of the common section by its hash: the package of an extension. Null — nobody has it. */
    @Synchronized
    fun commonFile(hash: String): ByteArray? = try { knowOthers(); blob("c", hash, null) } finally { packs.clear() }

    /** Data of an extension in this profile (SYNC.md, 5.4), from the device that has written last. Only of profiles without a password. */
    @Synchronized
    fun extensionData(profileId: String, extension: String): ByteArray? {
        knowOthers()
        val name = "x-$profileId-$extension"
        return remotes.entries.filter { name in it.value.manifest.files }.sortedByDescending { it.value.manifest.utc }.firstNotNullOfOrNull { readRemote(it.key, name, null) }
    }

    private fun knowOthers() {
        if (listedAt != null) return
        loadPublished()
        readManifests(force = true)
    }

    private fun sealOf(publicKey: String?) = "seal:" + if (publicKey == null) "" else SyncCrypto.hash(publicKey.toByteArray())

    /** Puts together packs of the pictures that aren't in our folder yet: also of those got from others, whose devices may disappear. */
    private fun pack(group: String, state: SyncState, publicKey: String?, blobs: Map<String, () -> ByteArray?>, privateKey: ByteArray?, output: MutableMap<String, Outgoing>) {
        val index = LinkedHashMap(published!!.blobs[group].orEmpty())
        // The profile got a password or lost it: its pictures are closed (or opened) anew.
        val seal = sealOf(publicKey)
        if (seal !in index) index.clear()
        index[seal] = BlobPlace("", 0, 0)
        // Extensions are big and of no use here: they stay with those who have them (SYNC.md, 6.6).
        val needed = synchronized(state) {
            state.items.filter { (key, it) -> !it.deleted && (key.startsWith("f/") || key.startsWith("avatar/")) }.mapNotNullTo(LinkedHashSet()) { hashOf(it.value.value) }
        } - index.keys
        val pack = ByteArrayOutputStream()
        val places = ArrayList<Triple<String, Int, Int>>()
        fun close() {
            if (places.isEmpty()) return
            val name = newPack()
            for ((hash, offset, length) in places) index[hash] = BlobPlace(name, offset, length)
            output[name] = Outgoing(pack.toByteArray(), publicKey)
            pack.reset()
            places.clear()
        }
        for (hash in needed) {
            val data = blobs[hash]?.invoke()?.takeIf { SyncCrypto.hash(it) == hash } ?: blob(group, hash, privateKey) ?: continue // nobody has it yet
            places += Triple(hash, pack.size(), data.size)
            pack.write(data)
            if (pack.size() >= PACK) close()
        }
        close()
        output["b-$group"] = Outgoing(BlobPlace.write(index).toByteArray(), publicKey)
        newBlobs[group] = index
    }

    // ───────────────────────────── sending ─────────────────────────────

    /** First the data, the manifest last: nobody must see a half. */
    private fun publish(output: Map<String, Outgoing>, quietToo: Boolean) {
        val published = published!!
        val different = output.entries.filter { (name, file) -> file.resealed || name.startsWith("k-") || published.files[name] != file.version }
        // The key is a part of the version: the same one is closed with it already.
        for ((name, file) in output) if (file.publicKey != null && !file.resealed && published.files[name] == file.version) published.sealed[name] = sealOf(file.publicKey)
        val profiles = host.profiles().map { it.id }.toSet()
        val stale = published.files.keys.filter { it != "c" && it != "b-c" && it.substringAfter('-') !in profiles }
        // The manifest goes on naming the former versions of those that wait.
        quietSince.keys.retainAll(different.filter { it.value.quiet }.mapTo(HashSet()) { it.key })
        val (changed, later) = different.partition { (name, file) -> !file.quiet || quietToo || name in urgent || isTime(name, file) }
        waiting = later.isNotEmpty()
        urgent.retainAll(different.mapTo(HashSet()) { it.key })
        val call = call
        if (changed.isEmpty() && stale.isEmpty() && !published.unfinished && call == sentCall) return

        // Written down before the first file goes: if the app is killed on the way, the next start sends these again and writes the manifest.
        published.unfinished = true
        savePublished(without = changed.filterNot { it.value.resealed }.mapTo(HashSet()) { it.key })
        for ((name, file) in changed.sortedBy { it.key.startsWith("b-") }) {
            check()
            val path = path(device, name)
            val sealed = seal(path, file)
            if (!file.resealed) published.files.remove(name)
            published.sealed.remove(name)
            store.put(path, sealed)
            sentBytes += sealed.size
            if (!name.startsWith("k-")) {
                published.files[name] = file.version
                if (file.publicKey != null) published.sealed[name] = sealOf(file.publicKey)
            }
            // With the index of pictures in the cloud, their packs are there too and won't be sent again.
            if (name.startsWith("b-")) newBlobs[name.drop(2)]?.let { new -> published.blobs.put(name.drop(2), new)?.values?.mapTo(oldPacks) { it.pack } }
        }
        for (name in stale) { published.files.remove(name); if (name.startsWith("b-")) published.blobs.remove(name.drop(2)) }
        published.sealed.keys.retainAll { it.substringAfter('-') in profiles }
        newBlobs.clear()
        savePublished()

        val path = path(device, MANIFEST)
        store.put(path, SyncCrypto.seal(key, path, SyncManifest(deviceName, SyncManifest.utc(now()), LinkedHashMap(published.files), requests = requests?.own(), call = call).toJson().toByteArray()))
        published.unfinished = false
        sentCall = call
        savePublished()
        // Closing files anew is no news for the journal.
        for ((name, file) in changed) if (file.resealed) quietSince.remove(name) else noteSent(name, file)
        for (name in stale) store.delete(path(device, name))
        // Broken off here, the rest goes at the next look at the list ([cleanUp]).
        val used = published.blobs.values.flatMap { it.values }.mapTo(HashSet()) { it.pack }
        for (name in oldPacks.toList()) { if (name.isNotEmpty() && name !in used) store.delete(path(device, name)); oldPacks -= name }
    }

    /** A quiet file waits, unless the cloud has none yet or has it closed with another key (or open): that must not stay so. */
    private fun isTime(name: String, file: Outgoing): Boolean {
        val published = published!!
        val seal = sealOf(file.publicKey)
        if (name !in published.files || seal !in published.blobs[name.drop(2)].orEmpty() || (file.publicKey != null && published.sealed[name] != seal)) return true
        return now() - quietSince.getOrPut(name) { now() } !in 0 until QUIET_MS
    }

    private fun noteSent(name: String, file: Outgoing) {
        quietSince.remove(name)
        urgent -= name
        val kinds = when {
            name.startsWith("t-") -> mapOf(SyncKind.Tabs to file.count)
            name.startsWith("q-") -> if (file.count == 0) emptyMap() else mapOf(SyncKind.Requests to file.count)
            else -> mine.remove(name)?.let(SyncKind::count).orEmpty()
        }
        for ((kind, n) in kinds) sent.merge(kind, n, Int::plus)
    }

    private fun savePublished(without: Set<String> = emptySet()) = writeState(host.stateFiles, PUBLISHED, published!!.toJson(without), written)

    /** Deletes from our folder what the manifest and the indexes no longer mention: old packs, files under the old password. */
    private fun cleanUp() {
        val names = own ?: return
        val published = published!!
        val used = published.files.keys + published.blobs.values.flatMap { it.values }.map { it.pack } + MANIFEST
        for (name in names - used) store.delete(path(device, name))
        own = null
    }

    // ───────────────────────────── connecting ─────────────────────────────

    /** Writes a trial file, reads and deletes it; the password is checked on the files of other devices ([devices]). */
    @Synchronized
    fun test() {
        loadPublished()
        val name = path(device, "test")
        val probe = ByteArray(64).also(java.security.SecureRandom()::nextBytes)
        store.put(name, SyncCrypto.seal(key, name, probe))
        try {
            if (store.get(name).data?.let { SyncCrypto.open(key, name, it) }?.contentEquals(probe) != true)
                throw SyncException(L.t("sync.error.probe_differs"))
        } finally {
            store.delete(name)
        }
        readManifests(force = true)
    }

    /** Deletes this device's folder from the cloud, the manifest first; others' are not touched. */
    @Synchronized
    fun deleteOwn() {
        for (name in store.list(path(device, "")).sortedByDescending { it.endsWith("/$MANIFEST") }) store.delete(name)
        published = newPublished()
        savePublished()
    }

    /**
     * The user removes another device from the sync: its folder is deleted from the cloud. The manifest goes last: cut off, the device stays in
     * the list and can be removed again. If it is alive, it notices the loss ([forgetLost]) and sends its copy anew.
     */
    @Synchronized
    fun removeDevice(id: String) {
        if (id == device || id !in remotes) return
        for (name in store.list(path(id, "")).sortedBy { it.endsWith("/$MANIFEST") }) store.delete(name)
        remotes.remove(id)
        devices = devices.filter { it.id != id }
    }

    companion object {
        private const val MANIFEST = "manifest"
        const val COMMON = "common.json"
        const val PUBLISHED = "published.json"
        const val MAIN = "sync-p.json"
        const val HISTORY = "sync-h.json"
        private const val HISTORY_MAX = com.lokal.browser.data.History.MAX
        private const val LIST_EVERY = 15 * 60_000L
        /** How long changes of the history and tabs wait. */
        const val QUIET_MS = 5 * 60_000L
        private const val PACK = 6 * 1024 * 1024
        private const val PACKS_IN_MEMORY = 16L * 1024 * 1024
        private const val MASS = 20
        private const val COMMIT_TRIES = 20

        private val FILE_DIRS = listOf("icons", "bookmark-icons", "tab-icons", "tablo")
        private val TABLO = setOf("tablo/settings.json", "tablo/wallpaper")
        private val BLOB = Regex("b:([0-9a-f]{40})")

        fun hashOf(value: String?): String? = value?.let { BLOB.find(it)?.groupValues?.get(1) }

        /** The name comes from the cloud: only the folders of the protocol, and never out of them. */
        fun isKnownFile(path: String): Boolean = FolderFiles.isSafePath(path) && !FolderFiles.isTemporary(path) && ".." !in path &&
            (path in TABLO || (path.substringBefore('/') in FILE_DIRS && '/' in path && !path.startsWith("tablo/")))
    }
}

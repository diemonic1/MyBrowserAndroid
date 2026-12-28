package com.lokal.browser.ext

import com.lokal.browser.data.FolderFiles
import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.objects
import com.lokal.browser.data.stringOrNull
import com.lokal.browser.sync.JsonError
import com.lokal.browser.sync.JsonText
import com.lokal.browser.sync.SyncEngine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.zip.ZipInputStream

/** What the shared list (`ext/<id>`, SYNC.md, 5.1) says of an extension. [key], [hash] — of an own one: its public key and the hash of its zip. */
class SharedExtension(val id: String, val fromStore: Boolean, val key: String?, val hash: String?) {
    companion object {
        /** The most a png in the list may take. */
        const val ICON_BYTES = 8 * 1024

        /** The name to show; null — an old version of the browser has added it. */
        fun nameIn(record: String): String? = field(record, "n")?.replace(Regex("\\s+"), " ")?.trim()?.take(100)?.ifEmpty { null }

        /** The png as it came, not checked yet. */
        fun iconIn(record: String): ByteArray? = field(record, "i")?.takeIf { it.length <= ICON_BYTES * 2 }?.let { try { Base64.getDecoder().decode(it) } catch (_: IllegalArgumentException) { null } }

        private fun field(record: String, name: String): String? = try { JsonText.string(JsonText.fields(record)[name]) } catch (_: JsonError) { null }

        /** Only adds what isn't there: devices would rewrite each other's names in turn otherwise (SYNC.md, 5.1). */
        fun describe(record: String, name: String, icon: ByteArray?): String {
            val f = try { JsonText.fields(record) } catch (_: JsonError) { return record }
            if ("n" !in f && name.isNotBlank()) f["n"] = JsonText.quote(name)
            if ("i" !in f && icon != null && icon.size <= ICON_BYTES) f["i"] = JsonText.quote(Base64.getEncoder().encodeToString(icon))
            return JsonText.of(f.toList())
        }

        /** Null — this version can't install such a one. */
        fun parse(id: String, value: String): SharedExtension? {
            if (!ExtensionId.isValid(id)) return null
            val o = try { JsonText.fields(value) } catch (_: JsonError) { return null }
            val key = JsonText.string(o["k"])
            return when (JsonText.string(o["s"])) {
                "Store" -> SharedExtension(id, true, null, null)
                // The id must follow from the key, otherwise one extension could pass for another.
                "Unpacked" -> SyncEngine.hashOf(o["h"])?.takeIf { ExtensionId.ofKey(key) == id }?.let { SharedExtension(id, false, key, it) }
                else -> null
            }
        }
    }
}

/** An extension on this phone. [stamp] is new with every installation: by it closed profiles learn that their old data are of no use. */
data class InstalledExtension(val id: String, val fromStore: Boolean, val version: String, val stamp: String, val file: String, val hash: String?)

/**
 * Extensions of the whole phone (files/data/extensions/): packages and the list shared by the sync. What came in the list isn't installed by
 * itself: the user does it with a button. Thread-safe; tested in ExtPackageTest.
 */
class ExtensionLibrary(private val root: File, forgetSync: () -> Unit, private val now: () -> Long = System::currentTimeMillis) {
    private val files = FolderFiles(root)
    // Lost here — not deleted from other devices.
    private val store = JsonStore(files, "library.json", onBroken = forgetSync)

    @Volatile var installed: List<InstalledExtension> = emptyList()
        private set
    /** Id → the record as it came: it is passed on untouched. */
    @Volatile var known: Map<String, String> = emptyMap()
        private set
    /** When the store was last asked about updates. */
    @Volatile var checkedAt = 0L
        private set

    init {
        val o = store.read()
        installed = o.optJSONArray("Items").objects().mapNotNull {
            val id = it.optString("Id")
            val file = it.optString("File")
            if (!ExtensionId.isValid(id) || !FolderFiles.isSafePath(file) || !File(root, file).isFile) null
            else InstalledExtension(id, it.optBoolean("Store"), it.optString("Version"), it.optString("Stamp"), file, it.stringOrNull("Hash"))
        }
        known = o.optJSONObject("Known")?.let { k -> k.keys().asSequence().toList().associateWith { k.optString(it) } }.orEmpty()
        checkedAt = o.optLong("CheckedAt")
        // What a break in the middle of an update has left.
        val used = installed.map { it.file }.toSet()
        for (path in files.list("")) if (path.endsWith(".zip") && path !in used) files.delete(path)
    }

    fun packageOf(e: InstalledExtension) = File(root, e.file)

    @Synchronized
    private fun write(items: List<InstalledExtension> = installed, known: Map<String, String> = this.known, checkedAt: Long = this.checkedAt) {
        val list = JSONArray()
        for (e in items) list.put(JSONObject().put("Id", e.id).put("Store", e.fromStore).put("Version", e.version).put("Stamp", e.stamp).put("File", e.file).putOpt("Hash", e.hash))
        store.write(JSONObject().put("Items", list).put("Known", JSONObject(known)).put("CheckedAt", checkedAt))
        this.installed = items
        this.known = known
        this.checkedAt = checkedAt
    }

    /** [zip] — already checked, it is moved here. An update keeps the data of the profiles. The former package may still be open: [deleteOld]. */
    @Synchronized
    fun install(id: String, fromStore: Boolean, version: String, hash: String?, zip: File): InstalledExtension {
        require(ExtensionId.isValid(id))
        val old = installed.firstOrNull { it.id == id }
        var time = now()
        while (File(root, "$id-$time.zip").exists() || old?.stamp == "$time") time++
        val new = InstalledExtension(id, fromStore, version, old?.stamp ?: "$time", "$id-$time.zip", hash)
        root.mkdirs()
        if (!zip.renameTo(packageOf(new))) { zip.copyTo(packageOf(new)); zip.delete() }
        write(installed.filter { it.id != id } + new, if (id in known || !fromStore) known else known + (id to STORE_RECORD))
        return new
    }

    @Synchronized
    fun uninstall(id: String, everywhere: Boolean) {
        val old = installed.firstOrNull { it.id == id }
        write(installed.filter { it.id != id }, if (everywhere) known - id else known)
        old?.let(::deleteOld)
    }

    fun deleteOld(e: InstalledExtension) { if (installed.none { it.file == e.file }) files.delete(e.file) }

    /** Tells other devices how the extension looks; false — they know already. */
    @Synchronized
    fun describe(id: String, name: String, icon: ByteArray?): Boolean {
        val old = known[id] ?: return false
        val new = SharedExtension.describe(old, name, icon)
        if (JsonText.same(old, new)) return false
        write(known = known + (id to new))
        return true
    }

    fun checked() = write(checkedAt = now())

    // ───────────────────────────── the sync ─────────────────────────────

    fun capture(): Map<String, String> = known.mapKeys { KEY + it.key }

    /** Null — deleted everywhere; returned are those that have to go from here: they may be running. */
    @Synchronized
    fun apply(changes: Map<String, String?>): Set<String> {
        val mine = changes.filterKeys { it.startsWith(KEY) }.mapKeys { it.key.removePrefix(KEY) }
        if (mine.isEmpty()) return emptySet()
        val gone = mine.filterValues { it == null }.keys
        write(known = known - gone + mine.mapNotNull { (id, v) -> v?.let { id to it } })
        return gone.filterTo(HashSet()) { id -> installed.any { it.id == id } }
    }

    companion object {
        const val KEY = "ext/"
        private const val STORE_RECORD = "{\"s\":\"Store\"}"
    }
}

/**
 * What a profile knows of an extension: `extensions.json` in its files, on this phone only. [seeded] — data of other devices were already looked
 * for. [incognito] — the user lets it work in incognito too.
 */
data class ProfileExtension(val enabled: Boolean, val stamp: String, val version: String, val seeded: Boolean = false, val incognito: Boolean = false) {
    companion object {
        const val FILE = "extensions.json"

        fun toJson(all: Map<String, ProfileExtension>): JSONObject = JSONObject().put("Items", JSONObject().also { o ->
            for ((id, e) in all) o.put(id, JSONObject().put("Enabled", e.enabled).put("Stamp", e.stamp).put("Version", e.version).put("Seeded", e.seeded).put("Incognito", e.incognito))
        })

        fun fromJson(o: JSONObject): Map<String, ProfileExtension> {
            val items = o.optJSONObject("Items") ?: return emptyMap()
            return items.keys().asSequence().filter(ExtensionId::isValid).mapNotNull { id ->
                items.optJSONObject(id)?.let { id to ProfileExtension(it.optBoolean("Enabled"), it.optString("Stamp"), it.optString("Version"), it.optBoolean("Seeded"), it.optBoolean("Incognito")) }
            }.toMap()
        }

        private val AREAS = mapOf("Local Extension Settings" to "local", "Sync Extension Settings" to "sync")

        /** Data of an extension in a zip of another device (SYNC.md, 5.4): area → its records. */
        fun readShared(zip: ByteArray): Map<String, Map<String, String>> {
            val found = HashMap<String, HashMap<String, ByteArray>>()
            var left = 64 * 1024 * 1024
            ZipInputStream(zip.inputStream()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val area = AREAS[e.name.substringBefore('/')]
                    if (area == null || e.isDirectory) continue
                    val data = with(ExtPackage) { z.limited(left, e.name) }
                    left -= data.size
                    found.getOrPut(area) { HashMap() }[e.name.substringAfterLast('/')] = data
                }
            }
            return found.mapValues { ExtStorage.fromLevelDb(LevelDb.read(it.value)) }.filterValues { it.isNotEmpty() }
        }
    }
}

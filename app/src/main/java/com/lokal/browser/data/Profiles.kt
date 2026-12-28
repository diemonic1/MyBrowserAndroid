package com.lokal.browser.data

import com.lokal.browser.l10n.L
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

/** Keys of a profile with a password: the sync record `pcrypto/<id>` (SYNC.md, 3.4 and 5.1). */
data class ProfileCrypto(val salt: String, val iterations: Int, val wrappedPrivateKey: String, val publicKey: String) {
    fun toJson(): JSONObject = JSONObject()
        .put("Salt", salt).put("Iterations", iterations).put("WrappedPrivateKey", wrappedPrivateKey).put("PublicKey", publicKey)

    companion object {
        fun fromJson(o: JSONObject) =
            ProfileCrypto(o.optString("Salt"), o.optInt("Iterations"), o.optString("WrappedPrivateKey"), o.optString("PublicKey"))
    }
}

/** A profile: only what may lie open. Everything else is in its folder `profiles/<id>`. */
data class ProfileInfo(
    val id: String,
    /** As it is in the file and in the cloud. On the screen — [name]. */
    val storedName: String,
    /** PC only (`b` of `profile/<id>`), kept to pass it on. */
    val notifyInBackground: Boolean = false,
    /** ISO 8601, UTC. */
    val createdUtc: String = Instant.now().toString(),
    val crypto: ProfileCrypto? = null,
    /** `#RRGGBB` the user has chosen, the sync record `pcolor/<id>`; null — [ProfileColor.default]. */
    val color: String? = null,
    /** The user has typed this name for the main profile, though it is one of the default ones ([MainName]). */
    val typedName: String? = null,
) {
    /** What to show. A name typed by the user goes through [MainName.rename]. */
    val name: String get() = MainName.shown(this)
    val isDefault: Boolean get() = id == DEFAULT_ID
    val hasPassword: Boolean get() = crypto != null

    /** The sync record `profile/<id>`. */
    fun toSync(): JSONObject = JSONObject().put("n", storedName).put("b", notifyInBackground).put("c", createdUtc)

    companion object {
        const val DEFAULT_ID = "default"
        private val ID = Regex("[A-Za-z0-9_-]{1,64}")

        /** An id comes from the cloud and becomes a folder name. */
        fun isValidId(id: String): Boolean = ID.matches(id)

        /** As the PC makes them. */
        fun newId(): String = UUID.randomUUID().toString().replace("-", "")
    }
}

/** `profiles.json`. */
data class Profiles(
    /** The default profile is always there, comes first and has no password. */
    val items: List<ProfileInfo>,
    /** The last open one without a password: it is opened at the start. */
    val last: String = ProfileInfo.DEFAULT_ID,
    /** Deleted ones whose cookies are still in the WebView: they can be deleted only at the next start. An incognito session is here from its beginning. */
    val deleted: Set<String> = emptySet(),
    /** Of incognito sessions in [deleted]: where the WebView keeps them (profiles/WebFolders). */
    val folders: Map<String, String> = emptyMap(),
    /** Of ordinary ones created so recently that the WebView may not have written them down yet: where it keeps them. Only this phone's. */
    val fresh: Map<String, String> = emptyMap(),
) {
    fun of(id: String): ProfileInfo? = items.firstOrNull { it.id == id }

    /** Of [deleted] — those that may really go: whatever the file says, never one that is in use. */
    val deletable: Set<String> get() = deleted.filterTo(LinkedHashSet()) { it != ProfileInfo.DEFAULT_ID && of(it) == null }

    /** A folder has one owner: whoever was given it earlier doesn't have it any more, or deleting them would take it away from [id]. */
    fun keptIn(id: String, folder: String): Profiles {
        val others = copy(folders = folders.filterValues { it != folder }, fresh = fresh.filterValues { it != folder })
        return when {
            id in deleted -> others.copy(folders = others.folders + (id to folder))
            id != ProfileInfo.DEFAULT_ID && of(id) != null -> others.copy(fresh = others.fresh + (id to folder))
            else -> this
        }
    }

    /** Nothing of them is left. */
    fun forget(ids: Set<String>): Profiles = copy(deleted = deleted - ids, folders = folders - ids)

    /** What to open when nothing is chosen. */
    val first: ProfileInfo get() = of(last)?.takeIf { !it.hasPassword } ?: items.first()

    fun change(id: String, update: (ProfileInfo) -> ProfileInfo): Profiles = copy(items = items.map { if (it.id == id) update(it) else it })

    fun without(id: String): Profiles = if (id == ProfileInfo.DEFAULT_ID) this else copy(
        items = items.filter { it.id != id }, deleted = deleted + id,
        folders = folders + fresh.filterKeys { it == id }, fresh = fresh - id,
    )

    fun toJson(): JSONObject = JSONObject().put("Items", JSONArray(items.map {
        JSONObject().put("Id", it.id).put("Name", it.storedName).putOpt("TypedName", it.typedName).put("NotifyInBackground", it.notifyInBackground)
            .put("CreatedUtc", it.createdUtc).putOpt("Color", it.color).putOpt("Crypto", it.crypto?.toJson())
    })).put("Last", last).put("Deleted", JSONArray(deleted)).apply { if (folders.isNotEmpty()) put("Folders", JSONObject(folders)); if (fresh.isNotEmpty()) put("Fresh", JSONObject(fresh)) }

    companion object {
        const val FILE = "profiles.json"

        fun fromJson(o: JSONObject): Profiles {
            val read = o.optJSONArray("Items").objects().filter { ProfileInfo.isValidId(it.optString("Id")) }.map {
                ProfileInfo(
                    it.getString("Id"), it.optString("Name"), it.optBoolean("NotifyInBackground"),
                    it.stringOrNull("CreatedUtc") ?: Instant.EPOCH.toString(), it.optJSONObject("Crypto")?.let(ProfileCrypto::fromJson),
                    ProfileColor.normal(it.stringOrNull("Color")), it.stringOrNull("TypedName"),
                )
            }.distinctBy { it.id }
            val default = read.firstOrNull { it.isDefault }?.copy(crypto = null) ?: ProfileInfo(ProfileInfo.DEFAULT_ID, MainName.first(L.t("profiles.default_name")))
            val deleted = o.optJSONArray("Deleted").strings()
                .filter { ProfileInfo.isValidId(it) && it != ProfileInfo.DEFAULT_ID }.toSet()
            fun places(key: String, of: Set<String>) = o.optJSONObject(key)?.let { f -> f.keys().asSequence().filter { it in of }.associateWith(f::getString) }.orEmpty()
            return Profiles(listOf(default) + read.filterNot { it.isDefault }, o.stringOrNull("Last") ?: ProfileInfo.DEFAULT_ID, deleted,
                places("Folders", deleted), places("Fresh", read.map { it.id }.toSet() - ProfileInfo.DEFAULT_ID))
        }
    }
}

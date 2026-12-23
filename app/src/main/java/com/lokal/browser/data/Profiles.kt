package com.lokal.browser.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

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
    val name: String,
    /** PC only (`b` of `profile/<id>`), kept to pass it on. */
    val notifyInBackground: Boolean = false,
    /** ISO 8601, UTC. */
    val createdUtc: String = Instant.now().toString(),
    val crypto: ProfileCrypto? = null,
) {
    val isDefault: Boolean get() = id == DEFAULT_ID
    val hasPassword: Boolean get() = crypto != null

    /** The sync record `profile/<id>`. */
    fun toSync(): JSONObject = JSONObject().put("n", name).put("b", notifyInBackground).put("c", createdUtc)

    companion object {
        const val DEFAULT_ID = "default"
        private val ID = Regex("[A-Za-z0-9_-]{1,64}")

        /** An id comes from the cloud and becomes a folder name. */
        fun isValidId(id: String): Boolean = ID.matches(id)
    }
}

object Profiles {
    const val FILE = "profiles.json"

    fun toJson(items: List<ProfileInfo>): JSONObject = JSONObject().put("Items", JSONArray(items.map {
        JSONObject().put("Id", it.id).put("Name", it.name).put("NotifyInBackground", it.notifyInBackground)
            .put("CreatedUtc", it.createdUtc).putOpt("Crypto", it.crypto?.toJson())
    }))

    /** The default profile is always there, comes first and has no password. */
    fun fromJson(o: JSONObject): List<ProfileInfo> {
        val read = o.optJSONArray("Items").objects().filter { ProfileInfo.isValidId(it.optString("Id")) }.map {
            ProfileInfo(
                it.getString("Id"), it.optString("Name"), it.optBoolean("NotifyInBackground"),
                it.stringOrNull("CreatedUtc") ?: Instant.EPOCH.toString(), it.optJSONObject("Crypto")?.let(ProfileCrypto::fromJson),
            )
        }.distinctBy { it.id }
        val default = read.firstOrNull { it.isDefault }?.copy(crypto = null) ?: ProfileInfo(ProfileInfo.DEFAULT_ID, "Основной")
        return listOf(default) + read.filterNot { it.isDefault }
    }
}

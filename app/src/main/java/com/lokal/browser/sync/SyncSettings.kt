package com.lokal.browser.sync

import com.lokal.browser.data.JsonStore
import com.lokal.browser.data.ProfileFiles
import com.lokal.browser.data.stringOrNull
import org.json.JSONObject
import java.security.SecureRandom

/** Closes what must not lie open on the phone; the key never leaves it ([KeystoreBox]). */
interface SecretBox {
    fun seal(text: String): String
    /** Null — closed with another key: the data came from another phone, or the key is gone. */
    fun open(sealed: String): String?
}

/** Where to connect to and as whom (`data/sync/settings.json`; PC Core/Sync/SyncSettings.cs). Never synced itself. */
data class SyncSettings(
    val enabled: Boolean = false,
    val endpoint: String = "https://s3.cloud.ru",
    val region: String = "ru-central-1",
    /** Only Cloud.ru has it. */
    val tenantId: String = "",
    val bucket: String = "",
    val folder: String = TEST_FOLDER,
    val keyId: String = "",
    /** Sealed. */
    val secret: String? = null,
    /** Sealed. */
    val password: String? = null,
    /** The name of this phone's folder in the cloud. */
    val deviceId: String = "",
    val deviceName: String = "",
    /** The id, sealed: a copy of the data on another phone must not write into the folder of this one. */
    val deviceCheck: String? = null,
) {
    fun connection(box: SecretBox, allowLocal: Boolean) = SyncConnection(
        endpoint, region, tenantId, bucket, folder, keyId, secret?.let(box::open).orEmpty(), password?.let(box::open).orEmpty(), allowLocal,
    )

    val isTestFolder: Boolean get() = folder.trim().trim('/') == TEST_FOLDER

    fun toJson(): JSONObject = JSONObject()
        .put("Enabled", enabled).put("Endpoint", endpoint).put("Region", region).put("TenantId", tenantId).put("Bucket", bucket).put("Folder", folder)
        .put("KeyId", keyId).putOpt("Secret", secret).putOpt("Password", password)
        .put("DeviceId", deviceId).put("DeviceName", deviceName).putOpt("DeviceCheck", deviceCheck)

    companion object {
        const val FILE = "settings.json"
        /** Offered first: the user's own data on other devices are not in it. */
        const val TEST_FOLDER = "mybrowser-test"
        /** What the PC offers. */
        const val WORK_FOLDER = "mybrowser"

        fun store(files: ProfileFiles) = JsonStore(files, FILE)

        /** Whether there is anything to start: without the sync nothing at all is done, not even with the keys. */
        fun isEnabled(o: JSONObject) = o.optBoolean("Enabled")

        fun load(o: JSONObject, box: SecretBox, deviceName: String): SyncSettings {
            val d = SyncSettings()
            val s = SyncSettings(
                isEnabled(o), o.stringOrNull("Endpoint") ?: d.endpoint, o.stringOrNull("Region") ?: d.region, o.optString("TenantId"), o.optString("Bucket"),
                o.stringOrNull("Folder") ?: d.folder, o.optString("KeyId"), o.stringOrNull("Secret"), o.stringOrNull("Password"),
                o.optString("DeviceId"), o.optString("DeviceName"), o.stringOrNull("DeviceCheck"),
            )
            if (s.deviceId.isNotEmpty() && s.deviceCheck?.let(box::open) == s.deviceId) return s
            // A new device, or the data came from another phone: its own folder in the cloud, and the keys are entered anew.
            val id = ByteArray(6).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
            return s.copy(enabled = false, secret = null, password = null, deviceId = id, deviceName = deviceName, deviceCheck = box.seal(id))
        }
    }
}

package com.lokal.browser.sync

import java.net.URI
import java.net.URISyntaxException

/** Where the user's storage is and what opens it (SYNC.md, 2). Not a data class: its text must not show the secrets. */
class SyncConnection(
    endpoint: String, region: String,
    /** Only Cloud.ru has it: the first half of the access key. */
    tenantId: String,
    bucket: String, folder: String, keyId: String, secret: String, private val password: String,
) {
    val endpoint = endpoint.trim()
    val region = region.trim()
    val bucket = bucket.trim()
    val folder = folder.trim().trim('/')
    private val secret = secret.trim()

    val accessKey: String = if (tenantId.isBlank() || ':' in keyId) keyId.trim() else "${tenantId.trim()}:${keyId.trim()}"

    /** What is missing, for the user; null — everything is there. */
    fun problem(): String? {
        val address = try { URI(endpoint) } catch (_: URISyntaxException) { null }
        return when {
            !"https".equals(address?.scheme, ignoreCase = true) || address?.host == null -> "Адрес хранилища должен начинаться с https://."
            region.isEmpty() -> "Укажите регион."
            bucket.isEmpty() -> "Укажите название бакета."
            accessKey.isEmpty() || accessKey.endsWith(":") -> "Укажите Key ID."
            secret.isEmpty() -> "Укажите Key Secret."
            password.length < 8 -> "Придумайте пароль синхронизации — не короче 8 символов."
            else -> null
        }
    }

    /** Slow: not on the main thread, once. */
    fun deriveKey(): ByteArray = SyncCrypto.deriveKey(password, bucket, folder)

    fun store(isCancelled: () -> Boolean = { false }) = S3Client(endpoint, region, bucket, accessKey, secret, isCancelled = isCancelled)
}

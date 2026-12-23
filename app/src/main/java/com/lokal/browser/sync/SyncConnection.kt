package com.lokal.browser.sync

import java.net.URI
import java.net.URISyntaxException

/** Where the user's storage is and what opens it (SYNC.md, 2). Not a data class: its text must not show the secrets. */
class SyncConnection(
    endpoint: String, region: String,
    /** Only Cloud.ru has it: the first half of the access key. */
    tenantId: String,
    bucket: String, folder: String, keyId: String, secret: String, private val password: String,
    /** Only for checks of a debug build: a storage on the computer at hand, `http://127.0.0.1`. */
    private val allowLocal: Boolean = false,
) {
    val endpoint = endpoint.trim()
    val region = region.trim()
    val bucket = bucket.trim()
    val folder = folder.trim().trim('/')
    private val secret = secret.trim()

    val accessKey: String = if (tenantId.isBlank() || ':' in keyId) keyId.trim() else "${tenantId.trim()}:${keyId.trim()}"

    /** Keys and data go only over https. */
    private val isSafe: Boolean get() {
        val address = try { URI(endpoint) } catch (_: URISyntaxException) { return false }
        return address.host != null && ("https".equals(address.scheme, ignoreCase = true) || allowLocal && "http".equals(address.scheme, ignoreCase = true) && address.host in LOCAL)
    }

    /** What is missing, for the user; null — everything is there. */
    fun problem(): String? {
        return when {
            !isSafe -> NOT_SAFE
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

    /** The same cloud whatever the keys and the password are. */
    val place: String get() = SyncCrypto.hash("${endpoint.trimEnd('/').lowercase()}|$bucket|$folder".toByteArray())

    /** Not every way here has asked for [problem] first, so the address is checked again. */
    fun store(onRequest: (String) -> Unit = {}, isCancelled: () -> Boolean = { false }): S3Client {
        if (!isSafe) throw SyncException(NOT_SAFE)
        return S3Client(endpoint, region, bucket, accessKey, secret, isCancelled = isCancelled, onRequest = onRequest)
    }

    private companion object {
        val LOCAL = setOf("127.0.0.1", "localhost")
        const val NOT_SAFE = "Адрес хранилища должен начинаться с https://."
    }
}

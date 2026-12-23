package com.lokal.browser.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES with a key that lives in the Android Keystore: the file with the settings is of no use without this very phone. Not for the main thread. */
object KeystoreBox : SecretBox {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "sync"
    private const val NONCE = 12

    private fun key(): SecretKey? = (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey)

    @Synchronized
    private fun keyOrNew(): SecretKey = key() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        generateKey()
    }

    override fun seal(text: String): String = guarded {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, keyOrNew()) }
        Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()))
    }

    override fun open(sealed: String): String? = guarded {
        val data = try { Base64.getDecoder().decode(sealed) } catch (_: IllegalArgumentException) { return null }
        if (data.size <= NONCE) return null
        val key = key() ?: return null
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, NONCE)) }
            String(cipher.doFinal(data, NONCE, data.size - NONCE))
        } catch (_: AEADBadTagException) {
            null
        } catch (_: KeyPermanentlyInvalidatedException) {
            null
        }
    }

    /** Anything else is a trouble of the moment: it must not look like a lost key. */
    private inline fun <T> guarded(action: () -> T): T = try {
        action()
    } catch (e: GeneralSecurityException) {
        throw IOException("Android Keystore: ${e.javaClass.simpleName}")
    } catch (e: ProviderException) {
        throw IOException("Android Keystore: ${e.javaClass.simpleName}")
    }
}

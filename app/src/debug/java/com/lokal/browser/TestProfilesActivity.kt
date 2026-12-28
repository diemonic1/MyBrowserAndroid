package com.lokal.browser

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileCrypto
import com.lokal.browser.profiles.ProfileVault
import com.lokal.browser.ui.Avatars
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.concurrent.thread

/**
 * Checks of profiles over adb, answers — `adb logcat -d -s MBCheck`. `--es vectors sync-vectors.json` — the PC's example of a profile with a
 * password, on Android's own cryptography; `--es avatar test.png` — a picture for the open profile, as if just chosen;
 * `--ez key true` — the key from a password and its speed. Files — in the app's `cache/`.
 */
class TestProfilesActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
        fun file(name: String?) = name?.let { File(cacheDir, File(it).name) }
        file(intent.getStringExtra("avatar"))?.let { Avatars.choose(AppData.profile.id, Uri.fromFile(it)) }
        file(intent.getStringExtra("vectors"))?.let { thread { vectors(it) } }
        if (intent.getBooleanExtra("key", false)) thread { key() }
    }

    /** The key from a password: ours against Android's. */
    private fun key() = repeat(3) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val start = SystemClock.elapsedRealtime()
        val own = ProfileVault.derive("проба$it", salt, 600_000)
        val done = SystemClock.elapsedRealtime()
        val same = own.contentEquals(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec("проба$it".toCharArray(), salt, 600_000, 256)).encoded)
        Log.i("MBCheck", "key from a password: $same, ${done - start} ms, Android's own ${SystemClock.elapsedRealtime() - done} ms")
    }

    private fun vectors(file: File) {
        val v = JSONObject(file.readText()).getJSONObject("passwordProfile")
        val crypto = ProfileCrypto.fromJson(v.getJSONObject("crypto"))
        val start = SystemClock.elapsedRealtime()
        val key = ProfileVault.unlock(crypto, v.getString("password"))
        val unlocked = SystemClock.elapsedRealtime()
        val same = key != null && MessageDigest.getInstance("SHA-256").digest(key).joinToString("") { "%02x".format(it) } == v.getString("privateKeyPkcs8Sha256Hex")
        val data = ByteArray(3_000_000) { it.toByte() }
        val sealed = ProfileVault.pack(mapOf("a" to data), crypto.publicKey)
        val packed = SystemClock.elapsedRealtime()
        val back = key != null && ProfileVault.unpack(sealed, key)["a"].contentEquals(data)
        Log.i("MBCheck", "key: $same in ${unlocked - start} ms; 3 MB: $back, there ${packed - unlocked} ms, back ${SystemClock.elapsedRealtime() - packed} ms")
    }
}

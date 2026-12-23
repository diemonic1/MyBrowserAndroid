package com.lokal.browser.web

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.content.ContextCompat
import com.lokal.browser.BrowserApp

/** Android's own windows with an answer: permissions, choosing a file, the camera. One of each kind at a time. */
object SystemAsk {
    private var permissionsWindow: ActivityResultLauncher<Array<String>>? = null
    private var window: ActivityResultLauncher<Intent>? = null
    private var onPermissions: ((Boolean) -> Unit)? = null
    private var onResult: ((ActivityResult?) -> Unit)? = null

    val waiting: Boolean get() = onPermissions != null || onResult != null

    /** From `onCreate`: the answer to a window opened by the previous activity comes to the new one. */
    fun attach(activity: ComponentActivity) {
        permissionsWindow = activity.registerForActivityResult(RequestMultiplePermissions()) { given ->
            val done = onPermissions
            onPermissions = null
            // The approximate location instead of the exact one is an answer too.
            done?.invoke(given.isNotEmpty() && given.values.any { it })
        }
        window = activity.registerForActivityResult(StartActivityForResult()) { result ->
            val done = onResult
            onResult = null
            done?.invoke(result.takeIf { it.resultCode == Activity.RESULT_OK })
        }
    }

    fun has(permission: String) = ContextCompat.checkSelfPermission(BrowserApp.instance, permission) == PackageManager.PERMISSION_GRANTED

    /** [names] are asked together and mean one thing: any of them is enough. */
    fun permission(vararg names: String, done: (Boolean) -> Unit) {
        val launcher = permissionsWindow
        when {
            names.any(::has) -> done(true)
            launcher == null || onPermissions != null -> done(false)
            else -> {
                onPermissions = done
                launcher.launch(arrayOf(*names))
            }
        }
    }

    /** Null — cancelled, or there is no app for it (then [onNoApp] first). */
    fun open(intent: Intent, onNoApp: () -> Unit = {}, done: (ActivityResult?) -> Unit) {
        val launcher = window
        if (launcher == null || onResult != null) return done(null)
        onResult = done
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            onResult = null
            onNoApp()
            done(null)
        } catch (_: SecurityException) {
            onResult = null
            onNoApp()
            done(null)
        }
    }
}

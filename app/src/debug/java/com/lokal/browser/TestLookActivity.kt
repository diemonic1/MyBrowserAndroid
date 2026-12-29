package com.lokal.browser

import android.app.Activity
import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle

/**
 * `adb shell am start -n com.diemonic.myBrowser/com.lokal.browser.TestLookActivity --ez wide true --ef font 1.6`: the browser's window on its side and with big
 * letters, while the phone's own settings stay as they are. Without `wide` — upright. As it was — after a restart of the app.
 */
class TestLookActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (look == null) look = Look().also(application::registerActivityLifecycleCallbacks)
        look?.wide = intent.getBooleanExtra("wide", false)
        look?.font = intent.getFloatExtra("font", application.resources.configuration.fontScale)
        finish()
    }

    private class Look : Application.ActivityLifecycleCallbacks {
        var wide = false
        var font = 1f

        override fun onActivityResumed(activity: Activity) {
            if (activity !is MainActivity) return
            activity.requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            // The turn brings its own configuration, so a bit later.
            activity.window.decorView.postDelayed({
                val c = Configuration(activity.resources.configuration).apply { fontScale = font }
                @Suppress("DEPRECATION")
                activity.resources.updateConfiguration(c, activity.resources.displayMetrics)
                activity.window.decorView.dispatchConfigurationChanged(c)
            }, 700)
        }
        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private companion object {
        var look: Look? = null
    }
}

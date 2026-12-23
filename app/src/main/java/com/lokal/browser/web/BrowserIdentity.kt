package com.lokal.browser.web

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.CustomHeader
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.lokal.browser.BrowserApp

/**
 * How the browser introduces itself to sites (docs/PLAN.md, 1.14): like DuckDuckGo for Android, as an ordinary mobile
 * browser, without WebView marks, the phone model and the app's package name. Call before the first load.
 */
object BrowserIdentity {
    private const val WEBVIEW_BRAND = "Android WebView"
    private const val BRAND = "MyBrowser"
    private const val REQUESTED_WITH = "X-Requested-With"

    /** Also for the app's own requests: Android's standard one names the phone's model. */
    val userAgent: String by lazy { mobileUserAgent(WebSettings.getDefaultUserAgent(BrowserApp.instance)) }

    fun apply(web: WebView) {
        val settings = web.settings
        settings.userAgentString = userAgent
        applyBrands(settings)
        hidePackageName(web)
    }

    /** The real engine version, everything else is the same for all phones. */
    fun mobileUserAgent(webViewUserAgent: String): String {
        val major = Regex("Chrome/(\\d+)").find(webViewUserAgent)?.groupValues?.get(1) ?: return webViewUserAgent
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"
    }

    private fun applyBrands(settings: WebSettings) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
        try {
            val metadata = WebSettingsCompat.getUserAgentMetadata(settings)
            val brands = metadata.brandVersionList.map {
                if (it.brand == WEBVIEW_BRAND) UserAgentMetadata.BrandVersion.Builder(it).setBrand(BRAND).build() else it
            }
            WebSettingsCompat.setUserAgentMetadata(settings, UserAgentMetadata.Builder(metadata).setBrandVersionList(brands).build())
        } catch (_: UnsupportedOperationException) {
            // Some WebView versions claim the feature but can't return the metadata: the hints stay as they are.
        }
    }

    /**
     * WebView 159 no longer has REQUESTED_WITH_HEADER_ALLOW_LIST and sends the package name with every request.
     * An empty header set on the profile replaces it (checked on the phone); older versions have the allow list.
     */
    @Suppress("DEPRECATION")
    private fun hidePackageName(web: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.CUSTOM_REQUEST_HEADERS) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        ) {
            val profile = WebViewCompat.getProfile(web)
            if (!profile.hasCustomHeader(REQUESTED_WITH)) profile.addCustomHeader(CustomHeader(REQUESTED_WITH, "", setOf("*")))
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
        }
    }
}

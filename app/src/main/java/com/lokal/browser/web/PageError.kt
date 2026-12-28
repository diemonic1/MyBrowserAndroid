package com.lokal.browser.web

import android.net.http.SslError
import android.webkit.WebViewClient
import com.lokal.browser.l10n.L

/** Why a page isn't shown, in words for the user. [url] — what was being opened. */
data class PageError(val url: String, val title: String, val text: String, val kind: Kind = Kind.Network) {
    enum class Kind { Network, Certificate, Crash }

    companion object {
        fun network(url: String, code: Int, description: String): PageError {
            val site = shortAddress(url)
            val (title, text) = when {
                "INTERNET_DISCONNECTED" in description -> L.t("page_error.no_internet_title") to L.t("page_error.no_internet_text")
                "ADDRESS_CHANGED" in description || "NETWORK_CHANGED" in description -> L.t("page_error.network_changed_title") to L.t("page_error.network_changed_text")
                "TOO_MANY_REDIRECTS" in description || code == WebViewClient.ERROR_REDIRECT_LOOP ->
                    L.t("page_error.redirects_title") to L.t("page_error.redirects_text", "site" to site)
                code == WebViewClient.ERROR_HOST_LOOKUP -> L.t("page_error.not_found_title") to L.t("page_error.not_found_text", "site" to site)
                code == WebViewClient.ERROR_CONNECT -> L.t("page_error.no_connection_title") to L.t("page_error.no_connection_text", "site" to site)
                code == WebViewClient.ERROR_TIMEOUT -> L.t("page_error.timeout_title") to L.t("page_error.timeout_text", "site" to site)
                code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> L.t("page_error.no_secure_connection_title") to L.t("page_error.no_secure_connection_text", "site" to site)
                code == WebViewClient.ERROR_UNSAFE_RESOURCE -> L.t("page_error.dangerous_title") to L.t("page_error.dangerous_text", "site" to site)
                else -> L.t("page_error.other_title") to L.t("page_error.other_text", "site" to site)
            }
            val name = Regex("ERR_[A-Z0-9_]+").find(description)?.value
            return PageError(url, title, if (name == null) text else "$text\n\n$name")
        }

        fun certificate(url: String, primaryError: Int): PageError {
            val site = shortAddress(url)
            val why = when (primaryError) {
                SslError.SSL_EXPIRED -> L.t("page_error.certificate.expired", "site" to site)
                SslError.SSL_NOTYETVALID -> L.t("page_error.certificate.not_yet_valid", "site" to site)
                SslError.SSL_DATE_INVALID -> L.t("page_error.certificate.date_invalid", "site" to site)
                SslError.SSL_IDMISMATCH -> L.t("page_error.certificate.another_site", "site" to site)
                SslError.SSL_UNTRUSTED -> L.t("page_error.certificate.unknown_issuer", "site" to site)
                else -> L.t("page_error.certificate.other", "site" to site)
            }
            return PageError(
                url, L.t("page_error.certificate.title"),
                "$why " + L.t("page_error.certificate.warning"),
                Kind.Certificate,
            )
        }

        fun crash(url: String) = PageError(url, L.t("page_error.crash_title"), L.t("page_error.crash_text"), Kind.Crash)
    }
}

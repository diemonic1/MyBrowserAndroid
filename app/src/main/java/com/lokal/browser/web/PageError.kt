package com.lokal.browser.web

import android.net.http.SslError
import android.webkit.WebViewClient

/** Why a page isn't shown, in words for the user. [url] — what was being opened. */
data class PageError(val url: String, val title: String, val text: String, val kind: Kind = Kind.Network) {
    enum class Kind { Network, Certificate, Crash }

    companion object {
        fun network(url: String, code: Int, description: String): PageError {
            val site = shortAddress(url)
            val (title, text) = when {
                "INTERNET_DISCONNECTED" in description -> "Нет интернета" to "Проверьте Wi-Fi или мобильную сеть и обновите страницу."
                "ADDRESS_CHANGED" in description || "NETWORK_CHANGED" in description -> "Сеть переключилась" to "Обновите страницу."
                "TOO_MANY_REDIRECTS" in description || code == WebViewClient.ERROR_REDIRECT_LOOP ->
                    "Сайт перенаправляет по кругу" to "Страница $site без конца отправляет на другой адрес."
                code == WebViewClient.ERROR_HOST_LOOKUP -> "Сайт не найден" to "Нет сайта с адресом $site. Проверьте, нет ли опечатки и работает ли интернет."
                code == WebViewClient.ERROR_CONNECT -> "Сайт не отвечает" to "Не получилось соединиться с $site. Возможно, сайт временно не работает."
                code == WebViewClient.ERROR_TIMEOUT -> "Сайт отвечает слишком долго" to "Сайт $site не ответил вовремя. Попробуйте позже."
                code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "Нет защищённого соединения" to "Сайт $site не смог установить защищённое соединение."
                code == WebViewClient.ERROR_UNSAFE_RESOURCE -> "Опасный сайт" to "Google считает, что сайт $site может навредить: украсть пароли или установить вредоносную программу."
                else -> "Страница не открылась" to "Не получилось загрузить страницу с сайта $site."
            }
            val name = Regex("ERR_[A-Z0-9_]+").find(description)?.value
            return PageError(url, title, if (name == null) text else "$text\n\n$name")
        }

        fun certificate(url: String, primaryError: Int): PageError {
            val why = when (primaryError) {
                SslError.SSL_EXPIRED -> "срок действия его сертификата истёк"
                SslError.SSL_NOTYETVALID -> "его сертификат ещё не начал действовать (проверьте дату на телефоне)"
                SslError.SSL_DATE_INVALID -> "срок действия его сертификата истёк или на телефоне неверная дата"
                SslError.SSL_IDMISMATCH -> "его сертификат выдан другому сайту"
                SslError.SSL_UNTRUSTED -> "его сертификат выдан неизвестно кем"
                else -> "с его сертификатом что-то не так"
            }
            return PageError(
                url, "Соединение не защищено",
                "Сайт ${shortAddress(url)} не смог подтвердить, что он настоящий: $why. " +
                    "Кто-то может выдавать себя за этот сайт, чтобы украсть пароли и другие данные.",
                Kind.Certificate,
            )
        }

        fun crash(url: String) = PageError(url, "Страница закрылась из-за ошибки", "Обновите её. Другие вкладки не пострадали.", Kind.Crash)
    }
}

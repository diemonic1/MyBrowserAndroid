package com.lokal.browser.web

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lokal.browser.BrowserApp
import com.lokal.browser.l10n.L
import java.net.URISyntaxException
import java.net.URLDecoder

/** Links to other apps (`tel:`, `mailto:`, `tg:`, `intent:`): opened only after a question. */
object AppLinks {
    /** Never handed over: the phone's own files and other inside addresses. */
    private val BLOCKED = setOf("file", "content", "android.resource", "chrome", "about", "javascript", "data", "blob", "filesystem", "view-source", "chrome-extension")

    /** [intent] — what to start; [web] — open this address here instead, or when there is no app for it. */
    class Link(val intent: Intent?, val web: String?, val kind: Question.Kind.OpenApp)

    fun parse(address: String): Link? {
        val scheme = address.substringBefore(':').lowercase()
        if (scheme in BLOCKED) return null
        if (scheme != "intent") {
            // Only the number or the letter gets to the app, a call is started by the user.
            val action = if (scheme == "mailto") Intent.ACTION_SENDTO else Intent.ACTION_VIEW
            return Link(clean(Intent(action, Uri.parse(address))), null, question(address, null))
        }
        val intent = try { Intent.parseUri(address, Intent.URI_INTENT_SCHEME) } catch (_: URISyntaxException) { return null }
        val data = intent.dataString.orEmpty()
        if (data.substringBefore(':', "").lowercase() in BLOCKED || intent.`package` == BrowserApp.instance.packageName) return null
        // No address and no app: it would open a list of everything on the phone.
        if (data.isEmpty() && intent.`package` == null) return null
        val fallback = intent.getStringExtra("browser_fallback_url")?.takeIf(::isWebUrl)
        // An ordinary site for no app in particular: it is ours.
        if (isWebUrl(data) && intent.`package` == null) return Link(null, data, question(data, null))
        return Link(clean(intent), fallback ?: data.takeIf(::isWebUrl), question(data.ifEmpty { address }, intent.`package`))
    }

    /** A page must not choose which part of an app to start, nor give it rights. */
    private fun clean(intent: Intent) = intent.apply {
        component = null
        selector = null
        clipData = null
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
        addCategory(Intent.CATEGORY_BROWSABLE)
    }

    /** False — there is no app for it. */
    fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** What to ask; pure, tested in SiteRulesTest. */
    fun question(address: String, app: String?): Question.Kind.OpenApp {
        val scheme = address.substringBefore(':', "").lowercase()
        val rest = address.substringAfter(':').removePrefix("//").substringBefore('?')
        val to = runCatching { URLDecoder.decode(rest.replace("+", "%2B"), "UTF-8") }.getOrDefault(rest).filterNot { it.isISOControl() }.take(100)
        return when (scheme) {
            "tel" -> Question.Kind.OpenApp(L.t("app_link.call_title"), to, L.t("app_link.call"))
            "sms", "smsto" -> Question.Kind.OpenApp(L.t("app_link.message_title"), to, L.t("app_link.write"))
            "mailto" -> Question.Kind.OpenApp(L.t("app_link.mail_title"), to, L.t("app_link.write"))
            "geo" -> Question.Kind.OpenApp(L.t("app_link.map_title"), L.t("app_link.map_text"), L.t("common.open"))
            "market" -> Question.Kind.OpenApp(L.t("app_link.store_title"), L.t("app_link.store_text"), L.t("common.open"))
            else -> {
                val name = nameOf(scheme, app)
                Question.Kind.OpenApp(if (name != null) L.t("app_link.open_title", "app" to name) else L.t("app_link.open_other_title"), app ?: L.t("app_link.link_kind", "scheme" to scheme.take(40)), L.t("common.open"))
            }
        }
    }

    private fun nameOf(scheme: String, app: String?): String? {
        fun isApp(id: String) = app?.startsWith(id) == true
        return when {
            scheme == "tg" -> "Telegram"
            scheme == "whatsapp" -> "WhatsApp"
            scheme == "viber" -> "Viber"
            scheme == "vk" -> L.t("app_link.app.vkontakte")
            scheme == "steam" -> "Steam"
            scheme == "zoomus" -> "Zoom"
            scheme == "skype" -> "Skype"
            isApp("org.telegram") -> "Telegram"
            isApp("com.whatsapp") -> "WhatsApp"
            isApp("ru.yandex.yandexmaps") -> L.t("app_link.app.yandex_maps")
            isApp("com.google.android.apps.maps") -> L.t("app_link.app.google_maps")
            isApp("com.google.android.youtube") -> "YouTube"
            isApp("com.vkontakte") -> L.t("app_link.app.vkontakte")
            isApp("com.valvesoftware.android") -> "Steam"
            else -> null
        }
    }
}

package com.lokal.browser.ext

import com.lokal.browser.l10n.L

/** What an extension will be able to do, in plain words, before it is installed (PC PermissionText.cs). What doesn't work on the phone is left out. */
object PermissionText {
    private fun of(permission: String): String? = when (permission) {
        "tabs", "webNavigation" -> L.t("extensions.permission.tabs")
        "history" -> L.t("extensions.permission.history")
        "bookmarks" -> L.t("extensions.permission.bookmarks")
        "downloads" -> L.t("extensions.permission.downloads")
        "cookies" -> L.t("extensions.permission.cookies")
        "clipboardRead" -> L.t("extensions.permission.clipboard_read")
        "clipboardWrite" -> L.t("extensions.permission.clipboard_write")
        "notifications" -> L.t("extensions.permission.notifications")
        "declarativeNetRequest" -> L.t("extensions.permission.block_content")
        else -> null
    }

    fun describe(m: ExtManifest): List<String> {
        val hosts = (m.hosts + m.content.flatMap { it.rule.matches }).distinctBy { it.text }
        val sites = hosts.map { it.text.substringAfter("://").substringBefore('/').removePrefix("*.") }.distinct()
        return buildList {
            if (hosts.any { it.isEverywhere }) add(L.t("extensions.permission.all_sites"))
            else if (sites.size > 5) add(L.t("extensions.permission.sites_and_more", "sites" to (sites.take(5).joinToString()), "count" to (sites.size - 5)))
            else if (sites.isNotEmpty()) add(L.t("extensions.permission.sites", "sites" to sites.joinToString()))
            addAll(m.permissions.mapNotNull(::of).distinct())
        }
    }
}

package com.lokal.browser.ext

/** What an extension will be able to do, in plain words, before it is installed (PC PermissionText.cs). What doesn't work on the phone is left out. */
object PermissionText {
    private val KNOWN = mapOf(
        "tabs" to "Видеть адреса открытых вкладок", "webNavigation" to "Видеть адреса открытых вкладок",
        "history" to "Читать и изменять историю посещений", "bookmarks" to "Читать и изменять закладки", "downloads" to "Управлять загрузками",
        "cookies" to "Читать и изменять cookie сайтов", "clipboardRead" to "Читать буфер обмена", "clipboardWrite" to "Изменять буфер обмена",
        "notifications" to "Показывать уведомления", "declarativeNetRequest" to "Блокировать содержимое страниц",
    )

    fun describe(m: ExtManifest): List<String> {
        val hosts = (m.hosts + m.content.flatMap { it.rule.matches }).distinctBy { it.text }
        val sites = hosts.map { it.text.substringAfter("://").substringBefore('/').removePrefix("*.") }.distinct()
        return buildList {
            if (hosts.any { it.isEverywhere }) add("Читать и изменять данные на всех сайтах")
            else if (sites.isNotEmpty()) add("Читать и изменять данные на сайтах: " + sites.take(5).joinToString() + if (sites.size > 5) " и ещё ${sites.size - 5}" else "")
            addAll(m.permissions.mapNotNull(KNOWN::get).distinct())
        }
    }
}

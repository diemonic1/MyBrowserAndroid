package com.lokal.browser.sync

import java.util.Locale

/** What is said about the sync in words (PC SyncHub.cs, `MeasureAsync`). */
object SyncTexts {
    fun bytes(n: Long): String = if (n < 1024 * 1024) "${maxOf(1, n / 1024)} КБ" else "%.1f МБ".format(Locale.forLanguageTag("ru"), n / 1024.0 / 1024)

    /** [files] — by their names in the cloud, encrypted; [locked] — profiles that can't be read now. */
    fun size(files: Map<String, Long>, locked: List<String>): String {
        fun sum(match: (String) -> Boolean) = files.filterKeys { match(it.substringAfterLast('/')) }.values.sum()
        val history = sum { it.startsWith("h-") }
        val pictures = sum { it.startsWith("k-") || it.startsWith("b-") }
        val all = files.values.sum()
        return "Всего ${bytes(all)}: настройки, профили, закладки и вкладки — ${bytes(all - history - pictures)}, история — ${bytes(history)}, значки — ${bytes(pictures)}." +
            if (locked.isEmpty()) "" else " Без закрытых профилей с паролем: ${locked.joinToString(", ") { "«$it»" }} — они добавятся, когда вы их откроете."
    }

    fun connected(others: List<OtherDevice>): String =
        if (others.isEmpty()) "Связь есть. Других устройств в облаке пока нет."
        else "Связь есть, пароль подходит. Устройства в облаке: ${others.joinToString(", ") { "«${it.name}»" }}."
}

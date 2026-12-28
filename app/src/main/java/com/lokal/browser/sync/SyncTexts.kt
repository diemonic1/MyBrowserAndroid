package com.lokal.browser.sync

import com.lokal.browser.l10n.L


/** What is said about the sync in words (PC SyncHub.cs, `MeasureAsync`). */
object SyncTexts {
    fun bytes(n: Long): String = if (n < 1024 * 1024) L.t("size.kilobytes", "size" to maxOf(1, n / 1024)) else L.t("size.megabytes", "size" to L.number(n / 1024.0 / 1024, 1))

    /** [files] — by their names in the cloud, encrypted; [locked] — profiles that can't be read now. */
    fun size(files: Map<String, Long>, locked: List<String>): String {
        fun sum(match: (String) -> Boolean) = files.filterKeys { match(it.substringAfterLast('/')) }.values.sum()
        val history = sum { it.startsWith("h-") }
        val pictures = sum { it.startsWith("k-") || it.startsWith("b-") }
        val all = files.values.sum()
        return L.t("sync.size.total", "total" to bytes(all), "main" to bytes(all - history - pictures), "history" to bytes(history), "icons" to bytes(pictures)) +
            if (locked.isEmpty()) "" else " " + L.t("sync.size.without_locked", "names" to names(locked))
    }

    fun connected(others: List<OtherDevice>): String =
        if (others.isEmpty()) L.t("sync.connected.alone")
        else L.t("sync.connected.with_others", "names" to names(others.map { it.name }))

    private fun names(all: List<String>) = all.joinToString(", ") { L.t("common.quoted", "text" to it) }
}

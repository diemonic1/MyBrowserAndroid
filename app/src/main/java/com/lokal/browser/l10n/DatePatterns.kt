package com.lokal.browser.l10n

import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/** A pattern from a language file, made to fit the phone. Pure. */
object DatePatterns {
    /** 14:05 → 2:05 PM; [bare] — without AM and PM. */
    fun twelve(pattern: String, bare: Boolean = false): String {
        val hour = Regex("H{1,2}:mm(:ss)?").find(pattern) ?: return pattern
        return pattern.replaceRange(hour.range, "h:mm" + hour.groupValues[1] + if (bare) "" else " a")
    }

    /** English is one file for all, but 03/04 is read differently in different countries: day, month and year go as they do in [region]. */
    fun regional(pattern: String, region: Locale): String {
        val date = listOf("MM/dd/yyyy", "MM/dd").firstOrNull { it in pattern } ?: return pattern
        val own = try { DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, region) } catch (_: RuntimeException) { return pattern }
        val letters = own.replace(Regex("'[^']*'"), "")
        val order = letters.mapNotNull { when (it) { 'd' -> "dd"; 'M', 'L' -> "MM"; 'y', 'u' -> "yyyy"; else -> null } }.distinct()
        if (order.size != 3) return pattern
        val between = letters.firstOrNull { it in "./-" } ?: return pattern
        return pattern.replace(date, order.filter { it != "yyyy" || "yyyy" in date }.joinToString(between.toString()))
    }
}

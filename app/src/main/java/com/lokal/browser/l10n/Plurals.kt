package com.lokal.browser.l10n

import kotlin.math.abs

/** CLDR plural categories for whole numbers. Pure. */
object Plurals {
    val CATEGORIES = setOf("zero", "one", "two", "few", "many", "other")

    fun category(language: String, count: Long): String {
        val n = abs(count)
        val tens = n % 10
        val hundreds = n % 100
        return when (if (language.equals("pt-PT", ignoreCase = true)) "" else LanguageMatch.base(language)) {
            "ru", "uk", "be" -> slavic(n, "many")
            "sr", "hr", "bs" -> slavic(n, "other")
            "pl" -> if (n == 1L) "one" else if (tens in 2..4 && hundreds !in 12..14) "few" else "many"
            "cs", "sk" -> if (n == 1L) "one" else if (n in 2..4) "few" else "other"
            "sl" -> when (hundreds) { 1L -> "one"; 2L -> "two"; 3L, 4L -> "few"; else -> "other" }
            "lt" -> if (hundreds in 11..19 || tens == 0L) "other" else if (tens == 1L) "one" else "few"
            "lv" -> if (tens == 0L || hundreds in 11..19) "zero" else if (tens == 1L) "one" else "other"
            "ro" -> if (n == 1L) "one" else if (n == 0L || hundreds in 1..19) "few" else "other"
            "ar" -> when {
                n == 0L -> "zero"
                n == 1L -> "one"
                n == 2L -> "two"
                hundreds in 3..10 -> "few"
                hundreds in 11..99 -> "many"
                else -> "other"
            }
            "he" -> if (n == 1L) "one" else if (n == 2L) "two" else "other"
            "fr", "pt", "hy", "hi", "bn", "fa", "am", "gu", "kn", "zu" -> if (n <= 1) "one" else "other"
            "ja", "zh", "ko", "vi", "th", "id", "ms", "lo", "my", "km", "jv" -> "other"
            else -> if (n == 1L) "one" else "other"
        }
    }

    private fun slavic(n: Long, rest: String) = when {
        n % 100 in 11..14 -> rest
        n % 10 == 1L -> "one"
        n % 10 in 2..4 -> "few"
        else -> rest
    }
}

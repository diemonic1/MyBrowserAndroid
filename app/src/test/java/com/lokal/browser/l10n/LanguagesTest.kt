package com.lokal.browser.l10n

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** How the language is chosen and a text is found. On made-up files, whatever the real ones are. */
class LanguagesTest {
    private val problems = ArrayList<String>()
    private var system = listOf("ru-RU")
    private var changes = 0

    @After fun quiet() { L.onChange = {}; L.start(MadeUpTexts(emptyMap()), { emptyList() }) {} }

    private fun start(vararg files: Pair<String, String>, chosen: String? = null) = MadeUpTexts(files.toMap()).also {
        L.onChange = { changes++ }
        L.start(it, { system }) { p -> problems += p }
        L.choose(chosen)
    }

    @Test fun chosenThenEnglishThenRussianThenTheKey() {
        val files = start(
            "ru" to """{"@language":"Русский","a":"ru a","b":"ru b","c":"ru c"}""",
            "en" to """{"@language":"English","a":"en a","b":"en b"}""",
            "de" to """{"@language":"Deutsch","a":"de a"}""", chosen = "de",
        )
        assertEquals("de a", L.t("a"))
        assertEquals("others are not read until needed", listOf("de"), files.read)
        assertEquals("en b", L.t("b"))
        assertEquals("ru c", L.t("c"))
        assertEquals("a.key", L.t("a.key"))
        assertEquals("a.key", L.t("a.key"))
        assertEquals("told once", 1, problems.size)
        assertEquals("@language", L.t("@language"))
    }

    @Test fun substitution() {
        start("ru" to """{"a":"{x} и {y}, {x} {z}","n":"{count}"}""")
        assertEquals("{y} и 2, {y} {z}", L.t("a", "x" to "{y}", "y" to 2))
        assertEquals("{x} и {y}, {x} {z}", L.t("a"))
        assertEquals("$1\\", L.t("n", "count" to "$1\\"))
    }

    @Test fun pluralsByTheLanguageOfTheText() {
        start(
            "ru" to """{"f":{"one":"{count} файл","few":"{count} файла","many":"{count} файлов","other":"{count} файла"},"few":{"few":"только"}}""",
            "en" to """{"g":{"one":"{count} file","other":"{count} files"}}""", chosen = "en",
        )
        assertEquals("21 файл", L.t("f", "count" to 21))
        assertEquals("3 файла", L.t("f", "count" to 3L))
        assertEquals("11 файлов", L.t("f", "count" to 11))
        assertEquals("{count} файла", L.t("f"))
        assertEquals("21 files", L.t("g", "count" to 21))
        assertEquals("any form there is", "только", L.t("few", "count" to 5))
    }

    @Test fun pluralRules() {
        fun check(languages: String, expected: String, vararg counts: Long) =
            languages.split(' ').forEach { l -> assertEquals(l, expected, counts.joinToString(" ") { Plurals.category(l, it) }) }
        check("ru uk be", "many one few many many one many few", 0, 1, 2, 5, 11, 21, 112, 1_000_003)
        check("sr hr bs", "other one few other one", 0, 1, 2, 5, 21)
        check("pl", "many one few many many few", 0, 1, 2, 12, 21, 22)
        check("cs sk", "other one few other other", 0, 1, 4, 5, 22)
        check("sl", "other one two few few other one", 0, 1, 2, 3, 4, 5, 101)
        check("lt", "other one few other one few", 0, 1, 2, 11, 21, 22)
        check("lv", "zero one other zero one", 0, 1, 2, 11, 21)
        check("ro", "few one few few other few", 0, 1, 2, 19, 20, 101)
        check("ar", "zero one two few many other few", 0, 1, 2, 3, 11, 100, 103)
        check("he iw", "other one two other", 0, 1, 2, 3)
        check("fr pt pt-BR", "one one other", 0, 1, 2)
        check("ja zh zh-Hans ko vi th id ms", "other other other", 0, 1, 2)
        check("en de es pt-PT xx", "other one other other", 0, 1, 2, 21)
    }

    @Test fun languageOfThePhone() {
        val all = listOf("en", "pt", "ru", "zh-Hans", "zh-Hant", "de-AT", "he", "es")
        fun check(expected: String?, vararg phone: String) = assertEquals(phone.toList().toString(), expected, LanguageMatch.pick(phone.toList(), all))
        check("ru", "ru-RU")
        check("pt", "pt-BR", "ru")
        check("ru", "fr-FR", "ru-RU", "en-US")
        check("zh-Hans", "zh-CN"); check("zh-Hans", "zh"); check("zh-Hans", "zh-Hans-HK")
        check("zh-Hant", "zh-TW"); check("zh-Hant", "zh-HK"); check("zh-Hant", "zh-Hant-MO")
        check("de-AT", "de-DE")
        check("he", "iw-IL")
        check("es", "es-419")
        check(null, "fr", "ja-JP"); check(null)
        assertEquals("pt-BR", LanguageMatch.pick(listOf("pt-br"), listOf("pt", "pt-BR")))
        assertEquals("zh", LanguageMatch.pick(listOf("zh-TW"), listOf("zh")))
    }

    @Test fun autoFallsToEnglishThenToRussian() {
        system = listOf("ja-JP")
        start("ru" to "{}", "en" to "{}"); assertEquals("en", L.language)
        start("ru" to "{}"); assertEquals("ru", L.language)
    }

    @Test fun chosenLanguageWithoutAFileIsAsInTheSystem() {
        start("ru" to "{}", "en" to "{}", chosen = "de")
        assertEquals("ru", L.language)
        assertFalse(L.isChosen)
        L.choose("en")
        assertTrue(L.isChosen)
    }

    @Test fun theChangeIsSeenAtOnce() {
        start("ru" to """{"a":"да"}""", "en" to """{"a":"yes"}""")
        assertEquals("да", L.t("a"))
        assertEquals("the first choice is not a change", 0, changes)
        L.choose("en")
        assertEquals("yes", L.t("a")); assertEquals(1, changes)
        L.choose("en"); assertEquals(1, changes)
        system = listOf("de", "ru"); L.systemChanged()
        assertEquals("the chosen one doesn't follow the phone", "yes", L.t("a"))
        L.choose(null); assertEquals("да", L.t("a"))
        system = listOf("en-GB"); L.systemChanged()
        assertEquals("yes", L.t("a")); assertEquals(3, changes)
        L.choose("en"); assertTrue(L.isChosen)
        L.choose(null); assertFalse(L.isChosen)
    }

    @Test fun brokenFilesAndValuesAreSkipped() {
        start("ru" to """{"a":"да","b":"б","p":{"one":"раз","other":"два"}}""", "en" to """{"a":5,"b":["x"],"p":{"one":1,"some":"x"},"c":"yes"}""", "de" to "{broken", "fr" to "", chosen = "en")
        assertEquals("да", L.t("a")); assertEquals("б", L.t("b")); assertEquals("yes", L.t("c"))
        assertEquals("раз", L.t("p", "count" to 1))
        L.choose("de"); assertEquals("ru", L.language)
        L.choose("fr"); assertEquals("ru", L.language)
        assertEquals(listOf("en", "ru"), L.languages().map { it.code }.sorted())
        assertTrue(problems.isNotEmpty())
        start("ru" to "{}", "en" to "[]", chosen = "ru")
        assertEquals("x", L.t("x"))
    }

    @Test fun aNewFileIsANewLanguage() {
        start("ru" to """{"@language":"Русский"}""", "sr-Latn" to """{"@language":"Srpski","a":"da"}""", "xx" to "{}")
        assertEquals(listOf("Русский", "Srpski"), L.languages().filter { it.code != "xx" }.map { it.name }.sortedDescending())
        assertEquals(3, L.languages().size)
        L.choose("sr-Latn"); assertEquals("da", L.t("a")); assertEquals("Srpski", L.current.name)
        system = listOf("sr-RS"); L.choose(null); assertEquals("sr-Latn", L.language)
    }

    @Test fun datesAndNumbersOfTheLanguage() {
        start("ru" to """{"d":"d MMMM","bad":"d MMMM"}""", "en" to """{"d":"MMMM d","bad":"{oops"}""")
        val day = LocalDate.of(2026, 12, 4)
        assertEquals("4 декабря", L.date("d").format(day)); assertEquals("3,4", L.number(3.44, 1))
        L.choose("en")
        assertEquals("December 4", L.date("d").format(day)); assertEquals("3.4", L.number(3.44, 1))
        assertEquals("of the next file", "4 December", L.date("bad").format(day))
        assertEquals("2026-12-04", L.date("none").format(day))
    }

    @Test fun namesOfTheLanguageOutside() {
        assertEquals("ru-RU", LanguageMatch.regional("ru", listOf("en-US")))
        assertEquals("en-GB", LanguageMatch.regional("en", listOf("ru-RU", "en-GB")))
        assertEquals("de", LanguageMatch.regional("de", listOf("ru-RU")))
        assertEquals("zh-TW", LanguageMatch.regional("zh-Hant", listOf("zh-CN")))
        assertEquals("pt", LanguageMatch.web("pt-BR")); assertEquals("zh-CN", LanguageMatch.web("zh-Hans"))
        assertEquals(listOf("en", "ru"), LanguageMatch.extensionFolders("ru", "ru"))
        assertEquals(listOf("en", "de", "ru"), LanguageMatch.extensionFolders("de", "ru"))
        assertEquals(listOf("en", "ru"), LanguageMatch.extensionFolders("en", "ru"))
        assertEquals(listOf("ru", "en"), LanguageMatch.extensionFolders("ru", "en"))
        assertEquals(listOf("en", "zh", "zh_TW"), LanguageMatch.extensionFolders(null, "zh-Hant"))
    }
}

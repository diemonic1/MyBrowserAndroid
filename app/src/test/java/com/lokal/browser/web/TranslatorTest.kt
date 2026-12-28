package com.lokal.browser.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class TranslatorTest {
    private fun bare(s: String) = TextPart(s, bare = true, keep = false)
    private fun link(s: String) = TextPart(s, bare = false, keep = false)
    private fun code(s: String) = TextPart(s, bare = false, keep = true)

    @Test fun onePiece() {
        assertEquals("a &lt;b&gt; &amp; c<br>d", Translator.encodeParts(listOf(bare("  a <b> & c\nd "))))
        assertEquals(listOf("  Привет, «мир» "), Translator.decodeParts(listOf(bare("  Hello ")), "Привет, &laquo;мир&#187;"))
    }

    @Test fun marks() {
        val parts = listOf(bare("Read "), link("the docs"), bare(" first."))
        assertEquals("<a i=0>Read </a><a i=1>the docs</a><a i=2> first.</a>", Translator.encodeParts(parts))
        assertEquals(listOf("Сначала прочтите ", "документацию", "."), Translator.decodeParts(parts, "<a i=0>Сначала прочтите</a> <a i=1>документацию</a> <a i=2>.</a>"))
    }

    @Test fun otherOrder() {
        val parts = listOf(bare("John's "), link("red car"), bare(""))
        assertEquals(listOf("", "Красная машина", " Джона"), Translator.decodeParts(parts, "<a i=1>Красная машина</a> <a i=0>Джона</a>"))
    }

    @Test fun codeStays() {
        val parts = listOf(bare("Run "), code("npm install"), bare(" now"))
        assertEquals(listOf("Запустите ", "npm install", " сейчас"), Translator.decodeParts(parts, "<a i=0>Запустите</a> <a i=1>установку npm</a> <a i=2>сейчас</a>"))
    }

    @Test fun brokenMarks() {
        // Whatever came back, there are as many pieces as there were.
        for (html in listOf("", "без меток", "<a i=9>чужая</a>", "<a i=1>x", "</a></a><b>", "<a i=99999999999>x</a>"))
            assertEquals(3, Translator.decodeParts(listOf(bare("a "), link("b"), bare(" c")), html).size)
    }

    @Test fun answers() {
        assertEquals(listOf("а", "б"), Translator.parse("""["а","б"]"""))
        assertEquals(listOf("а", "б"), Translator.parse("""[["а","en"],["б","de"]]"""))
        assertThrows(IOException::class.java) { Translator.parse("<html>sorry") }
    }

    @Test fun entities() {
        assertEquals("<\"'&\u00A0😀 &unknown; &#0;", Translator.unescape("&lt;&quot;&#39;&amp;&nbsp;&#x1F600; &unknown; &#0;"))
    }

    private fun detect(s: String) = when { s.any { it in 'а'..'я' } && s.none { it in 'a'..'z' } -> "ru"; s.any { it in 'a'..'z' } && s.none { it in 'а'..'я' } -> "en"; else -> null }
    private val english = "This is a fairly long English sentence about nothing at all"
    private val russian = "Это довольно длинное русское предложение ни о чём"

    @Test fun language() {
        fun of(vararg chunks: String, lang: String? = null) = PageLanguage.of(chunks.toList(), lang, own = "ru", detect = ::detect)
        assertEquals(PageLanguage.Answer.Nothing, of("123", "—"))
        assertEquals(PageLanguage.Answer.Foreign(""), of("Hello"))
        assertEquals(PageLanguage.Answer.Foreign("en"), of(english, lang = "ru"))
        assertEquals(PageLanguage.Answer.Own, of(russian, russian, russian, lang = "en"))
        // Partly Russian: the user has asked, so the rest is translated.
        assertEquals(PageLanguage.Answer.Foreign("en"), of(russian, english, english))
        // Nobody knows — what the page says, or the translator finds out.
        val unknown = "смесьmix ".repeat(10)
        assertEquals(PageLanguage.Answer.Foreign("de"), of(unknown, lang = "de-AT"))
        assertEquals(PageLanguage.Answer.Foreign(""), of(unknown, lang = "ru"))
        assertEquals("he", PageLanguage.short("iw-IL"))
        assertEquals("no", PageLanguage.short("nb"))
    }
}

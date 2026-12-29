package com.lokal.browser.web

import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServicesTest {
    @get:Rule val russian = Russian()
    private fun titles(typed: String) = Services.own(typed).map { it.text }
    private fun service(name: String, url: String) = Suggestion(Suggestion.Kind.Service, name, url)

    @Test fun ownList() {
        assertEquals("Google", titles("гугл").first())
        assertEquals("ChatGPT", titles("чат гпт").first())
        assertEquals(listOf("Google Диск", "Яндекс Диск"), titles("диск"))
        // The wrong layout, and two letters are too few.
        assertEquals("Steam", titles("cnbv").first())
        assertTrue(titles("гу").isEmpty())
    }

    @Test fun onlyMainPagesOfSites() {
        val got = Services.parse("""["ав",["авито","https://www.avito.ru/","https://www.avito.ru/pskov","http://192.168.0.1/","https://a:b@x.ru/","https://vk.ru"],["","Авито: недвижимость, транспорт","Псков","","",""]]""")
        assertEquals(listOf("Авито" to "https://www.avito.ru/", "vk.ru" to "https://vk.ru"), got.map { it.text to it.url })
        assertTrue(Services.parse("""["a",["https://vk.ru/"]]""").isEmpty())
    }

    @Test fun namedByBothIsHigherAndTheOwnListWins() {
        val got = Services.merge(
            Services.own("gmail"), listOf(service("One", "https://one.ru/"), service("two.ru", "https://two.ru/"), service("Gmail", "https://gmail.com/")),
            listOf(service("Two", "https://www.two.ru/")),
        )
        assertEquals(listOf("Gmail — Google Почта", "Two", "One"), got.map { it.text })
        assertEquals(4, Services.merge(emptyList(), List(9) { service("$it", "https://s$it.ru/") }, emptyList()).size)
    }

    @Test fun oneAddressIsThereOnce() {
        val own = listOf(Suggestion(Suggestion.Kind.Bookmark, "Mine", "https://vk.ru/"), Suggestion(Suggestion.Kind.History, "Figma page", "https://www.figma.com/"), Suggestion(Suggestion.Kind.History, "More", "https://e.ru/"))
        val got = Suggest.join(own, listOf(service("ВК", "https://vk.ru"), service("Figma", "https://figma.com/")), listOf(Suggestion(Suggestion.Kind.Search, "вк видео")))
        assertEquals(listOf("Mine", "Figma", "More", "вк видео"), got.map { it.text })
    }

    @Test fun addressNamesTheSection() {
        assertEquals("yandex.ru/maps", Services.address("https://yandex.ru/maps/"))
        assertEquals("ya.ru", Services.address("https://ya.ru"))
    }
}

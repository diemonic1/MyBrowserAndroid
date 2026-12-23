package com.lokal.browser.web

import com.lokal.browser.data.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTest {
    @Test fun short() {
        for ((url, expected) in mapOf(
            "https://www.google.com/search?q=1" to "google.com",
            "http://user:pw@example.com:8080/x" to "example.com:8080",
            "https://example.com:443/" to "example.com",
            "https://xn--e1afmkfd.xn--p1ai/" to "пример.рф",
            "https://ya.ru?x=|" to "ya.ru",
            "about:blank" to "about:blank",
        )) assertEquals(expected, shortAddress(url))
    }

    @Test fun addresses() {
        for ((typed, expected) in mapOf(
            "ya.ru" to "https://ya.ru", " Example.com/a?b=c#d " to "https://Example.com/a?b=c#d", "http://ya.ru" to "http://ya.ru",
            "HTTPS://ya.ru" to "HTTPS://ya.ru", "пример.рф" to "https://пример.рф", "ya.ru:8080" to "https://ya.ru:8080",
            "localhost:3000/x" to "http://localhost:3000/x", "192.168.0.1" to "http://192.168.0.1", "http://router/" to "http://router/",
            "[::1]:80" to "http://[::1]:80",
        )) assertEquals(typed, expected, siteAddress(typed))
    }

    @Test fun searches() {
        for (typed in listOf(
            "", "погода", "ya.ru погода", "3.14", "1.2.3", "node..js", "точка.", ".net", "user@mail.ru", "javascript:alert(1)", "intent://x.ru", "file:///sdcard/a",
            "localhosting", "a.b:99999", "что?нет.да", "192.168.0.300",
        )) assertNull(typed, siteAddress(typed))
        assertEquals("https://www.google.com/search?q=a%20%2B%26%20%D1%8F", addressOrSearch(" a +& я ", SearchEngine.Google))
        assertEquals("https://yandex.ru/search/?text=c%23", addressOrSearch("c#", SearchEngine.Yandex))
    }

    @Test fun hosts() {
        assertEquals("ya.ru", hostOf("https://user@WWW.ya.ru:8080/x"))
        assertEquals("ya.ru", hostOf("https://ya.ru?x=@b.ru"))
        assertEquals("", hostOf("about:blank"))
    }
}

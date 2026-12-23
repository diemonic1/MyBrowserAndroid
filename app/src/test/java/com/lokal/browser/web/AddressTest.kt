package com.lokal.browser.web

import org.junit.Assert.assertEquals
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
}

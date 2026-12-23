package com.lokal.browser.errors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorTextTest {
    private fun check(text: String, expected: String) = assertEquals(expected, ErrorText.clean(text))

    @Test fun addresses() {
        check("Load https://mail.ru/a?b=1#c failed", "Load <адрес> failed")
        check("Open content://media/external/1", "Open <адрес>")
        check("Bad mailto:me@x.ru now", "Bad <адрес> now")
        check("Unable to resolve host example.com", "Unable to resolve host <имя>")
        check("host example.com:8080/a/b?q", "host <имя>")
        check("сайт почта.рф закрыт", "сайт <имя> закрыт")
    }

    @Test fun quotesPathsMailIp() {
        check("Expected \"Иван Петров\" but 'x' and «y»", "Expected <…> but <…> and <…>")
        check("open failed: /data/user/0/com.lokal.browser/files/a b.txt: ENOENT", "open failed: <путь>")
        check("C:\\Users\\Ivan Petrov\\x", "<путь>")
        check("from ivan.petrov@mail.ru today", "from <почта> today")
        check("connect to 192.168.0.10 port 80", "connect to <ip> port 80")
        check("connect to fe80::1a2b:3c4d:5e6f", "connect to <ip>")
    }

    @Test fun usefulTextStays() {
        for (s in listOf(
            "Attempt to invoke virtual method on a null object reference",
            "java.lang.IllegalStateException: at 12:30", "libwebviewchromium.so crashed", "index 5 out of bounds for length 3", "версия 159.0.8154.107.1",
        )) check(s, s)
    }

    @Test fun phoneNameAndLength() {
        assertEquals("on <имя> now", ErrorText.clean("on Galaxy Ивана now", listOf("Galaxy Ивана")))
        assertEquals(501, ErrorText.clean("слово ".repeat(5000)).length)
        assertEquals("", ErrorText.clean(null))
    }

    @Test fun hugeTextIsFast() {
        val start = System.nanoTime()
        for (c in listOf("a.", "a@", "0:", "'", "/a", "a-")) ErrorText.clean(c.repeat(100_000))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2000)
    }
}

package com.lokal.browser.errors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorTextTest {
    private fun check(text: String, expected: String) = assertEquals(expected, ErrorText.clean(text))

    @Test fun addresses() {
        check("Load https://mail.ru/a?b=1#c failed", "Load <address> failed")
        check("Open content://media/external/1", "Open <address>")
        check("Bad mailto:me@x.ru now", "Bad <address> now")
        check("Unable to resolve host example.com", "Unable to resolve host <name>")
        check("host example.com:8080/a/b?q", "host <name>")
        check("site почта.рф closed", "site <name> closed")
    }

    @Test fun quotesPathsMailIp() {
        check("Expected \"Ivan Petrov\" but 'x' and «y»", "Expected <…> but <…> and <…>")
        check("open failed: /data/user/0/com.lokal.browser/files/a b.txt: ENOENT", "open failed: <path>")
        check("C:\\Users\\Ivan Petrov\\x", "<path>")
        check("from ivan.petrov@mail.ru today", "from <email> today")
        check("connect to 192.168.0.10 port 80", "connect to <ip> port 80")
        check("connect to fe80::1a2b:3c4d:5e6f", "connect to <ip>")
    }

    @Test fun usefulTextStays() {
        for (s in listOf(
            "Attempt to invoke virtual method on a null object reference",
            "java.lang.IllegalStateException: at 12:30", "libwebviewchromium.so crashed", "index 5 out of bounds for length 3", "version 159.0.8154.107.1",
        )) check(s, s)
    }

    @Test fun phoneNameAndLength() {
        assertEquals("on <name> now", ErrorText.clean("on Galaxy Ivana now", listOf("Galaxy Ivana")))
        assertEquals(501, ErrorText.clean("words ".repeat(5000)).length)
        assertEquals("", ErrorText.clean(null))
    }

    @Test fun hugeTextIsFast() {
        val start = System.nanoTime()
        for (c in listOf("a.", "a@", "0:", "'", "/a", "a-")) ErrorText.clean(c.repeat(100_000))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2000)
    }
}

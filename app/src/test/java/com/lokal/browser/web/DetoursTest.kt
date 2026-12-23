package com.lokal.browser.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetoursTest {
    @Test fun appmetrica() {
        val counter = "https://6271582.redirect.appmetrica.yandex.com"
        assertEquals("https://plus.yandex.ru/", Detours.past("$counter/plus.yandex.ru/app/showcase?appmetrica_tracking_id=894813298896240708&referrer=reattribution%3D1"))
        assertEquals("https://music.yandex.ru/album/1?from=a%26b", Detours.past("$counter/music.yandex.ru/album/1?from=a%26b&ym_tracking_id=5"))
        assertEquals("https://music.yandex.ru/", Detours.past("$counter/music.yandex.ru"))
    }

    @Test fun ordinaryAddresses() {
        assertNull(Detours.past("https://6271582.redirect.appmetrica.yandex.com/serve/123"))
        assertNull(Detours.past("https://appmetrica.yandex.ru/about"))
        assertNull(Detours.past("https://music.yandex.ru/?to=https://1.redirect.appmetrica.yandex.com/plus.yandex.ru/"))
        assertNull(Detours.past("https://1.redirect.appmetrica.yandex.com.evil.ru/plus.yandex.ru/"))
    }
}

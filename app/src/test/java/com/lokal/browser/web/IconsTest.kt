package com.lokal.browser.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class IconsTest {
    @Test fun declaredIcons() {
        val html = """<link rel=icon href=/a.png><LINK href="b.png?x=1&amp;y=2" sizes="192x192" rel='icon'>
            <link rel="apple-touch-icon" href="//cdn.ru/c.png"><link rel="stylesheet" href="icon.css"><link rel="icon" href="d.svg">
            <link rel="mask-icon" href="m.png"><link rel="icon" href="data:image/png;base64,AA">"""
        assertEquals(listOf("https://a.ru/b.png?x=1&y=2", "https://cdn.ru/c.png", "https://a.ru/a.png"), IconFetch.declared(html, "https://a.ru/"))
    }

    @Test fun localNames() {
        for (h in listOf("localhost", "router", "nas.local", "x.LAN.", "192.168.1.5", "10.0.0.1", "[::1]", "127.0.0.1", "100.64.0.1", "fe80::1", "169.254.1.1")) assertTrue(h, LocalNetwork.isLocalName(h))
        for (h in listOf("ya.ru", "8.8.8.8", "198.18.0.5", "172.32.0.1", "[2a02:6b8::1]", "localhost.ru")) assertFalse(h, LocalNetwork.isLocalName(h))
        assertTrue(LocalNetwork.isLocal(InetAddress.getByAddress(byteArrayOf(172.toByte(), 16, 0, 1))))
    }

    @Test fun rootAndFile() {
        assertEquals("https://a.ru:8080/", SiteIcons.rootOf("https://u:p@a.ru:8080/secret?token=1"))
        assertEquals("tab-icons/a-b.ru.png", SiteIcons.path("a-b.ru"))
        assertEquals("tab-icons/__.._x.png", SiteIcons.path("[:.._x"))
    }
}

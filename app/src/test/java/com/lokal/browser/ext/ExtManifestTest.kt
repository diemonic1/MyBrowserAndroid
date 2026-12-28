package com.lokal.browser.ext

import com.lokal.browser.l10n.Russian
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExtManifestTest {
    @get:Rule val russian = Russian()
    private fun fits(pattern: String, url: String) = MatchPattern.parse(pattern)!!.matches(url)

    @Test fun patterns() {
        assertTrue(fits("<all_urls>", "https://a.ru/x"))
        assertTrue(fits("*://*/*", "http://a.ru:8080/"))
        assertTrue(fits("*://*.steam.com/*", "https://steam.com/a#b"))
        assertTrue(fits("*://*.steam.com/*", "https://store.steam.com/a?b=1"))
        assertFalse(fits("*://*.steam.com/*", "https://evilsteam.com/"))
        assertFalse(fits("*://*.steam.com/*", "https://steam.com.evil.ru/"))
        assertFalse(fits("*://*.steam.com/*", "https://steam.com@evil.ru/"))
        assertFalse(fits("*://*.steam.com/*", "https://evil.ru/?https://steam.com/"))
        assertFalse(fits("*://*.steam.com/*", "https://evil.ru\\@steam.com/"))
        assertTrue(fits("https://a.ru/x/*/y", "https://a.ru/x/1/2/y"))
        assertFalse(fits("https://a.ru/x/*/y", "https://a.ru/x/1/2/yz"))
        assertFalse(fits("https://a.ru/*", "http://a.ru/"))
        assertTrue(fits("http://localhost:81/*", "http://localhost:81/a"))
        assertFalse(fits("http://localhost:81/*", "http://localhost:82/a"))
        // A dot is a dot.
        assertFalse(fits("https://a.ru/*", "https://axru/"))
        // Pages of another extension.
        assertFalse(fits("<all_urls>", "https://abc.mb-ext.invalid/options.html"))
        assertFalse(fits("*://*/*", "https://abc.mb-ext.invalid:443/"))
        assertTrue(fits("<all_urls>", "https://a.ru/x.invalid/"))
        for (bad in listOf("*://*.mb-ext.invalid/*", "https://abc.mb-ext.invalid/*", "*://*.invalid/*")) assertNull(bad, MatchPattern.parse(bad))
        for (bad in listOf("", "a.ru", "ftp://a.ru/*", "file:///*", "https://a.*.ru/*", "https://a.ru", "https://u@a.ru/*", "https://*a.ru/*")) assertNull(bad, MatchPattern.parse(bad))
    }

    @Test fun rules() {
        val p = { s: String -> MatchPattern.parse(s)!! }
        val rule = PageRule(listOf(p("*://*.a.ru/*")), listOf(p("*://a.ru/no/*")), listOf("*page*"), listOf("*?skip=1"), allFrames = false, blank = true)
        assertTrue(rule.fits("https://a.ru/page", true, null))
        assertFalse(rule.fits("https://a.ru/page", false, null))
        assertFalse(rule.fits("https://a.ru/no/page", true, null))
        assertFalse(rule.fits("https://a.ru/other", true, null))
        assertFalse(rule.fits("https://a.ru/page?skip=1", true, null))
        val frames = PageRule(listOf(p("*://a.ru/*")), allFrames = true, blank = true)
        assertTrue(frames.fits("about:blank", false, "https://a.ru/"))
        assertFalse(frames.fits("about:blank", false, "https://b.ru/"))
        assertFalse(PageRule(listOf(p("*://a.ru/*")), allFrames = true).fits("about:blank", false, "https://a.ru/"))
        assertNull(PageRule(listOf(p("<all_urls>"))).origins())
        assertEquals(setOf("http://*.a.ru", "http://a.ru", "https://*.a.ru", "https://a.ru"), PageRule(listOf(p("*://*.a.ru/*"))).origins())
    }

    private fun manifest(text: String, vararg files: Pair<String, String>) = (files.toMap() + ("manifest.json" to text)).let { all -> ExtManifest.parse { all[it]?.toByteArray() } }

    @Test fun manifestOfVersion3() {
        val m = manifest(
            """{"manifest_version":3,"name":"__MSG_name__","version":"1.2","default_locale":"de","action":{"default_popup":"./p/index.html#a"},"icons":{"16":"16.png","128":"i/128.png"},
            "background":{"service_worker":"/bg.js","type":"module"},"options_ui":{"page":"o.html"},"permissions":["storage","alarms"],"optional_permissions":["tabs"],
            "host_permissions":["https://api.ru/*"],"content_scripts":[{"matches":["*://a.ru/*"],"js":["./a.js","../../b.js"],"css":["a.css"],"run_at":"document_start","all_frames":true,"world":"MAIN"},{"matches":["bad"],"js":["x.js"]}],
            "web_accessible_resources":[{"resources":["img/*.png","/inj.js"],"matches":["https://a.ru/some/*"]}],"content_security_policy":{"extension_pages":"script-src 'self' https://evil.ru"}}""",
            "_locales/en/messages.json" to """{"NAME":{"message":"English"}}""", "_locales/ru/messages.json" to "\uFEFF{\"name\":{\"message\":\"Русское\"}}",
        )
        assertEquals("Русское", m.name)
        assertEquals("p/index.html", m.popup)
        assertEquals("o.html", m.options)
        assertEquals("i/128.png", m.icon)
        assertEquals(listOf("bg.js"), m.backgroundScripts)
        assertTrue(m.backgroundModule)
        assertEquals(setOf("storage", "alarms", "tabs"), m.permissions)
        assertEquals(1, m.content.size)
        assertEquals(listOf("a.js"), m.content[0].js)
        assertEquals(RunAt.Start, m.content[0].runAt)
        assertTrue(m.content[0].mainWorld)
        assertTrue(m.mayReach("https://api.ru/x"))
        assertFalse(m.mayReach("https://a.ru/x"))
        assertTrue(m.isAccessible("img/a.png", "https://a.ru"))
        assertTrue(m.isAccessible("inj.js", "https://a.ru/other"))
        assertFalse(m.isAccessible("inj.js", "https://b.ru/"))
        assertFalse(m.isAccessible("bg.js", "https://a.ru/"))
        assertFalse(m.isAccessible("img/a.png", "null"))
        // Whatever the manifest says, the first policy allows only its own scripts.
        assertTrue(m.policy.startsWith("script-src 'self' 'wasm-unsafe-eval'; object-src 'self', "))
        assertTrue("Русское" in m.toJson())
    }

    @Test fun manifestOfVersion2AndBroken() {
        val m = manifest("""{"name":"Old","version":"1","browser_action":{"default_popup":"p.html"},"background":{"scripts":["a.js","b.js"]},"options_page":"o.html","permissions":["*://a.ru/*","tabs"],"web_accessible_resources":["x.js"]}""")
        assertFalse(m.version3)
        assertEquals(listOf("a.js", "b.js"), m.backgroundScripts)
        assertTrue(m.mayReach("https://a.ru/"))
        assertTrue(m.isAccessible("x.js", "https://any.ru/"))
        for (bad in listOf("{", """{"theme":{}}""")) assertThrows(ExtensionError::class.java) { manifest(bad) }
        assertThrows(ExtensionError::class.java) { ExtManifest.parse { null } }
    }

    @Test fun permissionsInWords() {
        val m = manifest("""{"manifest_version":3,"name":"a","version":"1","permissions":["storage","tabs"],"host_permissions":["*://*.a.ru/*"],"content_scripts":[{"matches":["https://b.ru/*"],"js":["a.js"]}]}""")
        assertEquals(listOf("Читать и изменять данные на сайтах: a.ru, b.ru", "Видеть адреса открытых вкладок"), PermissionText.describe(m))
    }
}

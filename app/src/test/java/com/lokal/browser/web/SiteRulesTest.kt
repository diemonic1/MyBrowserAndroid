package com.lokal.browser.web

import com.lokal.browser.data.Download
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.data.SiteAnswers
import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SiteRulesTest {
    @get:Rule val russian = Russian()
    private fun accept(vararg types: String) = Accept.of(arrayOf(*types)) { mapOf("jpg" to "image/jpeg", "pdf" to "application/pdf")[it] }

    @Test fun whatAFieldTakes() {
        assertEquals(Accept(listOf("image/jpeg", "application/pdf")), accept(".jpg, .PDF"))
        assertEquals("image", accept("image/*", ".jpg").only)
        assertFalse(accept(".pdf").images)
        for (all in listOf(accept(), accept(""), accept(".unknown", ".pdf"))) {
            assertTrue(all.images && all.videos)
            assertNull(all.only)
        }
    }

    @Test fun answersOfSites() {
        val camera = setOf(SiteAccess.Camera)
        val both = setOf(SiteAccess.Camera, SiteAccess.Microphone)
        val answers = SiteAnswers().with("https://a.ru", camera, true)
        assertEquals(true, answers.answer("https://a.ru", camera))
        assertNull(answers.answer("https://a.ru", both))
        assertNull(answers.answer("http://a.ru", camera))
        assertEquals(false, answers.with("https://a.ru", setOf(SiteAccess.Microphone), false).answer("https://a.ru", both))
        assertEquals(answers, SiteAnswers.fromJson(answers.toJson()))
        assertEquals(SiteAnswers(), answers.without("https://a.ru"))
        val video = setOf(SiteAccess.ProtectedVideo)
        assertNull(answers.answer("https://a.ru", video))
        val withVideo = answers.with("https://a.ru", video, true)
        assertEquals(true, SiteAnswers.fromJson(withVideo.toJson()).answer("https://a.ru", video))
    }

    @Test fun sites() {
        assertEquals("https://a.ru", siteOf("https://user@A.ru:443/x?y"))
        assertEquals("http://a.ru:8080", siteOf("http://a.ru:8080/"))
        assertNull(siteOf("about:blank"))
        assertNull(siteOf("null"))
    }

    @Test fun referer() {
        assertEquals("https://a.ru/p?q=1", refererFor("https://a.ru/p?q=1#x", "https://a.ru/f"))
        assertEquals("https://a.ru/", refererFor("https://a.ru/secret", "https://b.ru/f"))
        assertNull(refererFor("https://a.ru/p", "http://a.ru/f"))
        assertNull(refererFor("", "https://a.ru/f"))
    }

    @Test fun appLinks() {
        assertEquals("+7 900 000-00-00", AppLinks.question("tel:+7%20900%20000-00-00", null).text)
        assertEquals("a@b.ru", AppLinks.question("mailto:a@b.ru?subject=x", null).text)
        assertEquals("Открыть Telegram?", AppLinks.question("tg://resolve?domain=x", null).title)
        assertEquals("Открыть YouTube?", AppLinks.question("vnd.youtube://x", "com.google.android.youtube").title)
        assertEquals("Открыть другую программу?", AppLinks.question("some://x", null).title)
    }

    @Test fun imageSearch() =
        assertEquals("https://lens.google.com/uploadbyurl?url=https%3A%2F%2Fa.ru%2Fi.png%3Fx%3D1%262", imageSearchUrl(SearchEngine.Google, "https://a.ru/i.png?x=1&2"))

    @Test fun downloadsList() {
        val one = Download("1", "a.txt", "https://a.ru/a.txt", "https://a.ru/", "text/plain", Download.State.Running, 5, 10, null, "content://x")
        assertEquals(listOf(one), Download.listFromJson(Download.listToJson(listOf(one))))
        val after = Download.afterRestart(listOf(one, one.copy(id = "2", state = Download.State.Done)))
        assertEquals(Download.State.Failed, after[0].state)
        assertTrue(after[0].canRetry)
        assertEquals("content://x", after[1].file)
        assertFalse(one.copy(state = Download.State.Failed, url = "blob:").canRetry)
    }
}

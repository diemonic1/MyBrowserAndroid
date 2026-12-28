package com.lokal.browser.downloads

import com.lokal.browser.l10n.Russian
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class FileNamesTest {
    @get:Rule val russian = Russian()
    private fun guess(url: String, disposition: String? = null, given: String? = null, mime: String? = null) =
        FileNames.guess(url, disposition, given, mime) { mapOf("application/pdf" to "pdf", "text/plain" to "txt", "image/png" to "png")[it] }

    @Test fun serverNameComesFirst() {
        assertEquals("a b.zip", guess("https://a.ru/x?id=1", "attachment; filename=\"a b.zip\"", "other.zip"))
        assertEquals("отчёт.pdf", guess("https://a.ru/x", "attachment; filename=\"x.pdf\"; filename*=UTF-8''%D0%BE%D1%82%D1%87%D1%91%D1%82.pdf"))
        assertEquals("plain.txt", guess("https://a.ru/x", "attachment; filename=plain.txt; size=5"))
        assertEquals("a;b.txt", guess("https://a.ru/x", "attachment; filename=\"a;b.txt\""))
        assertEquals("фото.png", guess("https://a.ru/x", "inline; filename=\"%D1%84%D0%BE%D1%82%D0%BE.png\""))
    }

    @Test fun rawUtf8InTheHeader() {
        val raw = String("счёт.pdf".toByteArray(), Charsets.ISO_8859_1)
        assertEquals("счёт.pdf", guess("https://a.ru/x", "attachment; filename=\"$raw\""))
    }

    @Test fun nameFromThePageOrTheAddress() {
        assertEquals("report.csv", guess("blob:https://a.ru/1-2", given = "report.csv"))
        assertEquals("book.epub", guess("https://a.ru/dir/book.epub?token=1#x"))
        assertEquals("Моя книга.epub", guess("https://a.ru/%D0%9C%D0%BE%D1%8F%20%D0%BA%D0%BD%D0%B8%D0%B3%D0%B0.epub"))
        assertEquals("a_ru.pdf", guess("https://a.ru/", mime = "application/pdf"))
        assertEquals("Файл.png", guess("data:", mime = "image/png"))
        assertEquals("doc.pdf", guess("https://a.ru/doc", mime = "application/pdf"))
        assertEquals("doc", guess("https://a.ru/doc", mime = "application/octet-stream"))
    }

    @Test fun nothingDangerousInTheName() {
        assertEquals("_.._etc_passwd", guess("https://a.ru/x", "attachment; filename=\"/../etc/passwd\""))
        assertEquals("photo gpj.exe", FileNames.clean("photo\u202Egpj.exe"))
        assertEquals("hidden", FileNames.clean("..hidden. "))
        val long = FileNames.clean("я".repeat(300) + ".tar")
        assertEquals(120, long.length)
        assertEquals("tar", long.substringAfterLast('.'))
    }

    @Test fun dataUrl() {
        assertArrayEquals("привет, мир".toByteArray(), DataUrl.parse("data:text/plain;charset=utf-8,%D0%BF%D1%80%D0%B8%D0%B2%D0%B5%D1%82,%20мир")!!.bytes)
        val picture = DataUrl.parse("data:image/png;base64,AAEC%2FQ==")!!
        assertEquals("image/png", picture.mime)
        assertArrayEquals(byteArrayOf(0, 1, 2, 0xFD.toByte()), picture.bytes)
        assertEquals("text/plain", DataUrl.parse("data:,x")!!.mime)
        assertNull(DataUrl.parse("data:image/png"))
        assertNull(DataUrl.parse("https://a.ru/,"))
    }

    @Test fun texts() {
        assertEquals("3,4 МБ", sizeText(3_565_158))
        assertEquals("512 Б", sizeText(512))
        assertEquals("1,0 МБ из 2,0 МБ · 10 КБ/с", progressText(Downloads.Progress(1 shl 20, 2 shl 20, 10_240)))
        assertEquals(25, overallPercent(listOf(Downloads.Progress(50, 100, 0), Downloads.Progress(0, 100, 0)), 0))
        assertNull(overallPercent(listOf(Downloads.Progress(50, null, 0)), 0))
    }
}

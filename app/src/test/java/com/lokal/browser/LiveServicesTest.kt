package com.lokal.browser

import com.lokal.browser.data.City
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.errors.ErrorQueue
import com.lokal.browser.ext.WebStore
import com.lokal.browser.l10n.Russian
import com.lokal.browser.web.BrowserIdentity
import com.lokal.browser.web.OpenMeteo
import com.lokal.browser.web.PhotoSearch
import com.lokal.browser.web.ServiceIcons
import com.lokal.browser.web.Services
import com.lokal.browser.web.Suggest
import com.lokal.browser.web.TextPart
import com.lokal.browser.web.Translator
import com.lokal.browser.web.imageSearchUrl
import org.json.JSONException
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.net.ssl.SSLException

/**
 * Are the outside services alive: `check-services.ps1` (PC — Tests/Checks.cs, check-services.ps1). Real requests with the app's own code;
 * an ordinary run of the tests skips it. A new service — add it to [checks]. Sync isn't here: everyone has a storage of their own.
 */
class LiveServicesTest {
    @get:Rule val russian = Russian()
    /** [loss] — what stops working for the user. [run] tells what the service answered. */
    private class Check(val name: String, val loss: String, val code: String, val run: () -> String)
    private class Unexpected(message: String) : Exception(message)
    /** The site took the check for a robot. */
    private class CannotTell(message: String) : Exception(message)
    private class Result(val check: Check, val error: Exception?, val text: String)

    @get:Rule val tmp = TemporaryFolder()
    private val agent = BrowserIdentity.mobileUserAgent("Chrome/140.0.0.0")

    private val checks = listOf(
        Check("Google Переводчик", "перевод страниц", "web/Translator.kt") {
            val got = Translator.translate(listOf(listOf(TextPart("Good morning", bare = true, keep = false))), "en", "ru", agent)[0][0]
            if (got.any { it in 'а'..'я' }) "«Good morning» → «$got»" else throw Unexpected("вместо перевода пришло «$got»")
        },
        Check("Подсказки Google", "подсказки при поиске через Google", "web/Suggest.kt") { suggest(SearchEngine.Google) },
        Check("Подсказки Яндекса", "подсказки при поиске через Яндекс", "web/Suggest.kt") { suggest(SearchEngine.Yandex) },
        Check("Популярные сайты от Google", "часть сайтов в подсказках", "web/Services.kt") { sites(Services.GOOGLE) },
        Check("Популярные сайты от Яндекса", "часть сайтов в подсказках", "web/Services.kt") { sites(Services.YANDEX) },
        Check("Google Lens: отправка фото", "поиск по фото в Google", "web/PhotoSearch.kt") { lens(PhotoSearch.GOOGLE_FORM.replace("&amp;", "&") + System.currentTimeMillis(), picture(PICTURE)) },
        Check("Google Lens: поиск по адресу", "поиск картинки со страницы в Google", "web/Address.kt") { lens(imageSearchUrl(SearchEngine.Google, PICTURE), null) },
        Check("Яндекс Картинки: страница для фото", "поиск по фото в Яндексе", "web/PhotoSearch.kt") {
            if (Regex("<input[^>]*type=\"?file").containsMatchIn(yandex(PhotoSearch.YANDEX))) "страница открылась, картинки принимает"
            else throw Unexpected("страница открылась, но поля для картинки на ней нет: Яндекс её переделал")
        },
        Check("Яндекс Картинки: поиск по адресу", "поиск картинки со страницы в Яндексе", "web/Address.kt") {
            if ("cbir_id" in yandex(imageSearchUrl(SearchEngine.Yandex, PICTURE))) "результаты найдены" else throw Unexpected("страница открылась, но результатов поиска по картинке на ней нет")
        },
        Check("Open-Meteo: погода", "погода на главном экране", "web/OpenMeteo.kt") { "Москва, ${OpenMeteo.weather(City("Москва", "Россия", 55.75, 37.62), 0).degrees(false)}" },
        Check("Open-Meteo: поиск города", "выбор города для погоды", "web/OpenMeteo.kt") {
            OpenMeteo.cities("Казань").firstOrNull { it.name == "Казань" }?.let { "Казань, ${it.region}" } ?: throw Unexpected("город «Казань» не нашёлся")
        },
        Check("Chrome Web Store: обновления", "обновление расширений", "ext/WebStore.kt") {
            if (EXTENSION in WebStore.newer(mapOf(EXTENSION to "0.0.1"), ENGINE, agent)) "новая версия Google Переводчика видна" else throw Unexpected("сервер не назвал новую версию расширения")
        },
        Check("Chrome Web Store: скачивание", "установка расширений", "ext/WebStore.kt") {
            val file = File(tmp.root, "a.crx")
            WebStore.download(EXTENSION, ENGINE, agent, file) { _, _ -> }
            if (file.inputStream().use { String(it.readNBytes(4)) } == "Cr24") "пакет скачан, ${file.length() / 1024} КБ" else throw Unexpected("вместо пакета расширения пришло что-то другое")
        },
        Check("Значки Яндекса", "значки сайтов в подсказках", "web/Services.kt") {
            val size = picture("${ServiceIcons.SOURCE}https://github.com/?size=32").size
            if (size > 100) "значок github.com получен, $size байт" else throw Unexpected("вместо значка github.com пришла пустая картинка")
        },
        Check("Значки сервисов Google (gstatic)", "значки Gmail, Диска, Таблиц и других", "web/Services.kt") {
            val icons = listOf("google", "гугл").flatMap(Services::own).filter { it.icon != null }.distinctBy { it.icon }
            val bad = icons.mapNotNull { s -> try { picture(s.icon!!); null } catch (e: Exception) { "${s.text} — ${reason(e)}" } }
            if (icons.isEmpty()) throw Unexpected("в списке сервисов не нашлось ни одного значка")
            if (bad.isEmpty()) "получено значков: ${icons.size}" else throw Unexpected("не загрузилось ${bad.size} из ${icons.size}: ${bad.joinToString("; ")}")
        },
        // No report is sent: every check would add an error to the project.
        Check("BugSnag", "отчёты об ошибках не дойдут до разработчика", "errors/ErrorQueue.kt") {
            val c = open(ErrorQueue.ENDPOINT)
            if (c.responseCode >= 500) throw Unexpected(status(c.responseCode))
            "сервер отвечает (пробный отчёт не отправляется, ключ не проверяется)"
        },
    )

    @Test fun services() {
        val pool = Executors.newFixedThreadPool(8)
        val results = try { pool.invokeAll(checks.map { Callable { run(it) } }).map { it.get() } } finally { pool.shutdown() }
        val out = StringBuilder("\nПроверка внешних сервисов MyBrowser (Android)\n\n")
        for (r in results) {
            val mark = when (r.error) { null -> "[  OK  ]"; is CannotTell -> "[  ??  ]"; else -> "[ СБОЙ ]" }
            out.append("  $mark ${r.check.name}")
            if (r.error == null) out.append(" — ${r.text}\n")
            else out.append("\n           Почему:         ${r.text}\n           Чего не будет:  ${r.check.loss}\n           Где в коде:     ${r.check.code}\n")
        }
        val unknown = results.filter { it.error is CannotTell }
        val broken = results.filter { it.error != null && it.error !is CannotTell }
        out.append(when {
            broken.size == results.size -> "\nИТОГ: не ответил ни один сервис — похоже, нет интернета или мешает VPN/прокси.\n"
            broken.isNotEmpty() -> "\nИТОГ: работает ${results.size - broken.size - unknown.size} из ${results.size}. Отвалились: ${broken.joinToString { it.check.name }}.\n"
            unknown.isEmpty() -> "\nИТОГ: все ${results.size} проверок прошли.\n"
            else -> "\nИТОГ: сбоев нет.\n"
        })
        if (unknown.isNotEmpty()) out.append("Не удалось проверить: ${unknown.joinToString { it.check.name }}.\n")
        File(System.getProperty("services.report")!!).apply { parentFile!!.mkdirs() }.writeText(out.toString())
        if (broken.isNotEmpty()) fail("Отвалились: ${broken.joinToString { it.check.name }}")
    }

    /** A chance break of the connection isn't a failure yet: one more try. */
    private fun run(check: Check): Result {
        var again = true
        while (true) try {
            return Result(check, null, check.run())
        } catch (e: Exception) {
            if (!again || e is CannotTell || e is Unexpected) return Result(check, e, reason(e))
            again = false
            Thread.sleep(1000)
        }
    }

    private fun reason(e: Throwable): String = when (e) {
        is Unexpected, is CannotTell -> e.message!!
        is Translator.Refused -> status(Regex("\\d{3}").find(e.message!!)!!.value.toInt())
        is UnknownHostException -> "адрес сервиса не находится: нет интернета, сбой DNS или адрес убрали (${e.message})"
        is SSLException -> "защищённое соединение оборвано: обычно так выглядит блокировка у провайдера, реже — антивирус или VPN (${e.message})"
        is InterruptedIOException -> "сервис не ответил вовремя: лежит, сильно тормозит или его блокирует сеть"
        is ConnectException -> "не удалось подключиться: сервис лежит или его блокирует сеть (${e.message})"
        is SocketException -> "соединение оборвалось: сервис лежит или его блокирует сеть (${e.message})"
        is FileNotFoundException -> status(404)
        is JSONException -> "сервис ответил, но формат ответа изменился — программа его не понимает (${e.message})"
        else -> {
            val code = Regex("(?:HTTP|code:?|answered) (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toInt()
            if (code != null) status(code)
            else if (e.cause is JSONException) "сервис ответил, но формат ответа изменился — программа его не понимает (${e.message})"
            else "${e.javaClass.simpleName}: ${e.message}" + (e.cause?.let { " ← ${reason(it)}" } ?: "")
        }
    }

    private fun status(code: Int) = when (code) {
        401, 403 -> "сервис отказал в доступе (HTTP $code): закрыл этот адрес для посторонних или блокирует нас"
        404, 410 -> "такого адреса у сервиса больше нет (HTTP $code): его убрали или перенесли"
        429 -> "слишком много запросов (HTTP 429): сервис временно ограничил нас, попробуйте позже"
        400, 405, 415, 422 -> "сервис не принял запрос (HTTP $code): скорее всего, изменились его правила"
        in 500..599 -> "поломка на стороне сервиса (HTTP $code), попробуйте позже"
        else -> "неожиданный ответ (HTTP $code)"
    }

    private fun suggest(engine: SearchEngine): String {
        val list = Suggest.fetch(engine, "погода", agent)
        return if (list.isEmpty()) throw Unexpected("на слово «погода» не пришло ни одной подсказки: изменился формат ответа или сервис нас ограничил") else "«погода» → «${list[0].text}» и ещё ${list.size - 1}"
    }

    /** An engine may not know the site for one word — that isn't a failure. */
    private fun sites(source: String): String = listOf("авито", "вконтакте", "фигма").firstNotNullOfOrNull { q ->
        Services.parse(Suggest.get(source + java.net.URLEncoder.encode(q, "UTF-8"), agent, 4000)).firstOrNull()?.let { "«$q» → ${it.url}" }
    } ?: throw Unexpected("ссылок на сайты в подсказках больше нет: изменился формат ответа или сервис перестал их отдавать")

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12_000
        readTimeout = 12_000
        setRequestProperty("User-Agent", agent)
    }

    private fun picture(url: String): ByteArray {
        val c = open(url)
        if (c.responseCode != 200) throw Unexpected(status(c.responseCode))
        if (c.contentType?.startsWith("image/") != true) throw Unexpected("вместо картинки пришло ${c.contentType}")
        return c.inputStream.use { it.readBytes() }
    }

    private fun yandex(url: String): String {
        val c = open(url)
        val code = c.responseCode
        if ("captcha" in c.url.path) throw CannotTell("Яндекс принял проверку за робота и просит капчу; в самом браузере поиск может работать")
        if (code != 200) throw Unexpected(status(code))
        return c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
    }

    /** Lens has taken the picture — it sends to the page of results. */
    private fun lens(url: String, image: ByteArray?): String {
        val c = open(url)
        c.instanceFollowRedirects = false
        if (image != null) {
            val b = "----MyBrowserCheck"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
            c.outputStream.use {
                it.write("--$b\r\nContent-Disposition: form-data; name=\"encoded_image\"; filename=\"image.png\"\r\nContent-Type: image/png\r\n\r\n".toByteArray())
                it.write(image)
                it.write("\r\n--$b\r\nContent-Disposition: form-data; name=\"processed_image_dimensions\"\r\n\r\n96,96\r\n--$b--\r\n".toByteArray())
            }
        }
        val code = c.responseCode
        val to = c.getHeaderField("Location") ?: throw Unexpected(if (code == 200) "Lens не отправил на страницу результатов" else status(code))
        if ("/sorry/" in to) throw CannotTell("Google принял проверку за робота и просит капчу; в самом браузере поиск может работать")
        return if ("vsrid=" in to) "картинка принята, результаты готовы" else throw Unexpected("Lens отправляет не на результаты поиска, а сюда: ${to.take(120)}")
    }

    private companion object {
        const val PICTURE = "https://www.gstatic.com/images/branding/product/2x/gmail_2020q4_48dp.png"
        /** Google Translate: small and hardly likely to leave the store. */
        const val EXTENSION = "aapbdbdomjkkjkaonfhkkikfgjllcleb"
        const val ENGINE = "149.0.0.0"
    }
}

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
        Check("Google Translate", "page translation", "web/Translator.kt") {
            val got = Translator.translate(listOf(listOf(TextPart("Good morning", bare = true, keep = false))), "en", "ru", agent)[0][0]
            if (got.any { it in 'а'..'я' }) "«Good morning» → «$got»" else throw Unexpected("instead of a translation got «$got»")
        },
        Check("Google suggestions", "suggestions when searching with Google", "web/Suggest.kt") { suggest(SearchEngine.Google) },
        Check("Yandex suggestions", "suggestions when searching with Yandex", "web/Suggest.kt") { suggest(SearchEngine.Yandex) },
        Check("Popular sites from Google", "some of the sites in suggestions", "web/Services.kt") { sites(Services.GOOGLE) },
        Check("Popular sites from Yandex", "some of the sites in suggestions", "web/Services.kt") { sites(Services.YANDEX) },
        Check("Google Lens: sending a photo", "search by photo in Google", "web/PhotoSearch.kt") { lens(PhotoSearch.GOOGLE_FORM.replace("&amp;", "&") + System.currentTimeMillis(), picture(PICTURE)) },
        Check("Google Lens: search by address", "search for a picture from a page in Google", "web/Address.kt") { lens(imageSearchUrl(SearchEngine.Google, PICTURE), null) },
        Check("Yandex Images: page for a photo", "search by photo in Yandex", "web/PhotoSearch.kt") {
            if (Regex("<input[^>]*type=\"?file").containsMatchIn(yandex(PhotoSearch.YANDEX))) "the page opened, it accepts pictures"
            else throw Unexpected("the page opened, but it has no picture field: Yandex has redone it")
        },
        Check("Yandex Images: search by address", "search for a picture from a page in Yandex", "web/Address.kt") {
            if ("cbir_id" in yandex(imageSearchUrl(SearchEngine.Yandex, PICTURE))) "results found" else throw Unexpected("the page opened, but it has no picture search results")
        },
        Check("Open-Meteo: weather", "weather on the main screen", "web/OpenMeteo.kt") { "Moscow, ${OpenMeteo.weather(City("Moscow", "Russia", 55.75, 37.62), 0).degrees(false)}" },
        Check("Open-Meteo: city search", "choosing the city for weather", "web/OpenMeteo.kt") {
            OpenMeteo.cities("Казань").firstOrNull { it.name == "Казань" }?.let { "Казань, ${it.region}" } ?: throw Unexpected("the city «Казань» was not found")
        },
        Check("Chrome Web Store: updates", "extension updates", "ext/WebStore.kt") {
            if (EXTENSION in WebStore.newer(mapOf(EXTENSION to "0.0.1"), ENGINE, agent)) "a new version of Google Translate is visible" else throw Unexpected("the server did not name a new version of the extension")
        },
        Check("Chrome Web Store: download", "installing extensions", "ext/WebStore.kt") {
            val file = File(tmp.root, "a.crx")
            WebStore.download(EXTENSION, ENGINE, agent, file) { _, _ -> }
            if (file.inputStream().use { String(it.readNBytes(4)) } == "Cr24") "package downloaded, ${file.length() / 1024} KB" else throw Unexpected("instead of an extension package got something else")
        },
        Check("Yandex icons", "site icons in suggestions", "web/Services.kt") {
            val size = picture("${ServiceIcons.SOURCE}https://github.com/?size=32").size
            if (size > 100) "got the github.com icon, $size bytes" else throw Unexpected("instead of the github.com icon got an empty picture")
        },
        Check("Google service icons (gstatic)", "icons of Gmail, Drive, Sheets and others", "web/Services.kt") {
            val icons = listOf("google", "гугл").flatMap(Services::own).filter { it.icon != null }.distinctBy { it.icon }
            val bad = icons.mapNotNull { s -> try { picture(s.icon!!); null } catch (e: Exception) { "${s.text} — ${reason(e)}" } }
            if (icons.isEmpty()) throw Unexpected("no icon was found in the list of services")
            if (bad.isEmpty()) "icons received: ${icons.size}" else throw Unexpected("${bad.size} of ${icons.size} did not load: ${bad.joinToString("; ")}")
        },
        // No report is sent: every check would add an error to the project.
        Check("BugSnag", "error reports will not reach the developer", "errors/ErrorQueue.kt") {
            val c = open(ErrorQueue.ENDPOINT)
            if (c.responseCode >= 500) throw Unexpected(status(c.responseCode))
            "the server answers (no trial report is sent, the key is not checked)"
        },
    )

    @Test fun services() {
        val pool = Executors.newFixedThreadPool(8)
        val results = try { pool.invokeAll(checks.map { Callable { run(it) } }).map { it.get() } } finally { pool.shutdown() }
        val out = StringBuilder("\nCheck of MyBrowser external services (Android)\n\n")
        for (r in results) {
            val mark = when (r.error) { null -> "[  OK  ]"; is CannotTell -> "[  ??  ]"; else -> "[ FAIL ]" }
            out.append("  $mark ${r.check.name}")
            if (r.error == null) out.append(" — ${r.text}\n")
            else out.append("\n           Why:            ${r.text}\n           What is lost:   ${r.check.loss}\n           Where in code:  ${r.check.code}\n")
        }
        val unknown = results.filter { it.error is CannotTell }
        val broken = results.filter { it.error != null && it.error !is CannotTell }
        out.append(when {
            broken.size == results.size -> "\nRESULT: no service answered: it looks like there is no internet, or a VPN/proxy is in the way.\n"
            broken.isNotEmpty() -> "\nRESULT: ${results.size - broken.size - unknown.size} of ${results.size} work. Broken: ${broken.joinToString { it.check.name }}.\n"
            unknown.isEmpty() -> "\nRESULT: all ${results.size} checks passed.\n"
            else -> "\nRESULT: no failures.\n"
        })
        if (unknown.isNotEmpty()) out.append("Could not check: ${unknown.joinToString { it.check.name }}.\n")
        File(System.getProperty("services.report")!!).apply { parentFile!!.mkdirs() }.writeText(out.toString())
        if (broken.isNotEmpty()) fail("Broken: ${broken.joinToString { it.check.name }}")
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
        is UnknownHostException -> "the service address is not found: no internet, a DNS failure or the address was removed (${e.message})"
        is SSLException -> "the secure connection was cut: this is usually what blocking by the provider looks like, less often an antivirus or VPN (${e.message})"
        is InterruptedIOException -> "the service did not answer in time: it is down, very slow or blocked by the network"
        is ConnectException -> "could not connect: the service is down or blocked by the network (${e.message})"
        is SocketException -> "the connection broke: the service is down or blocked by the network (${e.message})"
        is FileNotFoundException -> status(404)
        is JSONException -> "the service answered, but the response format changed: the program does not understand it (${e.message})"
        else -> {
            val code = Regex("(?:HTTP|code:?|answered) (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toInt()
            if (code != null) status(code)
            else if (e.cause is JSONException) "the service answered, but the response format changed: the program does not understand it (${e.message})"
            else "${e.javaClass.simpleName}: ${e.message}" + (e.cause?.let { " ← ${reason(it)}" } ?: "")
        }
    }

    private fun status(code: Int) = when (code) {
        401, 403 -> "the service denied access (HTTP $code): it closed this address to outsiders or blocks us"
        404, 410 -> "the service no longer has this address (HTTP $code): it was removed or moved"
        429 -> "too many requests (HTTP 429): the service has limited us for a while, try later"
        400, 405, 415, 422 -> "the service did not accept the request (HTTP $code): most likely its rules changed"
        in 500..599 -> "a failure on the service side (HTTP $code), try later"
        else -> "unexpected response (HTTP $code)"
    }

    private fun suggest(engine: SearchEngine): String {
        val list = Suggest.fetch(engine, "погода", agent)
        return if (list.isEmpty()) throw Unexpected("not a single suggestion came for the word «погода»: the response format changed or the service limited us") else "«погода» → «${list[0].text}» and ${list.size - 1} more"
    }

    /** An engine may not know the site for one word — that isn't a failure. */
    private fun sites(source: String): String = listOf("авито", "вконтакте", "фигма").firstNotNullOfOrNull { q ->
        Services.parse(Suggest.get(source + java.net.URLEncoder.encode(q, "UTF-8"), agent, 4000)).firstOrNull()?.let { "«$q» → ${it.url}" }
    } ?: throw Unexpected("there are no more links to sites in the suggestions: the response format changed or the service stopped returning them")

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12_000
        readTimeout = 12_000
        setRequestProperty("User-Agent", agent)
    }

    private fun picture(url: String): ByteArray {
        val c = open(url)
        if (c.responseCode != 200) throw Unexpected(status(c.responseCode))
        if (c.contentType?.startsWith("image/") != true) throw Unexpected("instead of a picture got ${c.contentType}")
        return c.inputStream.use { it.readBytes() }
    }

    private fun yandex(url: String): String {
        val c = open(url)
        val code = c.responseCode
        if ("captcha" in c.url.path) throw CannotTell("Yandex took the check for a robot and asks for a captcha; in the browser itself search may work")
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
        val to = c.getHeaderField("Location") ?: throw Unexpected(if (code == 200) "Lens did not redirect to the results page" else status(code))
        if ("/sorry/" in to) throw CannotTell("Google took the check for a robot and asks for a captcha; in the browser itself search may work")
        return if ("vsrid=" in to) "the picture was accepted, results are ready" else throw Unexpected("Lens redirects not to search results but here: ${to.take(120)}")
    }

    private companion object {
        const val PICTURE = "https://www.gstatic.com/images/branding/product/2x/gmail_2020q4_48dp.png"
        /** Google Translate: small and hardly likely to leave the store. */
        const val EXTENSION = "aapbdbdomjkkjkaonfhkkikfgjllcleb"
        const val ENGINE = "149.0.0.0"
    }
}

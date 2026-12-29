package com.lokal.browser.web

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lokal.browser.data.Recent
import com.lokal.browser.l10n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.IOException
import java.net.URI

/**
 * Popular services among the suggestions (PC SiteSuggest.cs, ServiceList.cs): a short or Russian name → vk.ru, figma.com. Links to sites come with the
 * search engines' suggestions; both are asked whatever is chosen for searching, each doesn't know everything. What neither gives, or gives
 * wrong, is in a small list of our own, which wins. The list is a copy of the PC's: change both.
 */
object Services {
    private const val MAX = 4
    private const val TIMEOUT_MS = 1500
    internal val GOOGLE get() = "https://suggestqueries.google.com/complete/search?client=chrome&hl=${L.web}&ie=utf-8&oe=utf-8&q="
    internal val YANDEX get() = "https://suggest.yandex.ru/suggest-browser?uil=${L.web}&part="
    private val ENDS = listOf(" | ", ": ", " – ", " — ", " - ")

    /** [names] — how it is typed, in lower case. The order is the importance. */
    private class Entry(val title: () -> String, val url: String, names: String, val icon: String? = null) {
        val names = names.split(',')
    }

    /** Typed whole — first, then those whose name begins so, then those with such a word (Russian for "disk" → Google Drive, Yandex Disk). */
    fun own(typed: String): List<Suggestion> {
        val variants = listOf(typed.lowercase(), KeyboardLayout.toRussian(typed), KeyboardLayout.toEnglish(typed)).distinct()
        return ALL.map { it to rank(it.names, variants) }.filter { it.second > 0 }.sortedByDescending { it.second }
            .map { (e, _) -> Suggestion(Suggestion.Kind.Service, e.title(), e.url, e.icon) }
    }

    private fun rank(names: List<String>, typed: List<String>): Int = names.maxOf { name ->
        typed.maxOf { t ->
            when {
                name == t -> 3
                t.length < 3 -> 0 // two letters would suit too many
                name.startsWith(t) -> 2
                " $t" in name -> 1
                else -> 0
            }
        }
    }

    /** Both engines answer `["typed", ["suggestion or address", …], ["name", …], …]`. A service is the main page of a site; sections are skipped. */
    fun parse(json: String): List<Suggestion> {
        val root = JSONArray(json)
        val list = root.optJSONArray(1) ?: return emptyList()
        val names = root.optJSONArray(2) ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val url = (list.opt(i) as? String)?.takeIf(::isWebUrl) ?: return@mapNotNull null
            val u = runCatching { URI(url) }.getOrNull() ?: return@mapNotNull null
            if (u.host == null || u.rawUserInfo != null || u.rawQuery != null || u.rawPath.orEmpty() !in setOf("", "/") || LocalNetwork.isLocalName(u.host)) return@mapNotNull null
            val name = (names.opt(i) as? String).orEmpty()
            val end = ENDS.map { name.indexOf(it) }.filter { it > 0 }.minOrNull() ?: name.length
            Suggestion(Suggestion.Kind.Service, name.take(end).trim().ifEmpty { hostOf(url) }, url)
        }.distinctBy { hostOf(it.url!!) }
    }

    /** Named by both engines — higher. [yandex] is first: its names are in the language asked for. */
    fun merge(own: List<Suggestion>, yandex: List<Suggestion>, google: List<Suggestion>): List<Suggestion> {
        val asked = (yandex + google).groupBy { hostOf(it.url!!) }.entries.sortedByDescending { it.value.size }
            .map { (host, same) -> same.firstOrNull { it.text != host } ?: same.first() }
        return (own + asked.filter { a -> own.none { isSame(it, a) } }).distinctBy { address(it.url!!) }.take(MAX)
    }

    /** The engine sent the same service under another address: Gmail — gmail.com, while the list has mail.google.com. */
    private fun isSame(own: Suggestion, other: Suggestion) = ALL.any { it.url == own.url && other.text.lowercase() in it.names }

    /** To show and to compare: pages of one site (yandex.ru/maps, yandex.ru/pogoda) — with the section. */
    fun address(url: String): String = hostOf(url) + url.substringAfter("://").substringAfter('/', "").substringBefore('?').trimEnd('/').let { if (it.isEmpty()) "" else "/$it" }

    private val known = object : LinkedHashMap<String, List<Suggestion>>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Suggestion>>) = size > 300
    }

    /** Asks both engines; on the main thread. Without the net — only our own list. */
    suspend fun find(typed: String, userAgent: String): List<Suggestion> {
        val question = "${L.language} $typed"
        known[question]?.let { return it }
        val (yandex, google) = coroutineScope {
            val a = async(Dispatchers.IO) { ask(YANDEX + encode(typed), userAgent) }
            val b = async(Dispatchers.IO) { ask(GOOGLE + encode(typed), userAgent) }
            a.await() to b.await()
        }
        val found = merge(own(typed), yandex.orEmpty(), google.orEmpty())
        // Not answered — to be asked next time.
        if (yandex != null && google != null) known[question] = found
        return found
    }

    private fun ask(url: String, userAgent: String): List<Suggestion>? = try {
        parse(Suggest.get(url, userAgent, TIMEOUT_MS))
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    private val ALL = listOf(
        Entry({ "Google" }, "https://www.google.com/", "гугл,google"),
        Entry({ L.t("services.yandex") }, "https://ya.ru/", "яндекс,yandex"),
        Entry({ L.t("services.gmail") }, "https://mail.google.com/", "гугл почта,google почта,google mail,gmail,гмайл,гмейл,джимейл,почта гугл", "https://www.gstatic.com/images/branding/product/2x/gmail_2020q4_48dp.png"),
        Entry({ L.t("services.google_drive") }, "https://drive.google.com/", "гугл диск,google диск,google drive,гугл драйв,диск гугл", "https://ssl.gstatic.com/images/branding/product/2x/drive_2020q4_48dp.png"),
        Entry({ L.t("services.google_docs") }, "https://docs.google.com/document/", "гугл документы,гугл докс,google документы,google docs", "https://ssl.gstatic.com/docs/documents/images/kix-favicon-2023q4.ico"),
        Entry({ L.t("services.google_sheets") }, "https://docs.google.com/spreadsheets/", "гугл таблицы,гугл шитс,google таблицы,google sheets", "https://ssl.gstatic.com/docs/spreadsheets/favicon3.ico"),
        Entry({ L.t("services.google_slides") }, "https://docs.google.com/presentation/", "гугл презентации,гугл слайды,google презентации,google slides", "https://ssl.gstatic.com/docs/presentations/images/favicon-2023q4.ico"),
        Entry({ L.t("services.google_forms") }, "https://docs.google.com/forms/", "гугл формы,google формы,google forms", "https://ssl.gstatic.com/docs/spreadsheets/forms/favicon_qp2.png"),
        Entry({ "Google Meet" }, "https://meet.google.com/", "гугл мит,гугл митс,google meet"),
        Entry({ L.t("services.google_calendar") }, "https://calendar.google.com/", "гугл календарь,google календарь,google calendar", "https://ssl.gstatic.com/calendar/images/dynamiclogo_2020q4/calendar_31_2x.png"),
        Entry({ L.t("services.google_maps") }, "https://www.google.com/maps/", "гугл карты,гугл мапс,google карты,google maps", "https://ssl.gstatic.com/images/branding/product/2x/maps_48dp.png"),
        Entry({ L.t("services.google_translate") }, "https://translate.google.com/", "гугл переводчик,гугл транслейт,google переводчик,google translate", "https://ssl.gstatic.com/images/branding/product/2x/translate_48dp.png"),
        Entry({ L.t("services.google_images") }, "https://images.google.com/", "гугл картинки,гугл имейджес,google картинки,google images,картинки гугл"),
        Entry({ L.t("services.google_photos") }, "https://photos.google.com/", "гугл фото,google фото,google photos", "https://ssl.gstatic.com/images/branding/product/2x/photos_48dp.png"),
        Entry({ "Google Keep" }, "https://keep.google.com/", "гугл кип,гугл заметки,google keep", "https://ssl.gstatic.com/keep/icon_2020q4v2_128.png"),
        Entry({ "Google Play" }, "https://play.google.com/store", "гугл плей,google play,плей маркет,play market"),
        Entry({ L.t("services.google_account") }, "https://myaccount.google.com/", "гугл аккаунт,google аккаунт,google account,аккаунт гугл"),
        Entry({ "Gemini" }, "https://gemini.google.com/", "gemini,гемини,джемини"),
        Entry({ "NotebookLM" }, "https://notebooklm.google.com/", "notebooklm,ноутбук лм"),
        Entry({ L.t("services.chrome_web_store") }, "https://chromewebstore.google.com/", "chrome web store,магазин chrome,магазин хром,расширения chrome"),
        Entry({ L.t("services.yandex_mail") }, "https://mail.yandex.ru/", "яндекс почта,yandex почта,yandex mail,почта яндекс"),
        Entry({ L.t("services.yandex_disk") }, "https://disk.yandex.ru/", "яндекс диск,yandex диск,yandex disk,диск яндекс"),
        Entry({ L.t("services.yandex_maps") }, "https://yandex.ru/maps/", "яндекс карты,yandex карты,yandex maps"),
        Entry({ L.t("services.yandex_market") }, "https://market.yandex.ru/", "яндекс маркет,yandex market"),
        Entry({ L.t("services.yandex_weather") }, "https://yandex.ru/pogoda/", "яндекс погода,yandex погода"),
        Entry({ L.t("services.yandex_telemost") }, "https://telemost.yandex.ru/", "телемост,яндекс телемост"),
        Entry({ L.t("services.yandex_calendar") }, "https://calendar.yandex.ru/", "яндекс календарь"),
        Entry({ L.t("services.yandex_documents") }, "https://docs.yandex.ru/", "яндекс документы"),
        Entry({ L.t("services.yandex_images") }, "https://yandex.ru/images/", "яндекс картинки"),
        Entry({ L.t("services.yandex_taxi") }, "https://taxi.yandex.ru/", "яндекс такси,яндекс go,яндекс го"),
        Entry({ L.t("services.yandex_travel") }, "https://travel.yandex.ru/", "яндекс путешествия"),
        Entry({ "ChatGPT" }, "https://chatgpt.com/", "chatgpt,chat gpt,чат гпт,чатгпт,чат жпт,гпт"),
        Entry({ "Notion" }, "https://www.notion.com/", "notion,нотион,ноушен,ноушн"),
        Entry({ "Slack" }, "https://app.slack.com/", "slack,слак,слэк"),
        Entry({ "Asana" }, "https://app.asana.com/", "asana,асана"),
        Entry({ "Miro" }, "https://miro.com/", "miro,миро"),
        Entry({ "Trello" }, "https://trello.com/", "trello,трелло"),
        Entry({ "Jira" }, "https://www.atlassian.com/software/jira", "jira,джира,жира"),
        Entry({ "Zoom" }, "https://zoom.us/", "zoom,зум"),
        Entry({ "Microsoft Teams" }, "https://teams.microsoft.com/", "teams,microsoft teams,тимс"),
        Entry({ "GitLab" }, "https://gitlab.com/", "gitlab,гитлаб"),
        Entry({ "Stack Overflow" }, "https://stackoverflow.com/", "stackoverflow,stack overflow,стак оверфлоу,стековерфлоу"),
        Entry({ "Canva" }, "https://www.canva.com/", "canva,канва"),
        Entry({ L.t("services.photoshop_online") }, "https://photoshop.adobe.com/", "photoshop,фотошоп онлайн"),
        Entry({ "DeepL" }, "https://www.deepl.com/translator", "deepl,дипл"),
        Entry({ "Unity Asset Store" }, "https://assetstore.unity.com/", "unity asset store,asset store,юнити ассет стор,ассет стор"),
        Entry({ "Facebook" }, "https://www.facebook.com/", "facebook,фейсбук,фб"),
        Entry({ "X (Twitter)" }, "https://x.com/", "twitter,твиттер"),
        Entry({ "TikTok" }, "https://www.tiktok.com/", "tiktok,тикток,тик ток"),
        Entry({ "Twitch" }, "https://www.twitch.tv/", "twitch,твич"),
        Entry({ "Steam" }, "https://store.steampowered.com/", "steam,стим"),
        Entry({ L.t("services.wikipedia") }, "https://ru.wikipedia.org/", "википедия,wikipedia,вики"),
        Entry({ L.t("services.mail_ru") }, "https://e.mail.ru/", "майл ру,майл почта,почта майл,mail ru"),
        Entry({ L.t("services.hh_ru") }, "https://hh.ru/", "хедхантер,headhunter,хх ру"),
        Entry({ L.t("services.double_gis") }, "https://2gis.ru/", "2гис,2gis,дубльгис"),
    )
}

/**
 * Icons of the services: the saved one, if the site has been opened, otherwise from Yandex's collection — the site itself isn't asked, it
 * has only been suggested. Kept in memory only.
 */
object ServiceIcons {
    internal const val SOURCE = "https://favicon.yandex.net/favicon/v2/"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val icons = mutableStateMapOf<String, ImageBitmap>()
    private val recent = Recent<String>(100)
    private val asked = HashSet<String>()

    /** Sections of a site (Google Sheets, Yandex Maps) have icons of their own. */
    private fun isWhole(s: Suggestion) = s.icon == null && '/' !in Services.address(s.url!!)

    fun of(s: Suggestion): ImageBitmap? = (if (isWhole(s)) SiteIcons.of(s.url!!) else null) ?: icons[s.url!!]

    fun request(s: Suggestion) {
        val url = s.url ?: return
        if (isWhole(s)) SiteIcons.request(url, fetch = false)
        recent.touch(url)?.let { icons.remove(it); asked.remove(it) }
        if (!asked.add(url)) return
        scope.launch {
            // No icon — an empty picture of one pixel comes.
            val icon = withContext(Dispatchers.IO) { IconFetch.one(s.icon ?: "$SOURCE$url?size=32") }?.takeIf { it.width >= 8 }
            if (icon != null) icons[url] = icon.asImageBitmap() else asked.remove(url)
        }
    }
}

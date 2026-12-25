package com.lokal.browser.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.downloads.sizeText
import com.lokal.browser.errors.ErrorConsentText
import com.lokal.browser.ext.Extensions
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.web.DefaultBrowser
import com.lokal.browser.web.shortAddress

/** Settings (docs/PLAN.md, 1.12): the sections, each with its page; under the name — what is chosen there now. */
@Composable
fun SettingsScreen() = SettingsPage("Настройки") {
    val settings = AppData.settings
    val ours = isDefaultBrowser()
    Section(Lucide.Users, "Профили", "Открыт «${AppData.profile.name}», всего: ${AppData.profiles.items.size}", Screen.SetProfiles)
    Section(Lucide.RefreshCw, "Синхронизация", syncText(), Screen.Sync, if (SyncHub.isEnabled) syncTint() else Lk.text)
    Section(Lucide.Search, "Поиск", "${settings.searchEngine.title}, по картинке — ${settings.imageSearchEngine.title}", Screen.SetSearch)
    Section(Lucide.House, "Главный экран", "Столбиков: ${settings.homeColumns}, фон — ${if (settings.homeBackground == null) "стандартный" else "свой"}", Screen.SetHome)
    Section(Lucide.CloudSun, "Погода", if (settings.weatherOn) settings.weatherCity?.name ?: "Город не выбран" else "Не показывается", Screen.SetWeather)
    Section(Lucide.Puzzle, "Расширения", Extensions.installed.size.let { if (it == 0) "Не установлены" else "Установлено: $it" }, Screen.Extensions)
    Section(Lucide.ShieldCheck, "Сайты и разрешения", AppData.siteAnswers.items.size.let { if (it == 0) "Камера, микрофон, местоположение" else "Сайтов с ответами: $it" }, Screen.SetSites)
    Section(Lucide.Save, "Сохранённые страницы", AppData.saved.run { if (items.isEmpty()) "Открываются без интернета" else "Страниц: ${items.size}, занимают ${sizeText(size)}" }, Screen.SetSaved)
    Section(Lucide.Eraser, "Данные и очистка", "История, данные сайтов и кеш", Screen.SetData)
    Section(Lucide.Globe, "Браузер по умолчанию", if (ours) "MyBrowser" else "Другой браузер", Screen.SetDefault)
    Section(Lucide.Bug, "Отчёты об ошибках", if (settings.errorReports == true) "Отправляются" else "Не отправляются", Screen.SetReports)
    Section(Lucide.Info, "О программе", "MyBrowser ${version()}", Screen.SetAbout)
}

private val SearchEngine.title get() = when (this) { SearchEngine.Google -> "Google"; SearchEngine.Yandex -> "Яндекс" }

private fun version() = BrowserApp.instance.run { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }

/** It could be changed in the phone's settings meanwhile. */
@Composable
private fun isDefaultBrowser(): Boolean {
    var ours by remember { mutableStateOf(DefaultBrowser.isOurs()) }
    LifecycleResumeEffect(Unit) { ours = DefaultBrowser.isOurs(); onPauseOrDispose { } }
    return ours
}

@Composable
private fun Section(icon: ImageVector, name: String, now: String, screen: Screen, tint: Color = Lk.text) {
    Row(Modifier.fillMaxWidth().clickable { Ui.open(screen) }.padding(horizontal = 20.dp, vertical = 11.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(name, style = Lk.sansStyle(16.sp))
            Text(now, style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Lucide.ChevronRight, null, Modifier.size(20.dp), tint = Lk.muted)
    }
}

/** A page of the settings: its name, "Back" and what scrolls under them. */
@Composable
internal fun SettingsPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label("Назад"))
            Text(title, style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), content = content)
    }
}

@Composable
private fun PageButton(text: String, onClick: () -> Unit) = Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PillButton(text, onClick = onClick) }

@Composable
fun SearchSettings() = SettingsPage("Поиск") {
    val settings = AppData.settings
    SectionLabel("Поиск из строки адреса")
    for (e in listOf(SearchEngine.Google, SearchEngine.Yandex)) ChoiceRow(e.title, settings.searchEngine == e) { AppData.change { it.copy(searchEngine = e) } }
    SectionLabel("Подсказки", Modifier.padding(top = 12.dp))
    SwitchRow("Предлагать закладки", settings.suggestBookmarks) { on -> AppData.change { it.copy(suggestBookmarks = on) } }
    Hint("Подходящие закладки — первыми, когда вы набираете в строке поиска. Настройка общая с компьютером. Популярные сервисы предлагаются всегда.")
    SectionLabel("Поиск по картинке", Modifier.padding(top = 12.dp))
    for (e in listOf(SearchEngine.Yandex, SearchEngine.Google)) ChoiceRow(e.title, settings.imageSearchEngine == e) { AppData.change { it.copy(imageSearchEngine = e) } }
}

/** The same as in the menu of the main screen's background. */
@Composable
fun HomeSettings() = SettingsPage("Главный экран") {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) Backgrounds.choose(uri) }
    ColumnsRow()
    Hint("Кнопки сайтов появляются, если потянуть главный экран вниз. В два столбика они — капсулы с названием внутри.")
    PageButton("Изменить кнопки") { Ui.open(Screen.EditButtons) }
    SectionLabel("Фон", Modifier.padding(top = 12.dp))
    PageButton("Сменить фон") { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    if (AppData.settings.homeBackground != null) PageButton("Вернуть стандартный фон") { Backgrounds.reset() }
}

@Composable
fun SitesSettings() = SettingsPage("Сайты и разрешения") { SiteAnswersList() }

@Composable
fun DataSettings() = SettingsPage("Данные и очистка") {
    var clearing by rememberSaveable { mutableStateOf(false) }
    Hint("История, данные сайтов и кеш")
    PageButton("Очистить…") { clearing = true }
    if (clearing) ClearDataDialog { clearing = false }
}

@Composable
fun DefaultBrowserSettings() = SettingsPage("Браузер по умолчанию") {
    if (isDefaultBrowser()) Hint("Ссылки из других программ открываются в MyBrowser") else {
        Hint("Ссылки из других программ открывает другой браузер")
        PageButton("Сделать MyBrowser") { DefaultBrowser.ask() }
    }
}

@Composable
fun ReportsSettings() = SettingsPage("Отчёты об ошибках") {
    SwitchRow("Отправлять анонимные отчёты", AppData.settings.errorReports == true, ::setErrorReports)
    Hint(ErrorConsentText.WHAT)
}

@Composable
fun AboutSettings() = SettingsPage("О программе") { Hint("MyBrowser ${version()}") }

/** What sites were allowed and refused; taken off the list — the site asks again. */
@Composable
private fun SiteAnswersList() {
    val sites = AppData.siteAnswers.items
    if (sites.isEmpty()) Hint("Здесь появятся сайты, которые просили камеру, микрофон, местоположение или защищённое видео")
    Column(Modifier.animateContentSize(Motion.move())) {
        for ((site, answers) in sites) key(site) {
            Row(Modifier.fillMaxWidth().appear(1f).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(shortAddress(site), style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    fun names(allowed: Boolean) = answers.filterValues { it == allowed }.keys.joinToString(", ") {
                        when (it) {
                            SiteAccess.Camera -> "камера"
                            SiteAccess.Microphone -> "микрофон"
                            SiteAccess.Location -> "местоположение"
                            SiteAccess.ProtectedVideo -> "защищённое видео"
                        }
                    }
                    val text = listOf("Можно: " to names(true), "Нельзя: " to names(false)).filter { it.second.isNotEmpty() }.joinToString(". ") { it.first + it.second }
                    Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted))
                }
                IconBtn(Lucide.X, { AppData.changeSiteAnswers { it.without(site) } }, Modifier.label("Забыть ответ"), tint = Lk.muted, size = 20.dp)
            }
        }
    }
}

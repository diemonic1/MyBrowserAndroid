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
import androidx.compose.runtime.produceState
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
import com.lokal.browser.data.AppData
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.downloads.sizeText
import com.lokal.browser.errors.ErrorConsentText
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.L
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.updates.Updates
import com.lokal.browser.web.DefaultBrowser
import com.lokal.browser.web.Eco
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings (docs/SPEC.md, 12): the sections, each with its page; under the name — what is chosen there now. */
@Composable
fun SettingsScreen() = SettingsPage(L.t("settings.title")) {
    val settings = AppData.settings
    val ours = isDefaultBrowser()
    // The first and with a flag: to be found by those who have switched to a language they cannot read.
    Section(Lucide.Languages, L.t("settings.language.title"), if (L.isChosen) L.current.name else L.t("settings.language.system"), Screen.SetLanguage, flag = L.language)
    Section(Lucide.Users, L.t("profiles.title"), L.t("settings.profiles_now", "name" to AppData.profile.name, "count" to AppData.profiles.items.size), Screen.SetProfiles)
    Section(Lucide.RefreshCw, L.t("sync.title"), syncText(), Screen.Sync, if (SyncHub.isEnabled) syncTint() else Lk.text)
    Section(Lucide.Leaf, L.t("eco.title"), ecoText(), Screen.SetEco, ecoTint())
    Section(Lucide.Search, L.t("settings.search.title"), L.t("settings.search.now", "engine" to settings.searchEngine.title, "image_engine" to settings.imageSearchEngine.title), Screen.SetSearch)
    Section(Lucide.House, L.t("home.title"), if (settings.homeBackground == null) L.t("settings.home.now_standard", "count" to settings.homeColumns) else L.t("settings.home.now_own", "count" to settings.homeColumns), Screen.SetHome)
    Section(Lucide.CloudSun, L.t("weather.title"), if (settings.weatherOn) settings.weatherCity?.name ?: L.t("settings.weather_no_city") else L.t("settings.weather_off"), Screen.SetWeather)
    Section(Lucide.Puzzle, L.t("extensions.title"), Extensions.installed.size.let { if (it == 0) L.t("settings.extensions_none") else L.t("settings.extensions_count", "count" to it) }, Screen.Extensions)
    Section(Lucide.ShieldCheck, L.t("settings.sites.title"), AppData.siteAnswers.items.size.let { if (it == 0) L.t("settings.sites.now_none") else L.t("settings.sites.now_count", "count" to it) }, Screen.SetSites)
    Section(Lucide.Save, L.t("saved_pages.title"), AppData.saved.run { if (items.isEmpty()) L.t("settings.saved_none") else L.t("settings.saved_now", "count" to items.size, "size" to sizeText(size)) }, Screen.SetSaved)
    Section(Lucide.Eraser, L.t("settings.data.title"), L.t("settings.data.now"), Screen.SetData)
    Section(Lucide.Globe, L.t("settings.default_browser.title"), if (ours) "MyBrowser" else L.t("settings.default_browser.other"), Screen.SetDefault)
    Section(Lucide.Bug, L.t("settings.reports.title"), if (settings.errorReports == true) L.t("settings.reports.on") else L.t("settings.reports.off"), Screen.SetReports)
    Section(Lucide.Download, L.t("settings.updates.title"), if (settings.checkUpdates) L.t("settings.updates.on") else L.t("settings.updates.off"), Screen.SetUpdates)
    Section(Lucide.Info, L.t("settings.about.title"), "MyBrowser ${Updates.version}", Screen.SetAbout)
}

private val SearchEngine.title get() = when (this) { SearchEngine.Google -> "Google"; SearchEngine.Yandex -> L.t("search_engine.yandex") }

/** It could be changed in the phone's settings meanwhile. */
@Composable
private fun isDefaultBrowser(): Boolean {
    var ours by remember { mutableStateOf(DefaultBrowser.isOurs()) }
    LifecycleResumeEffect(Unit) { ours = DefaultBrowser.isOurs(); onPauseOrDispose { } }
    return ours
}

@Composable
private fun Section(icon: ImageVector, name: String, now: String, screen: Screen, tint: Color = Lk.text, flag: String? = null) {
    Row(Modifier.fillMaxWidth().clickable { Ui.open(screen) }.padding(horizontal = 20.dp, vertical = 11.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(name, style = Lk.sansStyle(16.sp))
            Text(now, style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (flag != null) LanguageFlag(flag, 26.dp)
        Icon(Lucide.ChevronRight, null, Modifier.size(20.dp), tint = Lk.muted)
    }
}

/** A page of the settings: its name, "Back" and what scrolls under them. */
@Composable
internal fun SettingsPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label(L.t("common.back")))
            Text(title, style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), content = content)
    }
}

@Composable
private fun PageButton(text: String, onClick: () -> Unit) = Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PillButton(text, onClick = onClick) }

@Composable
fun SearchSettings() = SettingsPage(L.t("settings.search.title")) {
    val settings = AppData.settings
    SectionLabel(L.t("settings.search.from_address"))
    for (e in listOf(SearchEngine.Google, SearchEngine.Yandex)) ChoiceRow(e.title, settings.searchEngine == e) { AppData.change { it.copy(searchEngine = e) } }
    SectionLabel(L.t("settings.search.suggestions"), Modifier.padding(top = 12.dp))
    SwitchRow(L.t("settings.search.suggest_bookmarks"), settings.suggestBookmarks) { on -> AppData.change { it.copy(suggestBookmarks = on) } }
    Hint(L.t("settings.search.suggest_bookmarks_hint"))
    SectionLabel(L.t("settings.search.by_image"), Modifier.padding(top = 12.dp))
    for (e in listOf(SearchEngine.Yandex, SearchEngine.Google)) ChoiceRow(e.title, settings.imageSearchEngine == e) { AppData.change { it.copy(imageSearchEngine = e) } }
}

/** The same as in the menu of the main screen's background. */
@Composable
fun HomeSettings() = SettingsPage(L.t("home.title")) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) Backgrounds.choose(uri) }
    ColumnsRow()
    Hint(L.t("settings.home.buttons_hint"))
    PageButton(L.t("home.edit_buttons")) { Ui.open(Screen.EditButtons) }
    SectionLabel(L.t("settings.home.background"), Modifier.padding(top = 12.dp))
    PageButton(L.t("home.change_background")) { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    if (AppData.settings.homeBackground != null) PageButton(L.t("home.reset_background")) { Backgrounds.reset() }
}

/** Everything there is a file for in assets/locales. The new language is seen at once; pages of sites stay as they are. */
@Composable
fun LanguageSettings() = SettingsPage(L.t("settings.language.title")) {
    val all by produceState(emptyList<L.Language>()) { value = withContext(Dispatchers.IO) { L.languages() } }
    ChoiceRow(L.t("settings.language.system"), !L.isChosen, { LanguageFlag(null, 24.dp) }) { setLanguage(null) }
    for (language in all) ChoiceRow(language.name, L.isChosen && L.language == language.code, { LanguageFlag(language.code, 24.dp) }) { setLanguage(language.code) }
}

private fun setLanguage(code: String?) {
    AppData.change { it.copy(language = code) }
    L.choose(code)
}

@Composable
fun SitesSettings() = SettingsPage(L.t("settings.sites.title")) { SiteAnswersList() }

@Composable
fun DataSettings() = SettingsPage(L.t("settings.data.title")) {
    var clearing by rememberSaveable { mutableStateOf(false) }
    Hint(L.t("settings.data.now"))
    PageButton(L.t("settings.data.clear")) { clearing = true }
    if (clearing) ClearDataDialog { clearing = false }
}

@Composable
fun DefaultBrowserSettings() = SettingsPage(L.t("settings.default_browser.title")) {
    if (isDefaultBrowser()) Hint(L.t("settings.default_browser.ours_hint")) else {
        Hint(L.t("settings.default_browser.other_hint"))
        PageButton(L.t("settings.default_browser.make")) { DefaultBrowser.ask() }
    }
}

@Composable
fun ReportsSettings() = SettingsPage(L.t("settings.reports.title")) {
    SwitchRow(L.t("settings.reports.send"), AppData.settings.errorReports == true, ::setErrorReports)
    Hint(ErrorConsentText.WHAT)
}

@Composable
fun UpdateSettings() = SettingsPage(L.t("settings.updates.title")) {
    SwitchRow(L.t("settings.updates.at_start"), AppData.settings.checkUpdates) { on -> AppData.change { it.copy(checkUpdates = on) } }
    Hint(L.t("settings.updates.at_start_hint"))
    Hint(L.t("settings.updates.installed", "version" to Updates.version))
    PageButton(L.t("settings.updates.check_now")) { Updates.checkNow() }
}

/** The leaf of the power saving mode is green while it is on, here and in the "☰" menu. */
internal fun ecoTint() = if (Eco.isOn) Color(0xFF5BC46A) else Lk.text
private fun ecoText() = if (Eco.isOn) L.t("eco.on") else L.t("eco.off")

@Composable
fun EcoSettings() = SettingsPage(L.t("eco.title")) {
    SwitchRow(L.t("eco.title"), Eco.isOn, Eco::set)
    Hint(L.t("eco.hint"))
    SectionLabel(L.t("eco.what"), Modifier.padding(top = 12.dp))
    Hint(L.t("eco.what_screen"))
    Hint(L.t("eco.what_tabs"))
    Hint(L.t("eco.what_network"))
    if (Eco.canDarken) {
        SectionLabel(L.t("eco.dark_section"), Modifier.padding(top = 12.dp))
        SwitchRow(L.t("eco.dark_pages"), AppData.settings.darkPages, Eco::setDarkPages)
        Hint(L.t("eco.dark_pages_hint"))
    }
}

@Composable
fun AboutSettings() = SettingsPage(L.t("settings.about.title")) { Hint("MyBrowser ${Updates.version}") }

/** What sites were allowed and refused; taken off the list — the site asks again. */
@Composable
private fun SiteAnswersList() {
    val sites = AppData.siteAnswers.items
    if (sites.isEmpty()) Hint(L.t("settings.sites.empty_hint"))
    Column(Modifier.animateContentSize(Motion.move())) {
        for ((site, answers) in sites) key(site) {
            Row(Modifier.fillMaxWidth().appear(1f).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(shortAddress(site), style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    fun names(allowed: Boolean) = answers.filterValues { it == allowed }.keys.joinToString(", ") {
                        when (it) {
                            SiteAccess.Camera -> L.t("sites.access.camera")
                            SiteAccess.Microphone -> L.t("sites.access.microphone")
                            SiteAccess.Location -> L.t("sites.access.location")
                            SiteAccess.ProtectedVideo -> L.t("sites.access.protected_video")
                        }
                    }
                    val text = listOfNotNull(
                        names(true).ifEmpty { null }?.let { L.t("settings.sites.allowed", "list" to it) },
                        names(false).ifEmpty { null }?.let { L.t("settings.sites.refused", "list" to it) },
                    ).joinToString(". ")
                    Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted))
                }
                IconBtn(Lucide.X, { AppData.changeSiteAnswers { it.without(site) } }, Modifier.label(L.t("settings.sites.forget")), tint = Lk.muted, size = 20.dp)
            }
        }
    }
}

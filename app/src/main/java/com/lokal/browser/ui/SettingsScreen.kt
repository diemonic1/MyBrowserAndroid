package com.lokal.browser.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.SearchEngine
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.errors.ErrorConsentText
import com.lokal.browser.web.DefaultBrowser
import com.lokal.browser.web.shortAddress

/** Settings (docs/PLAN.md, 1.12). */
@Composable
fun SettingsScreen() {
    val version = remember { BrowserApp.instance.run { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() } }
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label("Назад"))
            Text("Настройки", style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val settings = AppData.settings
            SyncRow()
            SectionLabel("Поиск", Modifier.padding(top = 12.dp))
            ChoiceRow("Google", settings.searchEngine == SearchEngine.Google) { AppData.change { it.copy(searchEngine = SearchEngine.Google) } }
            ChoiceRow("Яндекс", settings.searchEngine == SearchEngine.Yandex) { AppData.change { it.copy(searchEngine = SearchEngine.Yandex) } }
            SectionLabel("Поиск по картинке", Modifier.padding(top = 12.dp))
            ChoiceRow("Яндекс", settings.imageSearchEngine == SearchEngine.Yandex) { AppData.change { it.copy(imageSearchEngine = SearchEngine.Yandex) } }
            ChoiceRow("Google", settings.imageSearchEngine == SearchEngine.Google) { AppData.change { it.copy(imageSearchEngine = SearchEngine.Google) } }
            SectionLabel("Браузер по умолчанию", Modifier.padding(top = 12.dp))
            var ours by remember { mutableStateOf(DefaultBrowser.isOurs()) }
            // It could be changed in the phone's settings meanwhile.
            LifecycleResumeEffect(Unit) { ours = DefaultBrowser.isOurs(); onPauseOrDispose { } }
            if (ours) Hint("Ссылки из других программ открываются в MyBrowser") else {
                Hint("Ссылки из других программ открывает другой браузер")
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PillButton("Сделать MyBrowser") { DefaultBrowser.ask() } }
            }
            SiteAnswersList()
            SectionLabel("Очистка данных", Modifier.padding(top = 12.dp))
            Hint("История, данные сайтов и кеш")
            var clearing by rememberSaveable { mutableStateOf(false) }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PillButton("Очистить…") { clearing = true } }
            if (clearing) ClearDataDialog { clearing = false }
            SectionLabel("Отчёты об ошибках", Modifier.padding(top = 12.dp))
            SwitchRow("Отправлять анонимные отчёты", AppData.settings.errorReports == true, ::setErrorReports)
            Hint(ErrorConsentText.WHAT)
            SectionLabel("О программе", Modifier.padding(top = 12.dp))
            Hint("MyBrowser $version")
        }
    }
}

/** What sites were allowed and refused; taken off the list — the site asks again. */
@Composable
private fun SiteAnswersList() {
    val sites = AppData.siteAnswers.items
    SectionLabel("Разрешения сайтов", Modifier.padding(top = 12.dp))
    if (sites.isEmpty()) Hint("Здесь появятся сайты, которые просили камеру, микрофон или местоположение")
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

package com.lokal.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorConsentText

/** Settings (docs/PLAN.md, 1.12): the switch of error reports and the version; the rest is stage 7. */
@Composable
fun SettingsScreen() {
    val version = remember { BrowserApp.instance.run { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() } }
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back)
            Text("Настройки", style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SectionLabel("Отчёты об ошибках")
            SwitchRow("Отправлять анонимные отчёты", AppData.settings.errorReports == true, ::setErrorReports)
            Hint(ErrorConsentText.WHAT)
            SectionLabel("О программе", Modifier.padding(top = 12.dp))
            Hint("MyBrowser $version")
        }
    }
}

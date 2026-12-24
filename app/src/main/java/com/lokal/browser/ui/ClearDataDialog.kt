package com.lokal.browser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.web.Browser

/** "Clear data": nothing is chosen beforehand, because it can't be brought back. */
@Composable
fun ClearDataDialog(onClose: () -> Unit) {
    var history by rememberSaveable { mutableStateOf(false) }
    var sites by rememberSaveable { mutableStateOf(false) }
    var cache by rememberSaveable { mutableStateOf(false) }
    // Only of the open profile.
    ConfirmDialog(if (AppData.profiles.items.size > 1) "Что удалить из «${AppData.profile.name}»?" else "Что удалить?", onDismiss = onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            CheckRow("Историю", "Все открытые страницы и их копии для чтения без интернета. Закладки и загрузки останутся", history) { history = it }
            CheckRow("Данные сайтов", "Cookie и всё, что сайты хранят на телефоне. На всех сайтах придётся войти заново", sites) { sites = it }
            CheckRow("Кеш", "Картинки, файлы и копии страниц для чтения без интернета. Сайты скачают их снова", cache) { cache = it }
            Text("Вернуть удалённое нельзя.", Modifier.padding(top = 6.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Удалить", filled = true, enabled = history || sites || cache) {
                onClose()
                if (history) AppData.deleteHistory { emptyList() }
                if (sites || cache) Browser.clearSiteData(sites, cache) { toast("Удалено") } else toast("Удалено")
            }
            PillButton("Отмена", onClick = onClose)
        }
    }
}

@Composable
private fun CheckRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Lk.sansStyle(15.sp))
            Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted))
        }
        Checkbox(checked, onChange, colors = CheckboxDefaults.colors(checkedColor = Lk.accent, checkmarkColor = Lk.onAccent, uncheckedColor = Lk.muted))
    }
}

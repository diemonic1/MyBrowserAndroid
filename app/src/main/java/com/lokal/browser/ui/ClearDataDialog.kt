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
import com.lokal.browser.l10n.L
import com.lokal.browser.web.Browser

/** "Clear data": nothing is chosen beforehand, because it can't be brought back. */
@Composable
fun ClearDataDialog(onClose: () -> Unit) {
    var history by rememberSaveable { mutableStateOf(false) }
    var sites by rememberSaveable { mutableStateOf(false) }
    var cache by rememberSaveable { mutableStateOf(false) }
    // Only of the open profile.
    ConfirmDialog(if (AppData.profiles.items.size > 1) L.t("clear_data.title_of_profile", "name" to AppData.profile.name) else L.t("clear_data.title"), onDismiss = onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            CheckRow(L.t("clear_data.history"), L.t("clear_data.history_hint"), history) { history = it }
            CheckRow(L.t("clear_data.sites"), L.t("clear_data.sites_hint"), sites) { sites = it }
            CheckRow(L.t("clear_data.cache"), L.t("clear_data.cache_hint"), cache) { cache = it }
            Text(L.t("clear_data.no_undo"), Modifier.padding(top = 6.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(L.t("common.delete"), filled = true, enabled = history || sites || cache) {
                onClose()
                if (history) AppData.deleteHistory { emptyList() }
                if (sites || cache) Browser.clearSiteData(sites, cache) { toast(L.t("clear_data.done")) } else toast(L.t("clear_data.done"))
            }
            PillButton(L.t("common.cancel"), onClick = onClose)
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

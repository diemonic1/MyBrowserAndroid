package com.lokal.browser.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.SavedPage
import com.lokal.browser.data.SavedPages
import com.lokal.browser.downloads.sizeText
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.shortAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pages that open without the internet: what they take on the phone, to open and to delete. */
@Composable
fun SavedPagesSettings() = SettingsPage("Сохранённые страницы") {
    var deleting by remember { mutableStateOf<SavedPage?>(null) }
    val recent = AppData.recent
    SwitchRow("Запоминать открытые страницы", AppData.settings.keepPages) { on ->
        AppData.change { it.copy(keepPages = on) }
        if (!on) AppData.changeRecent { SavedPages() }
    }
    Hint(
        "Если сайт недоступен или нет интернета, откроется последняя копия страницы: её можно читать, но кнопки на ней не работают. Копии зашифрованы, хранятся 30 дней и занимают не больше 300 МБ. " +
            "Страницы с полем для пароля не запоминаются." + if (recent.items.isEmpty()) "" else "\n\nСейчас страниц: ${recent.items.size}, занимают ${sizeText(recent.size)}.",
    )
    if (recent.items.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PillButton("Удалить копии") { AppData.changeRecent { SavedPages() }; toast("Копии удалены") } }
    Spacer(Modifier.height(12.dp))
    SavedPagesList(AppData.saved, ::openSavedPage) { deleting = it }
    deleting?.let { page ->
        ConfirmDialog("Удалить сохранённую страницу?", { deleting = null }) {
            Text("«${page.title}» больше не откроется без интернета. На телефоне освободится ${sizeText(page.size)}.", style = Lk.sansStyle(14.sp, color = Lk.muted))
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                PillButton("Отмена") { deleting = null }
                PillButton("Удалить", filled = true) { deleting = null; AppData.changeSaved { it.without(page.id) } }
            }
        }
    }
}

@Composable
internal fun SavedPagesList(saved: SavedPages, onOpen: (SavedPage) -> Unit, onDelete: (SavedPage) -> Unit) {
    if (saved.items.isEmpty()) return Hint("Здесь будут страницы, которые открываются без интернета. Чтобы сохранить страницу, откройте её и выберите в меню «☰» пункт «Сохранить страницу».")
    Hint("Вы сохранили страниц: ${saved.items.size}, занимают на телефоне ${sizeText(saved.size)}. На другие устройства они не попадают.")
    Column(Modifier.animateContentSize(Motion.move())) {
        for (page in saved.items) key(page.id) {
            LaunchedEffect(Unit) { BookmarkIcons.request(page.url, fetch = false) }
            Row(
                Modifier.fillMaxWidth().appear(1f).clickable { onOpen(page) }.padding(start = 16.dp, end = 4.dp).height(64.dp.forText()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SiteIcon(page.url, page.title, 28.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(page.title, style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${sizeText(page.size)} · ${DATE.format(Date(page.at))} · ${shortAddress(page.url)}", style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconBtn(Lucide.Trash2, { onDelete(page) }, Modifier.label("Удалить"), tint = Lk.muted, size = 20.dp)
            }
        }
    }
}

private val DATE = SimpleDateFormat("d MMM", Locale("ru"))

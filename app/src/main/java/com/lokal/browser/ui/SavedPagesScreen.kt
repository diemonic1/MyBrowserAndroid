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
import com.lokal.browser.l10n.L
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.shortAddress
import java.time.Instant
import java.time.ZoneId

/** Pages that open without the internet: what they take on the phone, to open and to delete. */
@Composable
fun SavedPagesSettings() = SettingsPage(L.t("saved_pages.title")) {
    var deleting by remember { mutableStateOf<SavedPage?>(null) }
    val recent = AppData.recent
    SwitchRow(L.t("saved_pages.keep_opened"), AppData.settings.keepPages) { on ->
        AppData.change { it.copy(keepPages = on) }
        if (!on) AppData.changeRecent { SavedPages() }
    }
    Hint(
        L.t("saved_pages.keep_opened_hint") + if (recent.items.isEmpty()) "" else "\n\n" + L.t("saved_pages.copies_now", "count" to recent.items.size, "size" to sizeText(recent.size)),
    )
    if (recent.items.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { PillButton(L.t("saved_pages.delete_copies")) { AppData.changeRecent { SavedPages() }; toast(L.t("saved_pages.copies_deleted")) } }
    Spacer(Modifier.height(12.dp))
    SavedPagesList(AppData.saved, ::openSavedPage) { deleting = it }
    deleting?.let { page ->
        ConfirmDialog(L.t("saved_pages.delete_title"), { deleting = null }) {
            Text(L.t("saved_pages.delete_text", "title" to page.title, "size" to sizeText(page.size)), style = Lk.sansStyle(14.sp, color = Lk.muted))
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                PillButton(L.t("common.cancel")) { deleting = null }
                PillButton(L.t("common.delete"), filled = true) { deleting = null; AppData.changeSaved { it.without(page.id) } }
            }
        }
    }
}

@Composable
internal fun SavedPagesList(saved: SavedPages, onOpen: (SavedPage) -> Unit, onDelete: (SavedPage) -> Unit) {
    if (saved.items.isEmpty()) return Hint(L.t("saved_pages.empty_hint"))
    Hint(L.t("saved_pages.summary", "count" to saved.items.size, "size" to sizeText(saved.size)))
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
                    Text("${sizeText(page.size)} · ${L.date("dates.day_short").format(Instant.ofEpochMilli(page.at).atZone(ZoneId.systemDefault()))} · ${shortAddress(page.url)}", style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconBtn(Lucide.Trash2, { onDelete(page) }, Modifier.label(L.t("common.delete")), tint = Lk.muted, size = 20.dp)
            }
        }
    }
}

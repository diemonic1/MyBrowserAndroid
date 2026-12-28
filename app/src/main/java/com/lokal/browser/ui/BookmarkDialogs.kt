package com.lokal.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmark
import com.lokal.browser.l10n.L
import com.lokal.browser.web.shortAddress
import com.lokal.browser.web.siteAddress

@Composable
fun DialogButtons(done: String, enabled: Boolean = true, onCancel: () -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(10.dp, Alignment.End)) {
        PillButton(L.t("common.cancel"), onClick = onCancel)
        PillButton(done, filled = true, enabled = enabled, onClick = onDone)
    }
}

/** Adding a bookmark or a folder, or changing one. */
@Composable
fun BookmarkDialog(b: Bookmark) {
    val new = b.id !in AppData.bookmarks.items
    var title by remember(b.id) { mutableStateOf(TextFieldValue(b.title, TextRange(b.title.length))) }
    var url by remember(b.id) { mutableStateOf(TextFieldValue(b.url.orEmpty())) }
    var parent by remember(b.id) { mutableStateOf(if (new) b.parent else AppData.bookmarks.folderOf(b.id)) }
    var choosing by remember(b.id) { mutableStateOf(false) }
    var wrong by remember(b.id) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val urlFocus = remember { FocusRequester() }
    // From a page everything is already filled in: the keyboard would only be in the way.
    LaunchedEffect(Unit) { if (new && b.title.isEmpty()) focus.requestFocus() }

    fun save() {
        var address: String? = null
        if (!b.isFolder) {
            // An address that was already there stays as it is: from the PC it may be of any kind.
            address = if (url.text == b.url && url.text.isNotEmpty()) url.text else siteAddress(url.text)
            if (address == null) { wrong = true; return }
        } else if (title.text.isBlank()) return
        val name = title.text.trim().ifEmpty { shortAddress(address!!) }
        AppData.changeBookmarks { it.put((it.items[b.id] ?: b).copy(title = name, url = address, parent = parent)) }
        Ui.bookmark = null
        if (new && !b.isFolder) toast(L.t("bookmarks.added"))
    }
    ConfirmDialog(if (b.isFolder) if (new) L.t("bookmarks.new_folder") else L.t("bookmarks.edit_folder") else if (new) L.t("bookmarks.new_bookmark") else L.t("bookmarks.edit_bookmark"), onDismiss = { Ui.bookmark = null }) {
        FieldName(L.t("bookmarks.name_field"))
        LkTextField(
            title, { title = it }, Modifier.focusRequester(focus), url.text.let(::siteAddress)?.let(::shortAddress) ?: L.t("bookmarks.name_field"),
            action = if (b.isFolder) ImeAction.Done else ImeAction.Next,
        ) { if (b.isFolder) save() else urlFocus.requestFocus() }
        if (!b.isFolder) {
            FieldName(L.t("bookmarks.address_field"))
            LkTextField(url, { url = it; wrong = false }, Modifier.focusRequester(urlFocus), "ya.ru", KeyboardType.Uri) { save() }
            if (wrong) Text(L.t("common.not_an_address"), Modifier.padding(top = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))
        }
        FieldName(L.t("bookmarks.folder_field"))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lk.bg).border(1.dp, Lk.border2, RoundedCornerShape(10.dp))
                .clickable { choosing = true }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Folder, null, Modifier.size(18.dp), tint = Lk.accent)
            Text(folderName(parent), Modifier.weight(1f).padding(horizontal = 10.dp), style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = Lk.muted)
        }
        DialogButtons(if (new) L.t("common.add") else L.t("common.save"), enabled = if (b.isFolder) title.text.isNotBlank() else url.text.isNotBlank(), onCancel = { Ui.bookmark = null }, onDone = ::save)
    }
    if (choosing) FolderDialog(b, parent, onDismiss = { choosing = false }) { parent = it; choosing = false }
}

/** "Переместить". */
@Composable
fun MoveDialog(b: Bookmark) = FolderDialog(b, AppData.bookmarks.folderOf(b.id), onDismiss = { Ui.moving = null }) { folder ->
    Ui.moving = null
    if (folder != AppData.bookmarks.folderOf(b.id)) {
        AppData.changeBookmarks { all -> all.items[b.id]?.let { all.put(it.copy(parent = folder)) } ?: all }
        toast(L.t("bookmarks.moved_to", "folder" to folderName(folder)))
    }
}

@Composable
fun DeleteFolderDialog(b: Bookmark) {
    val inside = AppData.bookmarks.walk(b.id).toList()
    ConfirmDialog(L.t("bookmarks.delete_folder_title", "name" to nameOf(b)), onDismiss = { Ui.deleting = null }) {
        val folders = inside.count { it.isFolder }
        val bookmarks = inside.size - folders
        Text(if (folders > 0) L.t("bookmarks.delete_folder_text_folders", "bookmarks" to bookmarks, "folders" to folders) else L.t("bookmarks.delete_folder_text", "bookmarks" to bookmarks), style = Lk.sansStyle(15.sp))
        DialogButtons(L.t("common.delete"), onCancel = { Ui.deleting = null }) { Ui.deleting = null; AppData.changeBookmarks { it.remove(b.id) } }
    }
}

/** All folders as a tree; a folder isn't offered itself and what is in it. */
@Composable
private fun FolderDialog(b: Bookmark, current: String, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    val all = AppData.bookmarks
    val folders = remember(all, b.id, L.language) { listOf(Bookmark("", BAR) to 0) + all.folders(except = b.id).map { (f, depth) -> f to depth + 1 } }
    val list = rememberLazyListState((folders.indexOfFirst { it.first.id == current } - 3).coerceAtLeast(0))
    ConfirmDialog(L.t("bookmarks.choose_folder"), onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), list) {
            items(folders, key = { it.first.id }) { (folder, depth) ->
                val chosen = folder.id == current
                Row(
                    Modifier.fillMaxWidth().height(46.dp.forText()).clip(RoundedCornerShape(10.dp)).background(if (chosen) Lk.border else Lk.card)
                        // Deep folders must still have room for their names.
                        .clickable { onChoose(folder.id) }.padding(start = 10.dp + 18.dp * minOf(depth, 7), end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.Folder, null, Modifier.size(18.dp), tint = Lk.accent)
                    Text(nameOf(folder), Modifier.weight(1f).padding(start = 12.dp), style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (chosen) Icon(Lucide.Check, null, Modifier.size(18.dp), tint = Lk.accent)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.End) { PillButton(L.t("common.cancel"), onClick = onDismiss) }
    }
}

private fun folderName(id: String) = AppData.bookmarks.items[id]?.let(::nameOf) ?: BAR

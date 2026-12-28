package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmark
import com.lokal.browser.data.Bookmarks
import com.lokal.browser.data.moved
import com.lokal.browser.l10n.L
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val RowHeight = 60.dp
internal val BAR: String get() = L.t("bookmarks.title")

/** What the screen shows: a folder or what was found. */
private data class Place(val folder: String, val depth: Int, val searching: Boolean)

/** Bookmarks with folders (docs/PLAN.md, 1.7). A row held and let go shows its menu, held and moved — changes its place, as on the main screen. */
@Composable
fun BookmarksScreen() {
    val all = AppData.bookmarks
    val search = remember { ListSearch() }
    var opened by remember { mutableStateOf("") }
    // The folder may be deleted while it is open.
    val folder = if (all.isFolder(opened)) opened else ""
    val lists = remember { HashMap<String, LazyListState>() }
    var found by remember { mutableStateOf("" to emptyList<Bookmark>()) }

    fun open(id: String) { lists.remove(id); search.text = null; opened = id }
    fun back() = if (search.open) search.text = null else if (folder.isNotEmpty()) opened = all.folderOf(folder) else Ui.back()
    BackHandler(enabled = (search.open || folder.isNotEmpty()) && Ui.nav.current == Screen.Bookmarks && Ui.menu == null) { back() }
    val query = search.query
    LaunchedEffect(all, query) { found = query to if (query.isEmpty()) emptyList() else withContext(Dispatchers.Default) { all.search(query) } }

    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().statusBarsPadding()) {
        ListHeader(all.items[folder]?.title?.ifBlank { L.t("bookmarks.unnamed_folder") } ?: BAR, search, L.t("bookmarks.search_hint"), canSearch = all.items.isNotEmpty(), onBack = ::back) {
            IconBtn(Lucide.FolderPlus, { Ui.bookmark = Bookmark(Bookmark.newId(), "", parent = folder) }, Modifier.label(L.t("bookmarks.new_folder")), size = 20.dp)
            IconBtn(Lucide.Plus, { Ui.bookmark = Bookmark(Bookmark.newId(), "", "", folder) }, Modifier.label(L.t("bookmarks.add_bookmark")))
        }
        AnimatedContent(
            Place(folder, all.path(folder).size, query.isNotEmpty() && found.first.isNotEmpty()), Modifier.fillMaxSize(),
            transitionSpec = { Motion.folders(deeper = targetState.searching || !initialState.searching && targetState.depth > initialState.depth) }, label = "folder",
        ) { place ->
            if (place.searching) FoundList(all, found.first, found.second, ::open)
            else FolderList(all, place.folder, remember { lists.getOrPut(place.folder) { LazyListState() } }, ::open)
        }
    }
}

@Composable
private fun FoundList(all: Bookmarks, query: String, found: List<Bookmark>, onFolder: (String) -> Unit) {
    if (found.isEmpty()) return EmptyList(L.t("common.nothing_found"), L.t("bookmarks.nothing_found_hint"))
    val haptic = LocalHapticFeedback.current
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize().imePadding(), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        items(found, key = { it.id }) { b ->
            Box(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) {
                val path = remember(all, b.id) { all.path(all.folderOf(b.id)).joinToString(" / ") { it.title } }
                val place = if (b.isFolder) path.ifEmpty { BAR } else listOf(path, shortAddress(b.url!!)).filter { it.isNotEmpty() }.joinToString(" · ")
                BookmarkRow(
                    b, place,
                    Modifier.combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); openBookmarkMenu(b) }) { openBookmark(b, onFolder) },
                )
            }
        }
    }
}

@Composable
private fun FolderList(all: Bookmarks, folder: String, list: LazyListState, onFolder: (String) -> Unit) {
    val saved = all.inFolder(folder)
    val rowHeight = RowHeight.forText().let { with(LocalDensity.current) { it.toPx() } }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var dragged by remember { mutableStateOf<String?>(null) }
    /** The top of the dragged row on the screen. */
    var top by remember { mutableFloatStateOf(0f) }
    var order by remember { mutableStateOf<List<String>?>(null) }
    /** The dropped row goes the rest of the way to its place. */
    var settling by remember { mutableStateOf<String?>(null) }
    val rest = remember { Animatable(0f) }
    val shown = remember(all, folder, order) {
        val places = order?.withIndex()?.associate { (i, id) -> id to i } ?: return@remember saved
        saved.sortedBy { places[it.id] ?: Int.MAX_VALUE }
    }
    val current by rememberUpdatedState(shown)

    fun offsetOf(id: String) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.offset?.toFloat()
    fun reorder() {
        val ids = order ?: return
        val from = ids.indexOf(dragged)
        val middle = top + rowHeight / 2
        val under = list.layoutInfo.visibleItemsInfo.firstOrNull { middle >= it.offset && middle < it.offset + it.size } ?: return
        val to = ids.indexOf(under.key)
        if (from < 0 || to < 0 || from == to) return
        // Otherwise the list would follow its first row, wherever that goes.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = ids.moved(from, to)
    }
    // Near an edge the list follows the row.
    LaunchedEffect(dragged) {
        if (dragged == null) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = rowHeight * 8 * (now - before) / 1e9f
            before = now
            val info = list.layoutInfo
            val by = if (top < info.viewportStartOffset) -step else if (top + rowHeight > info.viewportEndOffset - info.afterContentPadding) step else continue
            list.dispatchRawDelta(by)
            reorder()
        }
    }

    if (saved.isEmpty()) return if (folder.isEmpty()) EmptyList(L.t("bookmarks.empty"), L.t("bookmarks.empty_hint")) else EmptyList(L.t("bookmarks.folder_empty"), null)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        items(shown, key = { it.id }, contentType = { it.isFolder }) { b ->
            val held = dragged == b.id
            val free = held || settling == b.id
            val lift by animateFloatAsState(if (held) 1f else 0f, Motion.show(), label = "lift")

            fun drop(way: Float) {
                val from = top - (offsetOf(b.id) ?: top)
                val ids = order
                dragged = null
                settling = b.id
                scope.launch { rest.snapTo(from); rest.animateTo(0f, Motion.show()); if (settling == b.id) settling = null }
                if (ids != null && ids != AppData.bookmarks.inFolder(folder).map { it.id }) AppData.changeBookmarks { it.reorder(folder, ids) }
                order = null
                if (way < 8f) openBookmarkMenu(b)
            }
            val count = if (b.isFolder) remember(all, b.id) { countText(all.inFolder(b.id).size) } else null
            BookmarkRow(
                b, count ?: shortAddress(b.url!!),
                Modifier.zIndex(if (free) 1f else 0f)
                    .then(if (free) Modifier else Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide()))
                    .graphicsLayer { translationY = if (dragged == b.id) top - (offsetOf(b.id) ?: top) else if (settling == b.id) rest.value else 0f }
                    .background(Lk.card.copy(alpha = lift))
                    .clickable { openBookmark(b, onFolder) }
                    // Inside `clickable`: otherwise letting go of a held row would open it too.
                    .pointerInput(b.id) {
                        var way = 0f
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                way = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                top = offsetOf(b.id) ?: 0f
                                order = current.map { it.id }
                                dragged = b.id
                            },
                            onDragEnd = { drop(way) }, onDragCancel = { drop(Float.MAX_VALUE) },
                        ) { change, move -> change.consume(); way += abs(move.y) + abs(move.x); top += move.y; reorder() }
                    },
            )
        }
    }
}

@Composable
private fun BookmarkRow(b: Bookmark, subtitle: String, modifier: Modifier) {
    LaunchedEffect(b.url) { b.url?.let { BookmarkIcons.request(it, fetch = true) } }
    Row(modifier.fillMaxWidth().height(RowHeight.forText()).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (b.isFolder) Icon(Lucide.Folder, null, Modifier.size(28.dp).padding(2.dp), tint = Lk.accent) else SiteIcon(b.url!!, b.title, 28.dp, BookmarkIcons.of(b.url))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), Arrangement.Center) {
            Text(nameOf(b), style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconBtn(Lucide.EllipsisVertical, { openBookmarkMenu(b) }, Modifier.label(L.t("bookmarks.actions")), tint = Lk.muted, size = 20.dp)
    }
}

internal fun nameOf(b: Bookmark) = b.title.ifBlank { b.url?.let(::shortAddress) ?: L.t("bookmarks.unnamed_folder") }

private fun countText(n: Int) = if (n == 0) L.t("bookmarks.folder_count_empty") else L.t("bookmarks.folder_count", "count" to n)

private fun openBookmark(b: Bookmark, onFolder: (String) -> Unit) = if (b.isFolder) onFolder(b.id) else openSaved(b.url!!)

private fun openBookmarkMenu(b: Bookmark) {
    Ui.menu = MenuSpec(nameOf(b), b.url?.let(::shortAddress), listOf(
        MenuAction(Lucide.Pencil, L.t("common.edit")) { Ui.bookmark = AppData.bookmarks.items[b.id] },
        MenuAction(Lucide.FolderInput, L.t("bookmarks.move")) { Ui.moving = AppData.bookmarks.items[b.id] },
        MenuAction(Lucide.Trash2, L.t("common.delete")) {
            if (AppData.bookmarks.inFolder(b.id).isEmpty()) AppData.changeBookmarks { it.remove(b.id) } else Ui.deleting = b
        },
    ))
}

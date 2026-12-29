package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.lokal.browser.data.History
import com.lokal.browser.data.HistoryEntry
import com.lokal.browser.data.HistoryPeriod
import com.lokal.browser.l10n.L
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private class Found(val query: String, val rows: List<History.Row>)

/** Visited pages by days (docs/SPEC.md, 7). */
@Composable
fun HistoryScreen() {
    val all = AppData.history
    val zone = remember { ZoneId.systemDefault() }
    val time = L.time().let { remember(it.toString(), L.language) { it.withZone(zone) } }
    val search = remember { ListSearch() }
    var clearing by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(Found("", History.rows(all, zone, LocalDate.now(zone)))) }
    val list = rememberLazyListState()
    BackHandler(enabled = search.open && Ui.nav.current == Screen.History && Ui.menu == null) { search.text = null }

    val query = search.query
    LaunchedEffect(all, query, L.language) {
        found = withContext(Dispatchers.Default) { Found(query, History.rows(History.search(all, query), zone, LocalDate.now(zone))) }
    }
    val answered = found.query
    var before by remember { mutableStateOf("") }
    LaunchedEffect(answered) { if (answered != before) { before = answered; list.scrollToItem(0) } }

    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().statusBarsPadding()) {
        ListHeader(L.t("history.title"), search, L.t("history.search_hint"), canSearch = all.isNotEmpty(), onBack = Ui::back) {
            if (all.isNotEmpty()) IconBtn(Lucide.Trash2, { clearing = true }, Modifier.label(L.t("history.clear_label")), size = 20.dp)
        }
        Crossfade(if (all.isEmpty()) 0 else if (found.rows.isEmpty()) 1 else 2, animationSpec = Motion.show(), label = "history") { state ->
            when (state) {
                0 -> EmptyList(L.t("history.empty"), L.t("history.empty_hint"))
                1 -> EmptyList(L.t("common.nothing_found"), L.t("history.nothing_found_hint"))
                else -> LazyColumn(Modifier.fillMaxSize().imePadding(), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                    items(found.rows, key = { it.key }, contentType = { it is History.Day }) { row ->
                        Box(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) {
                            when (row) {
                                is History.Day -> Text(row.text, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp), style = Lk.sansStyle(14.sp, FontWeight.SemiBold, Lk.muted))
                                is History.Visit -> VisitRow(row.entry, time)
                            }
                        }
                    }
                }
            }
        }
    }
    if (clearing) ClearHistoryDialog { clearing = false }
}

/** For what time to clear, with the number of entries that will go. The choice is remembered on this phone, even if nothing was deleted. */
@Composable
private fun ClearHistoryDialog(onClose: () -> Unit) {
    val all = AppData.history
    val period = AppData.settings.clearHistoryPeriod
    // Counted back from here: exactly as many go as are shown.
    val now = remember { System.currentTimeMillis() }
    val count = remember(all, period) { all.size - History.without(all, period, now).size }
    ConfirmDialog(L.t("history.clear_title"), onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            for (p in HistoryPeriod.entries) ChoiceRow(periodName(p), p == period) { AppData.change { it.copy(clearHistoryPeriod = p) } }
            Text(if (count == 0) L.t("history.clear_nothing") else L.t("history.clear_count", "count" to count), Modifier.padding(top = 10.dp), style = Lk.sansStyle(15.sp))
            Text(L.t("clear_data.no_undo"), Modifier.padding(top = 4.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))
        }
        DialogButtons(L.t("common.delete"), enabled = count > 0, onCancel = onClose) { onClose(); AppData.deleteHistory { History.without(it, period, now) } }
    }
}

@Composable
private fun periodName(p: HistoryPeriod) = when (p) {
    HistoryPeriod.Hour -> L.t("history.period.hour")
    HistoryPeriod.Day -> L.t("history.period.day")
    HistoryPeriod.Week -> L.t("history.period.week")
    HistoryPeriod.All -> L.t("history.period.all")
}

@Composable
private fun VisitRow(e: HistoryEntry, time: java.time.format.DateTimeFormatter) {
    val site = remember(e.url) { shortAddress(e.url) }
    // Its icon came when the page was open: the network isn't asked for it.
    LaunchedEffect(e.url) { BookmarkIcons.request(e.url, fetch = false) }
    Row(
        Modifier.fillMaxWidth().height(60.dp.forText()).clickable { openSaved(e.url) }.padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteIcon(e.url, site, 28.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), Arrangement.Center) {
            Text(e.title.ifBlank { site }, style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${time.format(Instant.ofEpochMilli(e.time))} · $site", style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconBtn(Lucide.X, { AppData.deleteHistory { all -> all.filter { it.id != e.id } } }, Modifier.label(L.t("history.delete_entry")), tint = Lk.muted, size = 20.dp)
    }
}

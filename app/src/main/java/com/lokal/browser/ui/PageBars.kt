package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.downloads.sizeText
import com.lokal.browser.l10n.L
import com.lokal.browser.web.Page
import com.lokal.browser.web.PageSaver
import com.lokal.browser.web.PageTranslation.State
import java.time.Instant
import java.time.ZoneId

/** "Find on the page": in place of the panel, over the keyboard. */
@Composable
fun FindBar(page: Page, visible: Boolean, modifier: Modifier = Modifier) {
    BackHandler(enabled = visible && !Ui.covered && page.finding != null) { page.closeFind() }
    AnimatedVisibility(
        page.finding != null, modifier,
        enter = fadeIn(Motion.show()) + slideInVertically(Motion.show()) { it / 2 }, exit = fadeOut(Motion.hide()) + slideOutVertically(Motion.hide()) { it / 2 },
    ) {
        val focus = remember { FocusRequester() }
        val keyboard = LocalFocusManager.current
        // Stays in the field while the bar goes away.
        var text by remember { mutableStateOf("") }
        LaunchedEffect(Unit) { focus.requestFocus() }
        fun step(forward: Boolean) {
            keyboard.clearFocus()
            page.findNext(forward)
        }
        Row(
            Modifier.fillMaxWidth().background(Lk.card).blockTouches().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .height(56.dp).padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text(L.t("page.find.hint"), style = Lk.sansStyle(16.sp, color = Lk.muted), maxLines = 1)
                BasicTextField(
                    text, { text = it; if (page.finding != null) page.find(it) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = Lk.sansStyle(16.sp, color = Lk.white), cursorBrush = SolidColor(Lk.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { step(true) },
                )
            }
            val found = page.found
            if (found != null) Text(
                if (found.total == 0) L.t("page.find.none") else L.t("page.find.position", "index" to found.at, "total" to found.total), Modifier.padding(horizontal = 8.dp),
                style = Lk.sansStyle(13.sp, color = if (found.total == 0) Lk.red else Lk.muted), maxLines = 1,
            )
            val some = (found?.total ?: 0) > 0
            IconBtn(Lucide.ChevronUp, { step(false) }, Modifier.label(L.t("page.find.previous")), enabled = some)
            IconBtn(Lucide.ChevronDown, { step(true) }, Modifier.label(L.t("page.find.next")), enabled = some)
            IconBtn(Lucide.X, page::closeFind, Modifier.label(L.t("common.close_search")), tint = Lk.muted)
        }
    }
}

/** What happens with the translation of the page; lies over the panel and moves with it. */
@Composable
fun TranslationStrip(page: Page) {
    val translation = page.translation
    AnimatedVisibility(
        translation.stripShown,
        enter = fadeIn(Motion.show()) + slideInVertically(Motion.show()) { it / 2 }, exit = fadeOut(Motion.hide()) + slideOutVertically(Motion.hide()) { it / 2 },
    ) {
        // What it said stays while it goes away.
        var state by remember { mutableStateOf(translation.state) }
        if (translation.state != State.None) state = translation.state
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Lk.card).blockTouches().padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Languages, null, Modifier.size(18.dp), tint = Lk.muted)
            Crossfade(state, Modifier.weight(1f).padding(horizontal = 12.dp), Motion.show(), label = "translation") {
                Text(
                    when (it) { State.Translated -> L.t("page.translation.done"); State.Failed -> L.t("page.translation.failed"); else -> L.t("page.translation.working") },
                    style = Lk.sansStyle(14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            StripButton(if (state == State.Failed) L.t("common.retry") else L.t("menu.show_original")) { if (translation.state == State.Failed) translation.start() else translation.showOriginal() }
            IconBtn(Lucide.X, translation::closeStrip, Modifier.label(L.t("common.hide_strip")), tint = Lk.muted, size = 18.dp)
        }
    }
}

/** How the saving of the page goes. */
@Composable
fun SavingStrip(page: Page) {
    val saver = page.saver
    AnimatedVisibility(
        saver.state != PageSaver.State.None,
        enter = fadeIn(Motion.show()) + slideInVertically(Motion.show()) { it / 2 }, exit = fadeOut(Motion.hide()) + slideOutVertically(Motion.hide()) { it / 2 },
    ) {
        var state by remember { mutableStateOf(saver.state) }
        if (saver.state != PageSaver.State.None) state = saver.state
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Lk.card).blockTouches().padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Save, null, Modifier.size(18.dp), tint = Lk.muted)
            // The numbers run in place, only another state changes softly.
            Crossfade(state::class, Modifier.weight(1f).padding(horizontal = 12.dp), Motion.show(), label = "saving") { kind ->
                val now = state.takeIf { it::class == kind }
                Text(
                    when (now) {
                        is PageSaver.State.Working -> if (now.files == 0) L.t("page.saving.started") else L.t("page.saving.progress", "size" to sizeText(now.size))
                        is PageSaver.State.Failed -> now.why
                        else -> L.t("page.saving.done")
                    },
                    style = Lk.sansStyle(14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            when (state) {
                is PageSaver.State.Working -> StripButton(L.t("page.saving.cancel"), saver::cancel)
                is PageSaver.State.Failed -> StripButton(L.t("common.retry"), saver::start)
                else -> StripButton(L.t("page.saving.show")) { saver.cancel(); Ui.open(Screen.SetSaved) }
            }
            if (state !is PageSaver.State.Working) IconBtn(Lucide.X, saver::cancel, Modifier.label(L.t("common.hide_strip")), tint = Lk.muted, size = 18.dp)
        }
    }
}

/** The site doesn't answer, and what is shown is old. */
@Composable
fun OfflineStrip(page: Page) {
    var hidden by remember(page) { mutableStateOf<Page.Offline?>(null) }
    val now = page.offline?.takeIf { it !== hidden && !page.recovering }
    AnimatedVisibility(
        now != null,
        enter = fadeIn(Motion.show()) + slideInVertically(Motion.show()) { it / 2 }, exit = fadeOut(Motion.hide()) + slideOutVertically(Motion.hide()) { it / 2 },
    ) {
        var shown by remember { mutableStateOf(now) }
        if (now != null) shown = now
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Lk.card).blockTouches().padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Clock, null, Modifier.size(18.dp), tint = Lk.muted)
            Text(
                shown?.let(::offlineText).orEmpty(),
                Modifier.weight(1f).padding(horizontal = 12.dp), style = Lk.sansStyle(14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            StripButton(L.t("page.reload"), page::reload)
            IconBtn(Lucide.X, { hidden = page.offline }, Modifier.label(L.t("common.hide_strip")), tint = Lk.muted, size = 18.dp)
        }
    }
}

private fun offlineText(o: Page.Offline): String {
    val at = o.at?.let { L.date("dates.day_and_time").format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }
    return when {
        at == null -> if (o.noInternet) L.t("page.offline.no_internet_cache") else L.t("page.offline.site_down_cache")
        o.noInternet -> L.t("page.offline.no_internet_copy", "date" to at)
        else -> L.t("page.offline.site_down_copy", "date" to at)
    }
}

@Composable
private fun StripButton(text: String, onClick: () -> Unit) {
    Text(
        text, Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp),
        style = Lk.sansStyle(14.sp, FontWeight.Medium, Lk.accent), maxLines = 1,
    )
}

/** "Save the page" in incognito: the copy stays in the profile, so the user is told first. */
@Composable
fun SaveIncognitoDialog(page: Page) {
    val close = { Ui.savingPage = null }
    ConfirmDialog(L.t("incognito.save_page_title"), onDismiss = close) {
        Text(L.t("incognito.save_page_text"), style = Lk.sansStyle(15.sp))
        DialogButtons(L.t("common.save"), onCancel = close) { close(); page.saver.start() }
    }
}

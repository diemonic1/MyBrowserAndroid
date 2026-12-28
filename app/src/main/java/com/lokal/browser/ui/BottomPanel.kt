package com.lokal.browser.ui

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Bookmark
import com.lokal.browser.l10n.L
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.web.Browser
import com.lokal.browser.web.PageTranslation
import com.lokal.browser.web.isWebUrl
import com.lokal.browser.web.shortAddress

internal val FieldIcon = Color(0xFF6A6A6A)
internal val FieldHint = Color(0xFF8E8E93)
internal val FieldText = Color(0xFF202020)

/**
 * The panel of the main screen and of a page (docs/PLAN.md, 1.3 and 1.4): the search field and four buttons.
 * [address] — what the field shows; null — the hint; [field] — its colour.
 */
@Composable
fun BottomPanel(address: String?, leftIcon: ImageVector, leftLabel: String, onLeft: () -> Unit, onField: () -> Unit, modifier: Modifier = Modifier, field: Color = Color.White) {
    Column(modifier.fillMaxWidth().blockTouches().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(field).clickable(onClick = onField).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(leftIcon, onLeft, Modifier.label(leftLabel), tint = FieldIcon)
            Text(
                address ?: L.t("address.hint"),
                Modifier.weight(1f),
                style = Lk.sansStyle(16.sp, color = if (address == null) FieldHint else FieldText),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconBtn(Lucide.Mic, { openVoiceSearch() }, Modifier.label(L.t("panel.voice_input")), tint = FieldIcon)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            val touch = remember { MutableInteractionSource() }
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(touch, ripple(), onClick = ::openProfiles).label(L.t("panel.profile", "name" to AppData.profile.name)),
                contentAlignment = Alignment.Center,
            ) {
                SyncRing()
                ProfileBadge(AppData.profile, 27.dp, Modifier.pressScale(touch))
            }
            IconBtn(Lucide.SquarePlus, { Ui.open(Screen.Home) }, Modifier.label(L.t("tabs.new_tab")), tint = Lk.white, size = 25.dp)
            TabCount(AppData.tabs.items.size)
            IconBtn(Lucide.Menu, ::openMainMenu, Modifier.label(L.t("menu.title")), tint = Lk.white, size = 25.dp)
        }
    }
}

/** Round the profile's button, as on the PC: the colour of the sync; no ring while it is off. */
@Composable
private fun SyncRing() {
    val shown by animateFloatAsState(if (SyncHub.isEnabled) 1f else 0f, Motion.show(), label = "ring")
    if (shown > 0f) Box(Modifier.size(35.dp).graphicsLayer { alpha = shown }.border(2.dp, syncTint(), CircleShape))
}

@Composable
private fun TabCount(count: Int) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable { Ui.open(Screen.Tabs) }.label(L.t("panel.tabs", "count" to count)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(22.dp).border(2.dp, Lk.white, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
            // The new number comes from the side it grows to.
            AnimatedContent(
                count,
                transitionSpec = {
                    val from = if (targetState > initialState) 1 else -1
                    (fadeIn(Motion.show()) + slideInVertically(Motion.show()) { it * from }) togetherWith
                        (fadeOut(Motion.hide()) + slideOutVertically(Motion.hide()) { -it * from }) using SizeTransform(clip = false)
                }, label = "count",
            ) { n -> Text(if (n > 99) "∞" else "$n", style = Lk.sansStyle(if (n > 9) 10.sp else 12.sp, FontWeight.Bold, Lk.white)) }
        }
    }
}

internal fun Modifier.label(text: String) = semantics { contentDescription = text }

/** The menu "☰" (docs/PLAN.md, 1.6): on a page — also what can be done with it. */
private fun openMainMenu() {
    val page = Browser.current.takeIf { Ui.nav.current == Screen.Page && isWebUrl(it?.url) }
    Ui.menu = MenuSpec(L.t("menu.title"), null, buildList {
        if (page != null) {
            add(MenuAction(Lucide.Share2, L.t("menu.share")) { share(page.address) })
            // Our own page of an error has nothing to look for in or to translate.
            if (page.error == null) {
                add(
                    if (page.translation.state == PageTranslation.State.None) MenuAction(Lucide.Languages, L.t("menu.translate_page")) { page.translation.start() }
                    else MenuAction(Lucide.Languages, L.t("menu.show_original")) { page.translation.showOriginal() },
                )
                add(MenuAction(Lucide.TextSearch, L.t("menu.find_on_page")) { page.find("") })
            }
            add(MenuAction(if (page.desktop) Lucide.Smartphone else Lucide.Monitor, if (page.desktop) L.t("menu.mobile_version") else L.t("menu.desktop_version")) { Browser.switchDesktop() })
            if (page.error == null) add(MenuAction(Lucide.Image, L.t("menu.take_page_shot")) { Browser.activity?.let { takePageShot(page, it) } })
            // A page of an error isn't worth keeping, a saved one is already kept.
            if (page.isCopy) add(MenuAction(Lucide.Globe, L.t("menu.open_from_internet")) { page.openLive() })
            else if (page.error == null) add(MenuAction(Lucide.Save, L.t("menu.save_page")) { if (page.incognito) Ui.savingPage = page else page.saver.start() })
            val saved = AppData.bookmarks.find(page.url)
            add(
                if (saved == null) MenuAction(Lucide.BookmarkPlus, L.t("menu.add_bookmark")) { Ui.bookmark = Bookmark(Bookmark.newId(), page.title.ifBlank { shortAddress(page.url) }, page.url) }
                else MenuAction(Lucide.BookmarkX, L.t("menu.remove_bookmark")) { AppData.changeBookmarks { it.remove(saved.id) }; toast(L.t("bookmarks.removed")) },
            )
        }
        add(MenuAction(Lucide.Clock, L.t("history.title"), divider = page != null) { Ui.open(Screen.History) })
        add(MenuAction(Lucide.Download, L.t("downloads.title")) { Ui.open(Screen.Downloads) })
        add(MenuAction(Lucide.Bookmark, L.t("bookmarks.title")) { Ui.open(Screen.Bookmarks) })
        add(MenuAction(Lucide.Puzzle, L.t("extensions.title")) { Ui.open(Screen.Extensions) })
        add(MenuAction(Lucide.Settings, L.t("settings.title")) { Ui.open(Screen.Settings) })
    })
}

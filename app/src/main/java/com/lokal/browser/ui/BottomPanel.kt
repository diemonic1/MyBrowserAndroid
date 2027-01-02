package com.lokal.browser.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.platform.LocalDensity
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
import com.lokal.browser.web.Eco
import com.lokal.browser.web.PageTranslation
import com.lokal.browser.web.isWebUrl
import com.lokal.browser.web.shortAddress

internal val FieldIcon = Color(0xFF6A6A6A)

/** The address field and what is on it. */
internal class PanelColors(val field: Color, val icon: Color = FieldIcon, val hint: Color = Color(0xFF8E8E93), val text: Color = Color(0xFF202020)) {
    companion object {
        val Home = PanelColors(Color.White)
        val Page = PanelColors(Color(0xFFEAEAEC))
        val Incognito = PanelColors(Color(0xFF3B3A49), Color(0xFFCFCFD5), IncognitoLook.text, Color.White)
        val IncognitoPage = PanelColors(Color(0xFF38373E), Color(0xFFCFCFD5), IncognitoLook.text, Color.White)
    }
}

/**
 * The panel of the main screen and of a page (docs/SPEC.md, 3 and 4): the search field and four buttons.
 * [address] — what the field shows; null — the hint. In [incognito] the colours are its own and nothing tells of the sync; a page has the mask
 * in place of the profile, and the main screen — a button with it ([onMask]) in place of the new tab; there the profile too leads out of incognito.
 */
@Composable
internal fun BottomPanel(address: String?, leftIcon: ImageVector, leftLabel: String, onLeft: () -> Unit, onField: () -> Unit, modifier: Modifier = Modifier, colors: PanelColors = PanelColors.Home, incognito: Boolean = false, onMask: (() -> Unit)? = null) {
    val now = if (!incognito) colors else if (onMask == null) PanelColors.IncognitoPage else PanelColors.Incognito
    val field by animateColorAsState(now.field, Motion.fade(), label = "field")
    val icon by animateColorAsState(now.icon, Motion.fade(), label = "fieldIcon")
    val text by animateColorAsState(if (address == null) now.hint else now.text, Motion.fade(), label = "fieldText")
    Column(modifier.fillMaxWidth().blockTouches().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(field).clickable(onClick = onField).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(leftIcon, onLeft, Modifier.label(leftLabel), tint = icon)
            Text(
                address ?: L.t("address.hint"),
                Modifier.weight(1f),
                style = Lk.sansStyle(16.sp, color = text),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconBtn(Lucide.Mic, { openVoiceSearch() }, Modifier.label(L.t("panel.voice_input")), tint = icon)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            val touch = remember { MutableInteractionSource() }
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(touch, ripple()) { if (incognito && onMask != null) onMask() else openProfiles() }
                    .label(if (incognito && onMask == null) L.t("incognito.profile_button", "name" to AppData.profile.name) else L.t("panel.profile", "name" to AppData.profile.name)),
                contentAlignment = Alignment.Center,
            ) {
                SyncRing(!incognito)
                Crossfade(incognito && onMask == null, Modifier.pressScale(touch), Motion.fade(), label = "whose") {
                    if (it) MaskBadge(29.dp, color = IncognitoLook.page) else ProfileBadge(AppData.profile, 27.dp)
                }
            }
            // The main screen is itself the new tab.
            if (onMask == null) IconBtn(Lucide.SquarePlus, { Ui.open(Screen.Home) }, Modifier.label(L.t("tabs.new_tab")), tint = Lk.white, size = 25.dp)
            if (onMask != null) MaskButton(incognito, onMask)
            TabCount(Browser.tabs.size)
            IconBtn(Lucide.Menu, ::openMainMenu, Modifier.label(L.t("menu.title")), tint = Lk.white, size = 25.dp)
        }
    }
}

/** Round the profile's button, as on the PC: the colour of the sync; no ring while it is off. */
@Composable
private fun SyncRing(allowed: Boolean) {
    val shown by animateFloatAsState(if (allowed && SyncHub.isEnabled) 1f else 0f, Motion.show(), label = "ring")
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
            ) { n ->
                // The frame is of one size, so the number in it is too, whatever letters the phone is set to.
                val size = with(LocalDensity.current) { (if (n > 9) 10.dp else 12.dp).toSp() }
                Text(if (n > 99) "∞" else "$n", style = Lk.sansStyle(size, FontWeight.Bold, Lk.white))
            }
        }
    }
}

internal fun Modifier.label(text: String) = semantics { contentDescription = text }

/** The menu "☰" (docs/SPEC.md, 6): on a page — also what can be done with it. */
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
        add(MenuAction(Lucide.Leaf, L.t("eco.title"), tint = { ecoTint() }) {
            Eco.set(!Eco.isOn)
            toast(if (Eco.isOn) L.t("eco.turned_on") else L.t("eco.turned_off"))
        })
        add(MenuAction(Lucide.Settings, L.t("settings.title")) { Ui.open(Screen.Settings) })
    })
}

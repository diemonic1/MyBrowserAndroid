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
                address ?: "Найти или открыть",
                Modifier.weight(1f),
                style = Lk.sansStyle(16.sp, color = if (address == null) FieldHint else FieldText),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconBtn(Lucide.Mic, { openVoiceSearch() }, Modifier.label("Голосовой ввод"), tint = FieldIcon)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            val touch = remember { MutableInteractionSource() }
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(touch, ripple(), onClick = ::openProfiles).label("Профиль: ${AppData.profile.name}"),
                contentAlignment = Alignment.Center,
            ) {
                SyncRing()
                ProfileBadge(AppData.profile, 27.dp, Modifier.pressScale(touch))
            }
            IconBtn(Lucide.SquarePlus, { Ui.open(Screen.Home) }, Modifier.label("Новая вкладка"), tint = Lk.white, size = 25.dp)
            TabCount(AppData.tabs.items.size)
            IconBtn(Lucide.Menu, ::openMainMenu, Modifier.label("Меню"), tint = Lk.white, size = 25.dp)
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
        Modifier.size(44.dp).clip(CircleShape).clickable { Ui.open(Screen.Tabs) }.label("Вкладки: $count"),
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
    Ui.menu = MenuSpec("Меню", null, buildList {
        if (page != null) {
            add(MenuAction(Lucide.Share2, "Поделиться") { share(page.address) })
            // Our own page of an error has nothing to look for in or to translate.
            if (page.error == null) {
                add(
                    if (page.translation.state == PageTranslation.State.None) MenuAction(Lucide.Languages, "Перевести страницу") { page.translation.start() }
                    else MenuAction(Lucide.Languages, "Показать оригинал") { page.translation.showOriginal() },
                )
                add(MenuAction(Lucide.TextSearch, "Найти на странице") { page.find("") })
            }
            add(MenuAction(if (page.desktop) Lucide.Smartphone else Lucide.Monitor, if (page.desktop) "Мобильная версия" else "Версия для ПК") { Browser.switchDesktop() })
            if (page.error == null) add(MenuAction(Lucide.Image, "Сделать скриншот с прокруткой") { Browser.activity?.let { takePageShot(page, it) } })
            // A page of an error isn't worth keeping, a saved one is already kept.
            if (page.isCopy) add(MenuAction(Lucide.Globe, "Открыть из интернета") { page.openLive() })
            else if (page.error == null) add(MenuAction(Lucide.Save, "Сохранить страницу") { page.saver.start() })
            val saved = AppData.bookmarks.find(page.url)
            add(
                if (saved == null) MenuAction(Lucide.BookmarkPlus, "Добавить в закладки") { Ui.bookmark = Bookmark(Bookmark.newId(), page.title.ifBlank { shortAddress(page.url) }, page.url) }
                else MenuAction(Lucide.BookmarkX, "Убрать из закладок") { AppData.changeBookmarks { it.remove(saved.id) }; toast("Убрано из закладок") },
            )
        }
        add(MenuAction(Lucide.Clock, "История", divider = page != null) { Ui.open(Screen.History) })
        add(MenuAction(Lucide.Download, "Загрузки") { Ui.open(Screen.Downloads) })
        add(MenuAction(Lucide.Bookmark, "Закладки") { Ui.open(Screen.Bookmarks) })
        add(MenuAction(Lucide.Puzzle, "Расширения") { Ui.open(Screen.Extensions) })
        add(MenuAction(Lucide.Settings, "Настройки") { Ui.open(Screen.Settings) })
    })
}

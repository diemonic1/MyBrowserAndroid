package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lokal.browser.data.AppData
import com.lokal.browser.data.TabCards
import com.lokal.browser.data.TabState
import com.lokal.browser.web.Browser
import com.lokal.browser.web.SiteIcons
import com.lokal.browser.web.Snapshots
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val Round = Color(0xFF2B2B2B)

/** Open tabs (docs/PLAN.md, 1.5): cards with pictures of the pages, search, "bring back". */
@Composable
fun TabsScreen() {
    val tabs = AppData.tabs.items
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    fun endSearch() { searching = false; query = "" }
    BackHandler(enabled = searching && Ui.nav.current == Screen.Tabs && Ui.menu == null) { endSearch() }
    LaunchedEffect(tabs.isEmpty()) { if (tabs.isEmpty()) endSearch() }
    DisposableEffect(Unit) { onDispose { Browser.forgetClosed() } }

    val shown = remember(tabs, query) { TabCards.order(TabCards.find(tabs, query)) }
    Box(Modifier.fillMaxSize().background(Color.Black).blockTouches().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        AnimatedContent(if (tabs.isEmpty()) 0 else if (shown.isEmpty()) 1 else 2, transitionSpec = { fadeIn(Motion.show()) togetherWith fadeOut(Motion.hide()) }, label = "tabs") { state ->
            when (state) {
                0 -> Message("Нет открытых вкладок", "Здесь будут открытые вами сайты") { PillButton("Новая вкладка") { Ui.open(Screen.Home) } }
                1 -> Message("Ничего не найдено", "Поиск идёт по названиям и адресам вкладок") {}
                else -> Cards(shown)
            }
        }

        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(0.6f to Color.Black, 1f to Color.Transparent)).statusBarsPadding().padding(14.dp)) {
            SearchField(searching, query, tabs.isNotEmpty(), onOpen = { searching = true }, onType = { query = it }, onClose = ::endSearch)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            UndoBar()
            if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) Buttons()
        }
    }
}

@Composable
private fun Message(title: String, text: String, button: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(title, style = Lk.sansStyle(22.sp, FontWeight.Medium, Lk.white), textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(text, style = Lk.sansStyle(15.sp, color = Lk.muted), textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        button()
    }
}

@Composable
private fun Cards(shown: List<TabState>) {
    // Opened at the current tab, if it isn't among the lower rows.
    val state = rememberLazyGridState(shown.indexOfFirst { it.id == AppData.tabs.activeId }.let { if (it < 2 * TabCards.COLUMNS) 0 else it - it % TabCards.COLUMNS })
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 80.dp
    val bottom = maxOf(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 84.dp, WindowInsets.ime.asPaddingValues().calculateBottomPadding() + 12.dp)
    // Right to left and from the bottom up; the cards themselves are ordinary.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        LazyVerticalGrid(
            GridCells.Fixed(TabCards.COLUMNS), Modifier.fillMaxSize(), state, PaddingValues(start = 10.dp, end = 10.dp, top = top, bottom = bottom), reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom), horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(shown, key = { it.id }) { tab ->
                // The one under the finger goes over its neighbours.
                val shift = remember { Animatable(0f) }
                val lifted by remember { derivedStateOf { shift.value != 0f } }
                Box(Modifier.zIndex(if (lifted) 1f else 0f).animateItem(Motion.show(), Motion.move(), Motion.hide())) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Card(tab, tab.id == AppData.tabs.activeId, shift) }
                }
            }
        }
    }
}

@Composable
private fun Card(tab: TabState, active: Boolean, shift: Animatable<Float, AnimationVector1D>) {
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    val touch = remember { MutableInteractionSource() }
    // Thrown away: it closes when it has flown off, or at once if the screen is left before that.
    var leaving by remember { mutableStateOf(false) }
    val gone by rememberUpdatedState(leaving)
    DisposableEffect(tab.id) { onDispose { if (gone && AppData.tabs.items.any { it.id == tab.id }) closeTab(tab.id) } }
    LaunchedEffect(tab.url) { SiteIcons.request(tab.url, fetch = true) }

    Column(
        Modifier.graphicsLayer {
            width = size.width.toInt().coerceAtLeast(1)
            translationX = shift.value
            alpha = (1f - abs(shift.value) / size.width * 0.9f).coerceIn(0f, 1f)
        }.draggable(
            rememberDraggableState { scope.launch { shift.snapTo(shift.value + it) } }, Orientation.Horizontal, enabled = !leaving,
            onDragStopped = { velocity ->
                val away = abs(shift.value) > width * 0.4f && velocity * shift.value >= 0 || abs(velocity) > width * 2.5f && velocity * shift.value > 0
                if (away) {
                    leaving = true
                    shift.animateTo(if (shift.value > 0) width * 1.2f else -width * 1.2f, Motion.hide(), velocity)
                    closeTab(tab.id)
                } else shift.animateTo(0f, spring(stiffness = 600f), velocity)
            },
        ).clickable(touch, null, enabled = !leaving) { showTab(tab.id) },
    ) {
        val ring by animateFloatAsState(if (active) 1f else 0f, Motion.show(), label = "ring")
        Box(Modifier.pressScale(touch, 0.96f).border(2.5.dp, Lk.white.copy(alpha = ring), RoundedCornerShape(22.dp)).padding(5.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1 / Snapshots.RATIO).clip(RoundedCornerShape(17.dp)).background(Lk.card).border(1.dp, Lk.border2, RoundedCornerShape(17.dp))) {
                Picture(tab)
                Box(
                    Modifier.align(Alignment.TopEnd).size(48.dp).clickable(remember { MutableInteractionSource() }, null, enabled = !leaving) { closeTab(tab.id) }.label("Закрыть вкладку"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(28.dp).background(Color(0xD9A6A6A6), CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.X, null, Modifier.size(18.dp), tint = Lk.white) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 6.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val name = tab.title.ifEmpty { shortAddress(tab.url) }
            SiteIcon(tab.url, name, 22.dp)
            Text(name, Modifier.padding(start = 10.dp), style = Lk.sansStyle(13.sp).copy(lineHeight = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The page as it was last seen; without a picture — the site's icon. */
@Composable
private fun Picture(tab: TabState) {
    val version = Snapshots.version(tab.id)
    var image by remember { mutableStateOf<ImageBitmap?>(Snapshots.peek(tab.id)) }
    val atOnce = remember { image != null }
    LaunchedEffect(version) { Snapshots.load(tab.id)?.let { image = it } }
    val picture = image
    if (picture == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { SiteIcon(tab.url, tab.title, 48.dp) }
    } else {
        Image(picture, null, Modifier.fillMaxSize().then(if (atOnce) Modifier else Modifier.appear(1f)), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
    }
}

/** The round button that grows into a field. */
@Composable
private fun SearchField(open: Boolean, query: String, enabled: Boolean, onOpen: () -> Unit, onType: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    Row(Modifier.height(46.dp).clip(CircleShape).background(Round), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Lucide.Search, { if (open) focus.requestFocus() else onOpen() }, Modifier.label("Поиск по вкладкам"), tint = Lk.white, enabled = enabled)
        AnimatedVisibility(open, enter = expandHorizontally(Motion.move()) + fadeIn(Motion.show()), exit = shrinkHorizontally(Motion.show()) + fadeOut(Motion.hide())) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Поиск по вкладкам", style = Lk.sansStyle(16.sp, color = Lk.muted), maxLines = 1)
                    BasicTextField(
                        query, onType, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        textStyle = Lk.sansStyle(16.sp, color = Lk.white), cursorBrush = SolidColor(Lk.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard.clearFocus() },
                    )
                }
                IconBtn(Lucide.X, onClose, Modifier.label("Закрыть поиск"), tint = Lk.muted)
            }
        }
    }
}

/** A few seconds to change one's mind; tabs closed meanwhile come back together. */
@Composable
private fun UndoBar() {
    val closed = Browser.closed
    var count by remember { mutableIntStateOf(1) }
    if (closed.isNotEmpty()) count = closed.size
    LaunchedEffect(closed) {
        if (closed.isEmpty()) return@LaunchedEffect
        delay(5_000)
        Browser.forgetClosed()
    }
    AnimatedVisibility(closed.isNotEmpty(), enter = Motion.riseIn, exit = Motion.riseOut) {
        Row(
            Modifier.padding(bottom = 10.dp).clip(CircleShape).background(Round).padding(start = 18.dp, end = 6.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (count == 1) "Вкладка закрыта" else "Закрыто вкладок: $count", style = Lk.sansStyle(15.sp))
            Box(Modifier.padding(start = 8.dp).clip(CircleShape).clickable(onClick = Browser::undoClosing).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text("Вернуть", style = Lk.sansStyle(15.sp, FontWeight.SemiBold, Lk.accent))
            }
        }
    }
}

@Composable
private fun Buttons() {
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to Color.Black)).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(Modifier.align(Alignment.Center).clip(CircleShape).background(Round).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconBtn(Lucide.Clock, { Ui.open(Screen.History) }, Modifier.label("История"), tint = Lk.white)
            IconBtn(Lucide.Bookmark, { Ui.open(Screen.Bookmarks) }, Modifier.label("Закладки"), tint = Lk.white)
        }
        IconBtn(
            Lucide.SquarePlus, { Ui.open(Screen.Home) },
            Modifier.align(Alignment.CenterEnd).clip(CircleShape).background(Color(0xFFEAEAEA)).label("Новая вкладка"), tint = Color.Black,
        )
    }
}

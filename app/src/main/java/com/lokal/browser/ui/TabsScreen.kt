package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lokal.browser.data.AppData
import com.lokal.browser.data.TabCards
import com.lokal.browser.data.TabState
import com.lokal.browser.data.matching
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.sync.SharedTab
import com.lokal.browser.web.Browser
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.Snapshots
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

internal val TabsRound = Color(0xFF2B2B2B)

/** One of the two bars over the buttons comes or goes, the other moves softly to its new place. */
private val barIn = Motion.riseIn + expandVertically(Motion.move(), clip = false)
private val barOut = Motion.riseOut + shrinkVertically(Motion.move(), clip = false)

/** Open tabs (docs/SPEC.md, 5): cards with pictures of the pages, search, "bring back"; also those of other devices. */
@Composable
fun TabsScreen() {
    val tabs = Browser.tabs
    val session = Incognito.session
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    fun endSearch() { searching = false; query = "" }
    BackHandler(enabled = searching && Ui.nav.current == Screen.Tabs && Ui.menu == null) { endSearch() }
    DisposableEffect(Unit) { onDispose { Browser.forgetClosed() } }
    val devices = otherDevices()
    var chosen by remember { mutableStateOf<String?>(null) }
    // Its tabs are gone: back to our own.
    if (chosen != null && chosen !in devices) chosen = null
    val other = chosen?.let(devices::get)
    LaunchedEffect(tabs.isEmpty(), other == null) { if (tabs.isEmpty() && other == null) endSearch() }

    // Not while something is looked for: it would seem to close only what is found.
    val closesAll = !searching && other == null && !session?.tabs?.items.isNullOrEmpty()
    val shown = remember(tabs, query) { TabCards.order(TabCards.find(tabs, query)) }
    Box(Modifier.fillMaxSize().background(Color.Black).blockTouches().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        val top = if (devices.isEmpty()) 20.dp else 76.dp
        AnimatedContent(chosen, transitionSpec = { fadeIn(Motion.show()) togetherWith fadeOut(Motion.hide()) }, label = "device") { device ->
            if (device != null) {
                // What was there stays while it goes away.
                var last by remember { mutableStateOf(emptyList<SharedTab>()) }
                devices[device]?.let { last = it.tabs }
                val found = remember(last, query) { TabCards.order(last.matching(query) { "${it.title} ${it.url}" }) }
                if (found.isEmpty()) NothingFound() else OtherCards(found, top, onOpen = { openInNewTab(it.url) }, onClose = { AppData.closeOtherTab(device, it) })
            } else AnimatedContent(if (tabs.isEmpty()) 0 else if (shown.isEmpty()) 1 else 2, transitionSpec = { fadeIn(Motion.show()) togetherWith fadeOut(Motion.hide()) }, label = "tabs") { state ->
                when (state) {
                    0 -> Message(L.t("tabs.empty"), L.t("tabs.empty_hint")) { PillButton(L.t("tabs.new_tab"), scale = 1.7f) { Ui.open(Screen.Home) } }
                    1 -> NothingFound()
                    else -> Cards(shown, top, closesAll)
                }
            }
        }

        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(0.6f to Color.Black, 1f to Color.Transparent)).statusBarsPadding().padding(bottom = 10.dp), contentAlignment = Alignment.TopCenter) {
            AnimatedVisibility(devices.isNotEmpty(), enter = fadeIn(Motion.show()), exit = fadeOut(Motion.hide())) {
                Box(Modifier.padding(vertical = 12.dp)) { DeviceCapsule(other?.name ?: ownDeviceName()) { openDeviceMenu(devices, chosen) { chosen = it } } }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            UndoBar()
            AnimatedVisibility(closesAll, enter = barIn, exit = barOut) { CloseIncognitoButton(::closeIncognito) }
            Buttons(searching) { SearchField(searching, query, tabs.isNotEmpty() || other != null, onOpen = { searching = true }, onType = { query = it }, onClose = ::endSearch) }
        }
    }
}

@Composable
private fun NothingFound() = Message(L.t("common.nothing_found"), L.t("tabs.nothing_found_hint")) {}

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
private fun Cards(shown: List<TabState>, top: Dp, raised: Boolean) {
    // Opened at the current tab, if it isn't among the lower rows.
    val state = rememberLazyGridState(shown.indexOfFirst { it.id == Browser.activeId }.let { if (it < 2 * TabCards.COLUMNS) 0 else it - it % TabCards.COLUMNS })
    // The lowest cards aren't under the button.
    val room by animateDpAsState(if (raised) INCOGNITO_BUTTON.forText() + 10.dp else 0.dp, Motion.move(), label = "room")
    CardGrid(state, top, room) {
        items(shown, key = { it.id }) { tab ->
            // The one under the finger goes over its neighbours.
            val shift = remember { mutableFloatStateOf(0f) }
            val lifted by remember { derivedStateOf { shift.floatValue != 0f } }
            Box(Modifier.zIndex(if (lifted) 1f else 0f).animateItem(Motion.show(), Motion.move(), Motion.hide())) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Card(tab, tab.id == Browser.activeId, shift) }
            }
        }
    }
}

/** Right to left and from the bottom up; the cards themselves are ordinary. */
@Composable
private fun CardGrid(state: LazyGridState, top: Dp, room: Dp = 0.dp, content: LazyGridScope.() -> Unit) {
    val above = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + top
    val below = maxOf(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(), WindowInsets.ime.asPaddingValues().calculateBottomPadding()) + 84.dp + room
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        LazyVerticalGrid(
            GridCells.Fixed(TabCards.COLUMNS), Modifier.fillMaxSize(), state, PaddingValues(start = 10.dp, end = 10.dp, top = above, bottom = below), reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content,
        )
    }
}

/** Tabs of another device. */
@Composable
internal fun OtherCards(shown: List<SharedTab>, top: Dp, onOpen: (SharedTab) -> Unit, onClose: (SharedTab) -> Unit) {
    // An id is not promised to be there, nor to be the only one.
    val keyed = remember(shown) {
        val met = HashMap<String, Int>()
        shown.map { t -> (t.id ?: t.url).let { k -> "$k ${met.merge(k, 1, Int::plus)}" } to t }
    }
    CardGrid(rememberLazyGridState(), top) {
        items(keyed, key = { it.first }) { (_, tab) ->
            Box(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { OtherCard(tab, { onOpen(tab) }, { onClose(tab) }) }
            }
        }
    }
}

@Composable
private fun Card(tab: TabState, active: Boolean, shift: MutableFloatState) {
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    // The finger writes the place itself, at once. Through a coroutine for every step a late one would stop the flying off, and the card would hang half way.
    var flight by remember { mutableStateOf<Job?>(null) }
    val touch = remember { MutableInteractionSource() }
    // Thrown away: it closes when it has flown off, or at once if the screen is left before that.
    var leaving by remember { mutableStateOf(false) }
    val gone by rememberUpdatedState(leaving)
    DisposableEffect(tab.id) { onDispose { if (gone && Browser.tabs.any { it.id == tab.id }) closeTab(tab.id) } }
    // Kept while the card of a closed tab melts.
    val session = remember { Incognito.session?.takeIf { it.has(tab.id) } }
    // Nothing is asked for and nothing of the profile is shown for a site opened in incognito.
    if (session == null) LaunchedEffect(tab.url) { BookmarkIcons.request(tab.url, fetch = true) }
    val icon = if (session == null) BookmarkIcons.of(tab.url) else session.iconOf(tab)

    Column(
        Modifier.onSizeChanged { width = it.width.coerceAtLeast(1) }.graphicsLayer {
            translationX = shift.floatValue
            alpha = (1f - abs(shift.floatValue) / size.width * 0.9f).coerceIn(0f, 1f)
        }.draggable(
            rememberDraggableState { if (!leaving) shift.floatValue += it }, Orientation.Horizontal, enabled = !leaving,
            onDragStarted = { if (!leaving) flight?.cancel() },
            onDragStopped = { velocity ->
                if (leaving) return@draggable
                val from = shift.floatValue
                val away = abs(from) > width * 0.4f && velocity * from >= 0 || abs(velocity) > width * 2.5f && velocity * from > 0
                leaving = away
                flight = scope.launch {
                    if (away) {
                        animate(from, if (from > 0) width * 1.2f else -width * 1.2f, velocity, Motion.hide()) { at, _ -> shift.floatValue = at }
                        closeTab(tab.id)
                    } else animate(from, 0f, velocity, spring(stiffness = 600f)) { at, _ -> shift.floatValue = at }
                }
            },
        ).clickable(touch, null, enabled = !leaving) { showTab(tab.id) },
    ) {
        val ring by animateFloatAsState(if (active) 1f else 0f, Motion.show(), label = "ring")
        Box(Modifier.pressScale(touch, 0.96f).border(2.5.dp, Lk.white.copy(alpha = ring), RoundedCornerShape(22.dp)).padding(5.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1 / Snapshots.RATIO).clip(RoundedCornerShape(17.dp)).background(Lk.card).border(if (session == null) 1.dp else 2.dp, if (session == null) Lk.border2 else IncognitoLook.card, RoundedCornerShape(17.dp))) {
                Picture(tab, icon)
                if (session != null) MaskBadge(28.dp, Modifier.align(Alignment.TopStart).padding(10.dp), IncognitoLook.cardMask)
                CardCross({ closeTab(tab.id) }, Modifier.align(Alignment.TopEnd), enabled = !leaving)
            }
        }
        CardName(tab.url, tab.title.ifEmpty { shortAddress(tab.url) }, icon)
    }
}

/** The page as it was last seen; without a picture — the site's icon. */
@Composable
private fun Picture(tab: TabState, icon: ImageBitmap?) {
    val version = Snapshots.version(tab.id)
    var image by remember { mutableStateOf<ImageBitmap?>(Snapshots.peek(tab.id)) }
    val atOnce = remember { image != null }
    LaunchedEffect(version) { Snapshots.load(tab.id)?.let { image = it } }
    val picture = image
    if (picture == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { SiteIcon(tab.url, tab.title, 48.dp, icon) }
    } else {
        Image(picture, null, Modifier.fillMaxSize().then(if (atOnce) Modifier else Modifier.appear(1f)), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
    }
}

/** The round button that grows into a field. */
@Composable
private fun SearchField(open: Boolean, query: String, enabled: Boolean, onOpen: () -> Unit, onType: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    Row(Modifier.height(46.dp).clip(CircleShape).background(TabsRound), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Lucide.Search, { if (open) focus.requestFocus() else onOpen() }, Modifier.label(L.t("tabs.search")), tint = Lk.white, enabled = enabled)
        AnimatedVisibility(open, enter = expandHorizontally(Motion.move()) + fadeIn(Motion.show()), exit = shrinkHorizontally(Motion.show()) + fadeOut(Motion.hide())) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(L.t("tabs.search"), style = Lk.sansStyle(16.sp, color = Lk.muted), maxLines = 1)
                    BasicTextField(
                        query, onType, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        textStyle = Lk.sansStyle(16.sp, color = Lk.white), cursorBrush = SolidColor(Lk.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard.clearFocus() },
                    )
                }
                IconBtn(Lucide.X, onClose, Modifier.label(L.t("common.close_search")), tint = Lk.muted)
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
    AnimatedVisibility(closed.isNotEmpty(), enter = barIn, exit = barOut) {
        Row(
            Modifier.padding(bottom = 10.dp).clip(CircleShape).background(TabsRound).padding(start = 18.dp, end = 6.dp).height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (count == 1) L.t("tabs.closed_one") else L.t("tabs.closed_count", "count" to count), style = Lk.sansStyle(15.sp))
            Box(Modifier.padding(start = 8.dp).clip(CircleShape).clickable(onClick = Browser::undoClosing).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(L.t("tabs.undo_close"), style = Lk.sansStyle(15.sp, FontWeight.SemiBold, Lk.accent))
            }
        }
    }
}

/** [search] is on the left and, while open, takes the whole row. */
@Composable
private fun Buttons(searching: Boolean, search: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to Color.Black)).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp)) {
        // First the others go away: the field grows over their place.
        val others by animateFloatAsState(if (searching) 0f else 1f, if (searching) Motion.hide() else Motion.show(), label = "others")
        if (others > 0f) Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = others }.clip(CircleShape).background(TabsRound).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconBtn(Lucide.Clock, { Ui.open(Screen.History) }, Modifier.label(L.t("history.title")), tint = Lk.white)
            IconBtn(Lucide.Bookmark, { Ui.open(Screen.Bookmarks) }, Modifier.label(L.t("bookmarks.title")), tint = Lk.white)
            IconBtn(IncognitoLook.Mask, ::openIncognitoHome, Modifier.label(L.t("incognito.turn_on")), tint = Lk.white)
        }
        if (others > 0f) IconBtn(
            Lucide.SquarePlus, { Ui.open(Screen.Home) },
            Modifier.align(Alignment.CenterEnd).graphicsLayer { alpha = others }.clip(CircleShape).background(Color(0xFFEAEAEA)).label(L.t("tabs.new_tab")), tint = Color.Black,
        )
        Box(Modifier.align(Alignment.CenterStart)) { search() }
    }
}

package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lokal.browser.data.AppData
import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.Settings
import com.lokal.browser.data.moved
import com.lokal.browser.l10n.L
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.lokal.browser.web.WeatherNow
import com.lokal.browser.web.weatherPage
import androidx.compose.ui.geometry.Rect

private val Haze = Color(0xFF9C9A9F)
private const val HAZE = 0.15f
private val HAZE_HEIGHT = 90.dp

/** The main screen, also "a new tab" (docs/PLAN.md, 1.3): the picture, the clock, the panel; the site buttons come down after the finger. */
@Composable
fun HomeScreen() {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) Backgrounds.choose(uri) }
    val haptic = LocalHapticFeedback.current
    var panel by remember { mutableIntStateOf(0) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Lk.bg).blockTouches()) {
        val density = LocalDensity.current
        val height = constraints.maxHeight.toFloat()
        val status = WindowInsets.statusBars.getTop(density).toFloat()
        val columns = AppData.settings.homeColumns
        val tile = when (columns) { 2 -> 92.dp; 3 -> 76.dp; else -> 64.dp }
        val buttons = AppData.home
        // Two columns are capsules, lower than squares.
        val capsule = if (columns == 2) DpSize(maxWidth * 0.43f, 58.dp.forText()) else null
        val rowHeight = if (capsule != null) capsule.height + 14.dp else tile + 58.dp
        val grid = with(density) {
            HomeGrid(buttons.size, columns, (maxWidth - 16.dp).toPx() / columns, rowHeight.toPx(), status + 44.dp.toPx(), height - panel - 8.dp.toPx())
        }
        val clockSize = min(maxWidth * 0.21f, maxHeight * 0.13f)
        val clockTop = with(density) { status.toDp() } + maxHeight * 0.03f
        val scope = rememberCoroutineScope()
        val state = remember { HomeState(scope, grid) }
        state.grid = grid
        LaunchedEffect(grid) { state.fit() }

        // Incognito comes over the picture and the clock.
        val dark = animateFloatAsState(if (Ui.incognito) 1f else 0f, Motion.fade(), label = "incognito")
        val hasDark by remember { derivedStateOf { dark.value > 0f } }

        val glass = rememberGlass()
        Box(Modifier.fillMaxSize().then(glass.behind())) {
            Picture(state, status)
            if (hasDark) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dark.value }.background(IncognitoLook.home))
            Clock(state, clockSize, clockTop, status) { 1f - dark.value }
            if (hasDark) IncognitoIntro(
                Modifier.fillMaxSize().statusBarsPadding().padding(bottom = with(density) { panel.toDp() })
                    .graphicsLayer { alpha = dark.value * (1f - state.openness * 2.5f).coerceAtLeast(0f); translationY = -state.pull * 0.25f },
            )
            Buttons(state, buttons, tile, capsule, status, onHold = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                openHomeMenu(if (Ui.incognito) null else ({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }))
            })
        }
        // White icons are to be seen over a light picture too.
        val light = 0.35f * (Backgrounds.current?.bottomLight ?: 0f)
        BottomPanel(
            address = null, leftIcon = Lucide.Plus, leftLabel = L.t("photo_search.title"), onLeft = ::openPhotoMenu, onField = { Ui.editing = "" },
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { panel = it.height }.pulls(state).then(glass.pane({ 0.2f + light * (1f - dark.value) }) { state.shift; state.finger; dark.value }),
            incognito = Ui.incognito, onMask = ::switchIncognito,
        )

        BackHandler(enabled = Ui.incognito && Ui.menu == null && Ui.editing == null && Ui.nav.current == Screen.Home) { switchIncognito() }
        val opened by remember { derivedStateOf { state.shift > 1f } }
        BackHandler(enabled = opened && Ui.menu == null && Ui.editing == null && Ui.nav.current == Screen.Home) { state.close() }
    }
}

/** Where the rows stand and which button is under the finger. In pixels; read only while drawing, so moving rebuilds nothing. */
private class HomeState(private val scope: CoroutineScope, start: HomeGrid) {
    var grid by mutableStateOf(start)

    /** How far the rows are pulled down from the usual position. */
    var shift by mutableFloatStateOf(0f)
        private set
    private var moving: Job? = null
    private val furthest get() = grid.last - grid.closed

    /** Where the weather is on the screen: the layer with the buttons lies above it and gets its taps. */
    var weather: Rect? = null

    /** 0 — usual, 1 — all buttons are seen. */
    val openness: Float get() = if (grid.canOpen) (shift / (grid.open - grid.closed)).coerceIn(0f, 1f) else 0f
    val line: Float get() = grid.closed + shift

    /** How far the finger has gone up from the usual position: on to the tabs. */
    var pull by mutableFloatStateOf(0f)
        private set
    /** With the buttons shown the way up only puts them away. */
    private var canPull = false

    fun grab() {
        moving?.cancel()
        canPull = openness < 0.1f
    }

    fun by(delta: Float) {
        val to = shift - pull + delta
        shift = to.coerceIn(0f, furthest)
        pull = if (canPull) (-to).coerceAtLeast(0f) else 0f
    }

    /** Other rows (columns, buttons, the screen turned): opened stays opened, down to the panel again. */
    fun fit() {
        if (shift > 0f) goTo(shift.coerceIn(grid.open - grid.closed, furthest), 0f)
    }
    fun close() = goTo(0f, 0f)

    /** The finger that has been moving the screen is let go. */
    fun letGo(velocity: Float, decay: DecayAnimationSpec<Float>, dp: Float) {
        if (pull == 0f) return release(velocity, decay)
        if (HomeGrid.opensTabs(pull, velocity, dp)) Ui.open(Screen.Tabs)
        moving?.cancel()
        moving = scope.launch { animate(pull, 0f, animationSpec = Motion.move()) { value, _ -> pull = value } }
    }

    fun release(velocity: Float, decay: DecayAnimationSpec<Float>) {
        val target = grid.settle(line, velocity)
        if (target != null) return goTo(target - grid.closed, velocity)
        moving?.cancel()
        moving = scope.launch {
            val lowest = grid.open - grid.closed
            AnimationState(shift, velocity).animateDecay(decay) {
                shift = value.coerceIn(lowest, furthest)
                if (shift != value) cancelAnimation()
            }
        }
    }

    private fun goTo(target: Float, velocity: Float) {
        moving?.cancel()
        moving = scope.launch {
            animate(shift, target, velocity, spring(Spring.DampingRatioNoBouncy, 600f)) { value, _ -> shift = value.coerceIn(0f, furthest) }
        }
    }

    /** The button being dragged; [finger] — where its corner is on the screen. */
    var dragged by mutableStateOf<String?>(null)
    var finger by mutableStateOf(Offset.Zero)
    /** The order while dragging; saved when let go. */
    var order by mutableStateOf<List<String>?>(null)

    fun reorder() {
        val id = dragged ?: return
        val now = order ?: return
        val at = grid.indexAt(finger.x + grid.cellWidth / 2, line - finger.y - grid.rowHeight / 2)
        val from = now.indexOf(id)
        if (from >= 0 && at != from) order = now.moved(from, at)
    }
}

/** Down — the buttons come, up — the tabs open. */
@Composable
private fun Modifier.pulls(state: HomeState): Modifier {
    val decay = rememberSplineBasedDecay<Float>()
    val dp = LocalDensity.current.density
    return draggable(
        rememberDraggableState { state.by(it) }, Orientation.Vertical,
        onDragStarted = { state.grab() }, onDragStopped = { state.letGo(it, decay, dp) },
    )
}

@Composable
private fun Picture(state: HomeState, status: Float) {
    Box(Modifier.fillMaxSize()) {
        val picture = Backgrounds.current
        // Fades in only when it is late: otherwise it comes together with the screen.
        val atOnce = remember { picture != null }
        if (picture != null) Image(picture.image, null, Modifier.fillMaxSize().then(if (atOnce) Modifier else Modifier.appear(1f)), contentScale = ContentScale.Crop)
        // The top melts into grey; with all buttons shown the whole picture is dimmed, or their names are hard to read.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(0f to Haze.copy(alpha = HAZE), 1f to Color.Transparent, endY = status + HAZE_HEIGHT.toPx()))
            // Under the white clock and icons of the phone, as dark as the picture is light; over a light one they are dark themselves (App.kt).
            val shade = if (picture?.isTopLight == true) 0f else 0.45f * (((picture?.topLight ?: 0f) - 0.3f) / 0.5f).coerceIn(0f, 1f)
            if (shade > 0f) drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = shade), 0.5f to Color.Black.copy(alpha = shade * 0.8f), 1f to Color.Transparent, endY = status * 2))
            drawRect(Color.Black, alpha = 0.4f * state.openness)
        }
    }
}

/** Gives way to the buttons. */
@Composable
private fun Clock(state: HomeState, size: Dp, top: Dp, status: Float, seen: () -> Float) {
    val city = AppData.settings.run { if (weatherOn) weatherCity else null }
    KeepWeather(city)
    val weather = city?.let(WeatherNow::of)
    val picture = Backgrounds.current ?: return
    val density = LocalDensity.current
    // Goes a little after the finger: the screen answers to the way up.
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { translationY = -state.pull * 0.25f }) {
        val from = with(density) { top.toPx() }
        val to = from + with(density) { (size * if (weather == null) 1.4f else 1.5f + 0.3f * AppData.settings.weatherSize / 100).toPx() }
        val dark = remember(picture, constraints, from, to) {
            val haze = HAZE * (1 - (from + to) / 2 / (status + with(density) { HAZE_HEIGHT.toPx() })).coerceIn(0f, 1f)
            ClockFace.isDark(picture.lightAt(constraints.maxWidth, constraints.maxHeight, from, to), Blur.light(intArrayOf(Haze.toArgb()), 1), haze)
        }
        if (weather == null) state.weather = null
        HomeClock(dark, size, top, weather, { state.weather = it }) { (1f - state.openness * 2.5f).coerceAtLeast(0f) * seen() }
    }
}

@Composable
private fun Buttons(state: HomeState, buttons: List<HomeButton>, tile: Dp, capsule: DpSize?, status: Float, onHold: () -> Unit) {
    val hold = remember { mutableStateOf(onHold) }.also { it.value = onHold }
    val decay = rememberSplineBasedDecay<Float>()
    val haptic = LocalHapticFeedback.current
    // A deleted button melts at its place while the others already move.
    var ghost by remember { mutableStateOf<Pair<HomeButton, Offset>?>(null) }
    LaunchedEffect(buttons) { for (b in buttons) BookmarkIcons.request(b.url, fetch = true) }

    // Held near an edge, the button pulls the rows along.
    LaunchedEffect(state.dragged) {
        if (state.dragged == null) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = state.grid.cellWidth * 6 * (now - before) / 1e9f
            before = now
            val middle = state.finger.y + state.grid.rowHeight / 2
            val edge = state.grid.rowHeight * 0.6f
            when {
                middle < status + edge -> state.by(step)
                // Not above the opened position: from there the rows leave the screen.
                middle > state.grid.bottom - edge / 2 && state.line - step >= state.grid.open -> state.by(-step)
                else -> continue
            }
            state.reorder()
        }
    }

    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { 
                detectTapGestures(
                    onLongPress = { hold.value() },
                    onTap = { at ->
                        // Half a finger around it counts too.
                        if (!Ui.incognito && state.openness < 0.1f && state.weather?.inflate(12.dp.toPx())?.contains(at) == true) AppData.settings.run { openInNewTab(weatherPage(weatherSite, weatherSiteUrl, weatherCity)) }
                    },
                )
            }
            .pulls(state)
            // The rows go up into the haze.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = status * 0.6f, endY = state.grid.top + 12.dp.toPx()), blendMode = BlendMode.DstIn)
            }
            .padding(horizontal = 8.dp),
    ) {
        if (buttons.isEmpty()) {
            Tile(
                L.t("common.add"), null, tile, capsule, state.grid, { Offset(0f, state.line + state.grid.y(0)) }, Modifier.appear(),
                onClick = { Ui.button = HomeButton("", "", "") },
            ) { Icon(Lucide.Plus, null, Modifier.size(it / 1.7f), tint = FieldIcon) }
        }
        val order = state.order
        for ((place, b) in buttons.withIndex()) {
            key(b.id) {
                val index = order?.indexOf(b.id)?.takeIf { it >= 0 } ?: place
                val target = Offset(state.grid.x(index), state.grid.y(index))
                val isDragged = state.dragged == b.id
                // Relative to the line.
                val at = remember { Animatable(target, Offset.VectorConverter) }
                LaunchedEffect(target, isDragged) { if (!isDragged) at.animateTo(target, Motion.move()) }
                val lift by animateFloatAsState(if (isDragged) 1.12f else 1f, Motion.show(), label = "lift")
                val scope = rememberCoroutineScope()
                val button = remember { mutableStateOf(b) }.also { it.value = b }

                fun drop() {
                    val new = state.order
                    scope.launch { at.snapTo(state.finger - Offset(0f, state.line)) }
                    state.dragged = null
                    if (new != null) AppData.changeHome { all -> all.sortedBy { new.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } } }
                    state.order = null
                    state.release(0f, decay)
                }
                Tile(
                    b.name.ifEmpty { shortAddress(b.url) }, b.url, tile, capsule, state.grid,
                    { if (state.dragged == b.id) state.finger else at.value + Offset(0f, state.line) },
                    Modifier.pointerInput(b.id) {
                            var way = 0f
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    way = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    state.grab()
                                    state.finger = at.value + Offset(0f, state.line)
                                    state.order = AppData.home.map { it.id }
                                    state.dragged = b.id
                                },
                                onDragEnd = {
                                    drop()
                                    // Held and let go without moving — the menu.
                                    if (way < viewConfiguration.touchSlop) openButtonMenu(button.value) {
                                        ghost = button.value to at.value
                                        AppData.changeHome { all -> all.filter { it.id != b.id } }
                                    }
                                },
                                onDragCancel = { drop() },
                            ) { change, move ->
                                change.consume()
                                way += move.getDistance()
                                state.finger += move
                                if (way >= viewConfiguration.touchSlop) state.reorder()
                            }
                        }.appear().graphicsLayer { scaleX = lift; scaleY = lift },
                    above = isDragged,
                    onClick = { openButton(button.value) },
                ) { SiteIcon(b.url, b.name, it) }
            }
        }
        ghost?.let { (b, place) ->
            key(b.id, "ghost") {
                val left = remember { Animatable(1f) }
                LaunchedEffect(Unit) { left.animateTo(0f, Motion.hide()); ghost = null }
                Tile(
                    b.name.ifEmpty { shortAddress(b.url) }, b.url, tile, capsule, state.grid, { place + Offset(0f, state.line) },
                    Modifier.graphicsLayer { alpha = left.value; scaleX = 0.8f + 0.2f * left.value; scaleY = scaleX }, onClick = {},
                ) { SiteIcon(b.url, b.name, it) }
            }
        }
    }
}

/**
 * A button of the grid, one cell of it; [place] — of its corner, read while drawing. A light square with an icon and the name under it,
 * or, of the size of [capsule], a capsule with both inside. [icon] gets its size.
 */
@Composable
private fun Tile(
    name: String, url: String?, size: Dp, capsule: DpSize?, grid: HomeGrid, place: () -> Offset, modifier: Modifier, above: Boolean = false, onClick: () -> Unit, icon: @Composable (Dp) -> Unit,
) {
    val density = LocalDensity.current
    val touch = remember { MutableInteractionSource() }
    Box(
        Modifier.zIndex(if (above) 1f else 0f).graphicsLayer { place().let { translationX = it.x; translationY = it.y } }
            .size(with(density) { grid.cellWidth.toDp() }, with(density) { grid.rowHeight.toDp() }),
        contentAlignment = if (capsule == null) Alignment.TopCenter else Alignment.Center,
    ) {
        // The holding inside gets the finger first and keeps it from being a tap.
        val holding = Modifier.clickable(touch, null, onClick = onClick).then(modifier)
        if (capsule != null) Capsule(name, url, holding.pressScale(touch, 0.95f).size(capsule), icon = icon)
        else Column(holding.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.pressScale(touch).size(size).clip(RoundedCornerShape(size * 0.3f)).background(Color(0xD9E9E8EC)), contentAlignment = Alignment.Center) { icon(size * 0.7f) }
            Text(
                // A single long word (an address) is cut, not broken in the middle.
                name, Modifier.padding(top = 6.dp).fillMaxWidth(), maxLines = if (' ' in name) 2 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = Lk.sansStyle(13.sp, FontWeight.Medium, Lk.white).copy(lineHeight = 16.sp, shadow = Shadow(Color(0x99000000), Offset(0f, 1f), 6f)),
            )
        }
    }
}

/** The icon on a light circle and the name, on the icon's own colour made calm. */
@Composable
internal fun Capsule(name: String, url: String?, modifier: Modifier, look: IconColors.Look = IconColors.of(url?.let(BookmarkIcons::of)), icon: @Composable (Dp) -> Unit) {
    val color by animateColorAsState(look.capsule, Motion.show(), label = "capsule")
    Row(modifier.clip(CircleShape).background(color).padding(start = 8.dp, end = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(look.circle), contentAlignment = Alignment.Center) { icon(27.dp) }
        Text(name, Modifier.weight(1f), style = Lk.sansStyle(15.sp, FontWeight.Medium, Lk.white).copy(lineHeight = 18.sp), maxLines = if (' ' in name) 2 else 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A site's icon; until there is one — the first letter of its name. */
@Composable
fun SiteIcon(url: String, name: String, size: Dp, icon: ImageBitmap? = BookmarkIcons.of(url)) {
    val shape = RoundedCornerShape(size * 0.24f)
    if (icon != null) {
        Image(icon, null, Modifier.size(size).appear(0.9f).clip(shape), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
    } else {
        Box(Modifier.size(size).clip(shape).background(Color(0xFF5B6B57)), contentAlignment = Alignment.Center) {
            val letter = name.ifBlank { shortAddress(url) }.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
            Text(letter, style = Lk.sansStyle((size.value * 0.5f).sp, FontWeight.SemiBold, Lk.white))
        }
    }
}

private fun openButtonMenu(b: HomeButton, onDelete: () -> Unit) {
    Ui.menu = MenuSpec(
        b.name.ifEmpty { shortAddress(b.url) }, shortAddress(b.url),
        listOf(
            MenuAction(Lucide.Pencil, L.t("common.edit")) { Ui.button = b },
            MenuAction(Lucide.Trash2, L.t("common.delete"), onClick = onDelete),
        ),
    )
}

/** Holding the background; [onPicture] — null where it isn't seen. */
private fun openHomeMenu(onPicture: (() -> Unit)?) {
    Ui.menu = MenuSpec(
        L.t("home.title"), null,
        listOfNotNull(
            onPicture?.let { MenuAction(Lucide.Image, L.t("home.change_background"), onClick = it) },
            if (onPicture == null || AppData.settings.homeBackground == null) null else MenuAction(Lucide.RotateCcw, L.t("home.reset_background")) { Backgrounds.reset() },
            MenuAction(Lucide.Pencil, L.t("home.edit_buttons")) { Ui.open(Screen.EditButtons) },
        ),
    ) { ColumnsRow() }
}

/** The number of columns; the menu stays, the buttons regroup behind it. */
@Composable
internal fun ColumnsRow() {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.LayoutGrid, null, Modifier.size(20.dp), tint = Lk.text)
        Spacer(Modifier.width(16.dp))
        Text(L.t("home.columns"), Modifier.weight(1f), style = Lk.sansStyle(16.sp))
        Row(Modifier.clip(CircleShape).background(Lk.bg).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (n in Settings.COLUMNS) {
                val on = AppData.settings.homeColumns == n
                val fill by animateFloatAsState(if (on) 1f else 0f, Motion.show(), label = "choice")
                Box(
                    Modifier.width(48.dp).height(36.dp).clip(CircleShape).background(Lk.accent.copy(alpha = fill)).clickable { AppData.change { it.copy(homeColumns = n) } }
                        .label(L.t("home.columns_label", "count" to n)),
                    contentAlignment = Alignment.Center,
                ) { Text("$n", style = Lk.sansStyle(15.sp, FontWeight.SemiBold, if (on) Lk.onAccent else Lk.text)) }
            }
        }
    }
}

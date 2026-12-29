package com.lokal.browser.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Animatable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lokal.browser.l10n.L
import com.lokal.browser.web.Browser
import com.lokal.browser.web.Page
import com.lokal.browser.web.PageError
import com.lokal.browser.web.shortAddress
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * A page and the panel under it: the panel takes its place from the page (docs/agents/WEBVIEW.md). Stays in the composition
 * under the other screens, [visible] — it is the one the user sees; [drawn] — also while another screen comes over it or leaves.
 */
@Composable
fun PageScreen(page: Page, visible: Boolean, drawn: Boolean) {
    val density = LocalDensity.current
    val activity = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var panelHeight by remember { mutableIntStateOf(0) }
    val keyboard = WindowInsets.ime.getBottom(density) > 0

    // First through the page's history, then to the tab whose link opened this one (this one closes), then to the main screen (the tab stays).
    val opener = Browser.openerOf(page.tabId)
    BackHandler(enabled = visible && !Ui.covered && (page.hasBack || opener != null)) { if (page.hasBack) page.back() else Browser.returnToOpener() }

    DisposableEffect(visible) {
        if (Browser.isIn(activity)) Browser.setOnScreen(visible)
        onDispose { if (Browser.isIn(activity)) Browser.setOnScreen(false) }
    }
    LaunchedEffect(page, visible) {
        // Not in the background: nothing should wake the phone there.
        if (visible) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                page.checkHeight()
                delay(400)
            }
        }
    }

    // Another tab in place of this one (a link opened a new tab): it comes from the right,
    // and the one returned to — from the left. Nothing else covers the change.
    val arrive = remember { Animatable(0f) }
    var shownPage by remember { mutableStateOf(page) }
    // Remembered: the tab returned from is already closed.
    var shownOpener by remember { mutableStateOf(opener) }
    LaunchedEffect(page) {
        if (shownPage === page) return@LaunchedEffect
        val returned = shownOpener == page.tabId
        shownPage = page
        shownOpener = opener
        if (!visible) return@LaunchedEffect
        arrive.snapTo(if (returned) -1f else 1f)
        arrive.animateTo(0f, Motion.move())
    }
    LaunchedEffect(opener) { if (shownPage === page) shownOpener = opener }

    Box(
        // In the small window there is only the video.
        Modifier.fillMaxSize().background(if (Browser.small) Color.Black else Lk.bg)
            .then(if (Browser.small) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))).clipToBounds(),
    ) {
        val away = if (page.panelShown && !keyboard && page.finding == null) 0f else 1f
        // Leaving, the panel goes a bit later than the page grows: the engine draws the new part with a delay, and it would be seen empty.
        val hidden = animateFloatAsState(away, if (away == 1f) Motion.moveAfter(PAGE_FIRST_MS) else Motion.move(), label = "panel")
        // The page changes its height once, not with every frame: heavy sites lay themselves out anew each time, and scrolling stutters.
        // It grows before the panel leaves and shrinks when the panel has come over it.
        val room = animateFloatAsState(away, if (away == 1f) snap() else snap(Motion.MOVE), label = "room")
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize().graphicsLayer { translationX = arrive.value * size.width / 3 }.asVideoWindow(page) { all ->
                    page.fullHeight = all.maxHeight
                    // Read here and not above: only the layout is done again.
                    val height = (all.maxHeight - (1f - room.value) * panelHeight).roundToInt().coerceAtLeast(0)
                    all.copy(minHeight = height, maxHeight = height)
                },
                factory = { FrameLayout(it) },
                update = { frame ->
                    val web = page.web
                    if (web.parent !== frame && Browser.isIn(activity)) {
                        frame.removeAllViews()
                        (web.parent as? ViewGroup)?.removeView(web)
                        frame.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                    // Hidden, not gone: it keeps its size.
                    frame.visibility = if (drawn) View.VISIBLE else View.INVISIBLE
                },
                onRelease = { it.removeAllViews() },
            )
        }
        if (!drawn || Browser.small) return@Box
        page.cover?.let { PageShotCover(it) }
        page.error?.let { ErrorPage(page, it, with(density) { panelHeight.toDp() }) }
        if (page.recovering) Box(Modifier.fillMaxSize().background(Lk.bg))
        PullIcon(page)

        val plate by animateColorAsState(if (page.incognito) IncognitoLook.panel else PagePanel, Motion.fade(), label = "plate")
        ProgressLine(page) { -(1f - hidden.value) * panelHeight }
        Column(Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = hidden.value * size.height }) {
            OfflineStrip(page)
            SavingStrip(page)
            TranslationStrip(page)
            BottomPanel(
                address = page.address.takeIf { it.isNotEmpty() && it != "about:blank" }?.let(::shortAddress),
                leftIcon = if (page.loading) Lucide.X else Lucide.RefreshCw, leftLabel = if (page.loading) L.t("page.stop") else L.t("page.reload"),
                onLeft = { if (page.loading) page.stop() else page.reload() },
                onField = { Ui.editing = page.address.takeIf { it != "about:blank" }.orEmpty() },
                modifier = Modifier.onSizeChanged { panelHeight = it.height }.background(plate), colors = PanelColors.Page, incognito = page.incognito,
            )
        }
        key(page) { FindBar(page, visible, Modifier.align(Alignment.BottomCenter)) }
    }
}

// Yandex Browser's (docs/reference): the plate of its dark panels.
private val PagePanel = Color(0xFF3A3A3D)
private const val PAGE_FIRST_MS = 150

/** Right above the panel; [up] — how far from the bottom edge, changes while the panel hides. */
@Composable
private fun BoxScope.ProgressLine(page: Page, up: () -> Float) {
    val alpha by animateFloatAsState(if (page.loading) 1f else 0f, Motion.move(), label = "line")
    if (alpha == 0f) return
    val part by animateFloatAsState(if (page.loading) (page.progress / 100f).coerceAtLeast(0.05f) else 1f, label = "progress")
    Box(Modifier.align(Alignment.BottomStart).graphicsLayer { this.alpha = alpha; translationY = up() }.fillMaxWidth(part).height(3.dp).background(Lk.accent))
}

/** Comes from above after the finger, turns until the page is loaded. */
@Composable
private fun BoxScope.PullIcon(page: Page) {
    val target = if (page.refreshing) 1f else (page.pull / Page.PULL_DP).coerceAtMost(1.3f)
    // Under the finger — exactly, let go — comes back softly.
    val part by animateFloatAsState(target, if (page.pull > 0f) snap() else Motion.show(), label = "pull")
    if (part <= 0.01f) return
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "turn")
    Box(
        Modifier.align(Alignment.TopCenter).padding(top = 14.dp).graphicsLayer { translationY = (part - 1f) * 56.dp.toPx() }
            .shadow(6.dp, CircleShape).background(Lk.card, CircleShape).size(42.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Lucide.RefreshCw, null, Modifier.size(22.dp).graphicsLayer { rotationZ = if (page.refreshing) turn else part * 270f },
            tint = if (part >= 1f) Lk.accent else Lk.muted,
        )
    }
}

/** Our own page instead of the engine's (it is in English and looks foreign). */
@Composable
private fun ErrorPage(page: Page, error: PageError, bottom: androidx.compose.ui.unit.Dp) {
    Column(
        Modifier.fillMaxSize().background(Lk.bg).blockTouches().appear(0.98f).padding(bottom = bottom).verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val certificate = error.kind == PageError.Kind.Certificate
        Spacer(Modifier.height(80.dp))
        Icon(if (certificate) Lucide.TriangleAlert else Lucide.Globe, null, Modifier.size(44.dp), tint = if (certificate) Lk.red else Lk.muted)
        Spacer(Modifier.height(18.dp))
        Text(error.title, style = Lk.sansStyle(20.sp, FontWeight.SemiBold, Lk.white), textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(error.text, style = Lk.sansStyle(15.sp, color = Lk.muted), textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (certificate) {
            PillButton(L.t("page.leave_site"), filled = true) { if (page.hasBack) page.back() else Ui.back() }
            Spacer(Modifier.height(10.dp))
            PillButton(L.t("page.open_anyway")) { page.openInsecure() }
        } else PillButton(L.t("page.reload"), filled = true) { page.reload() }
    }
}

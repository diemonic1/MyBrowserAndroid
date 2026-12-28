package com.lokal.browser.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.lokal.browser.ext.ExtWeb
import com.lokal.browser.ext.Extensions
import com.lokal.browser.l10n.L

/** A page of an extension over everything: its small window — a sheet from the bottom, its settings — the whole screen. */
@Composable
fun ExtensionWindow() {
    val now = Extensions.window
    // The page itself is destroyed at once; its sheet goes away empty. Settings opened from the small window: one goes while the other comes.
    var sheet by remember { mutableStateOf<ExtWeb?>(null) }
    var screen by remember { mutableStateOf<ExtWeb?>(null) }
    if (now != null) if (now.popup) sheet = now else screen = now
    BackHandler(enabled = now != null) { if (now?.web?.canGoBack() == true) now.web.goBack() else Extensions.closeWindow() }
    AnimatedVisibility(now != null && now.popup, Modifier.zIndex(3f), enter = fadeIn(Motion.show()), exit = fadeOut(Motion.hide())) {
        val shown = sheet ?: return@AnimatedVisibility
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(interactionSource = null, indication = null) { Extensions.closeWindow() }.statusBarsPadding().imePadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val height by animateDpAsState((if (shown.height > 0) shown.height.dp else 320.dp).coerceIn(80.dp, maxHeight - 120.dp), Motion.show(), label = "height")
            Column(
                Modifier.animateEnterExit(Motion.sheetIn, Motion.sheetOut).fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Lk.card).blockTouches().navigationBarsPadding(),
            ) {
                Bar(shown)
                Page(shown, Modifier.fillMaxWidth().height(height))
            }
        }
    }
    AnimatedVisibility(now != null && !now.popup, Modifier.zIndex(3f), enter = Motion.riseIn, exit = Motion.riseOut) {
        val shown = screen ?: return@AnimatedVisibility
        Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Bar(shown)
            Page(shown, Modifier.fillMaxWidth().weight(1f))
        }
    }
    now?.let { w -> w.ask?.let { ScriptAsk(w, it) } }
}

@Composable
private fun Bar(w: ExtWeb) = Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    val name = w.ext.manifest.name
    Text(if (w.popup || w.title.isBlank() || w.title == name) name else "$name — ${w.title}", Modifier.weight(1f), style = Lk.sansStyle(16.sp, FontWeight.SemiBold, Lk.white), maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (w.popup && w.ext.manifest.options != null) IconBtn(Lucide.Settings, { Extensions.openOptions(w.ext.id) }, Modifier.label(L.t("extensions.settings_label")), tint = Lk.muted, size = 20.dp)
    IconBtn(Lucide.X, Extensions::closeWindow, Modifier.label(L.t("common.close")), size = 20.dp)
}

@Composable
private fun Page(w: ExtWeb, modifier: Modifier) = Box(modifier) {
    key(w) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { FrameLayout(it) },
            update = { frame ->
                if (Extensions.window === w && w.web.parent !== frame) {
                    (w.web.parent as? ViewGroup)?.removeView(w.web)
                    frame.addView(w.web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            onRelease = { it.removeAllViews() },
        )
    }
}

/** `alert`, `confirm` and `prompt` of an extension's page. */
@Composable
private fun ScriptAsk(w: ExtWeb, ask: ExtWeb.Ask) = key(ask) {
    var text by remember { mutableStateOf(TextFieldValue(ask.default.orEmpty())) }
    ConfirmDialog(w.ext.manifest.name, { ask.answer(null) }) {
        if (ask.text.isNotEmpty()) Text(ask.text, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), style = Lk.sansStyle(15.sp))
        if (ask.default != null) { Spacer(Modifier.height(12.dp)); LkTextField(text, { text = it }) { ask.answer(text.text) } }
        DialogButtons {
            if (ask.canRefuse) PillButton(L.t("common.cancel")) { ask.answer(null) }
            PillButton(L.t("extensions.prompt_ok"), filled = true) { ask.answer(text.text) }
        }
    }
}

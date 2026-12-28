package com.lokal.browser.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.Hsv
import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.l10n.L

/** The colour of something in a row of a list; a tap changes it. */
@Composable
internal fun ColorCell(color: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val touch = remember { MutableInteractionSource() }
    val shown by animateColorAsState(colorOf(color), Motion.show(), label = "colour")
    Box(modifier.size(44.dp).clip(CircleShape).clickable(touch, ripple(), onClick = onClick), contentAlignment = Alignment.Center) {
        Spacer(Modifier.pressScale(touch).size(24.dp).clip(RoundedCornerShape(7.dp)).background(shown).border(1.dp, Color.White.copy(alpha = 0.27f), RoundedCornerShape(7.dp)))
    }
}

/** Nothing changes until "Сохранить". The colour left as it was doesn't become a chosen one: then [onDismiss]. */
@Composable
internal fun ColorDialog(p: ProfileInfo, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val first = ProfileColor.of(p)
    var hsv by remember(p.id) { mutableStateOf(Hsv.of(first)) }
    val color = hsv.toColor()
    ConfirmDialog(L.t("color_picker.title"), onDismiss) {
        // A phone on its side is low.
        val low = LocalConfiguration.current.screenHeightDp < 480
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                LetterBadge(p.name, 40.dp, colorOf(color), letterOn(color))
                Text(p.name, Modifier.weight(1f).padding(horizontal = 12.dp), style = Lk.sansStyle(16.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(color, style = Lk.monoStyle(13.sp))
            }
            Shades(hsv, color, Modifier.fillMaxWidth().height(if (low) 110.dp else 190.dp)) { s, v -> hsv = hsv.copy(saturation = s, value = v) }
            Hues(hsv.hue, Modifier.fillMaxWidth().padding(top = 10.dp).height(36.dp)) { hsv = hsv.copy(hue = it) }
        }
        DialogButtons(L.t("common.save"), onCancel = onDismiss) { if (color == first) onDismiss() else onSave(color) }
    }
}

/** To the right — more colour, down — darker. */
@Composable
private fun Shades(hsv: Hsv, color: String, modifier: Modifier, onChange: (saturation: Float, value: Float) -> Unit) {
    val finger = rememberFinger { x, y -> onChange(x, 1 - y) }
    val thumb by animateFloatAsState(if (finger.isDown) 1.3f else 1f, Motion.show(), label = "thumb")
    val pure = colorOf(Hsv(hsv.hue, 1f, 1f).toColor())
    Box(modifier.then(finger.modifier).semantics { contentDescription = L.t("color_picker.saturation_and_brightness"); stateDescription = color }) {
        Spacer(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).drawBehind {
            drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black)))
        })
        Spacer(Modifier.fillMaxSize().drawBehind { thumb(Offset(size.width * hsv.saturation, size.height * (1 - hsv.value)), thumb, colorOf(color)) })
    }
}

private val Rainbow = List(7) { colorOf(Hsv(it * 60f, 1f, 1f).toColor()) }

@Composable
private fun Hues(hue: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    val finger = rememberFinger { x, _ -> onChange(x * 360) }
    val thumb by animateFloatAsState(if (finger.isDown) 1.3f else 1f, Motion.show(), label = "thumb")
    val now by rememberUpdatedState(onChange)
    Box(
        modifier.then(finger.modifier).semantics {
            contentDescription = L.t("color_picker.hue")
            progressBarRangeInfo = ProgressBarRangeInfo(hue, 0f..360f)
            setProgress { now(it.coerceIn(0f, 360f)); true }
        },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(Brush.horizontalGradient(Rainbow)))
        Spacer(Modifier.fillMaxSize().drawBehind { thumb(Offset(size.width * hue / 360, size.height / 2), thumb, colorOf(Hsv(hue, 1f, 1f).toColor())) })
    }
}

private fun DrawScope.thumb(at: Offset, scale: Float, color: Color) {
    val r = 10.dp.toPx() * scale
    drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.5.dp.toPx(), at)
    drawCircle(color, r, at)
    drawCircle(Color.White, r - 1.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
}

private class Finger(val modifier: Modifier, val isDown: Boolean)

/** The touch and everything after it, also outside the borders; [onMove] gets parts of the width and the height, 0..1. */
@Composable
private fun rememberFinger(onMove: (x: Float, y: Float) -> Unit): Finger {
    val move by rememberUpdatedState(onMove)
    var isDown by remember { mutableStateOf(false) }
    val modifier = remember {
        // From the edge of the screen Android would take it for "Back".
        Modifier.systemGestureExclusion().pointerInput(Unit) {
            fun to(at: Offset) = move((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                isDown = true
                try {
                    to(down.position)
                    drag(down.id) { it.consume(); to(it.position) }
                } finally {
                    isDown = false
                }
            }
        }
    }
    return Finger(modifier, isDown)
}

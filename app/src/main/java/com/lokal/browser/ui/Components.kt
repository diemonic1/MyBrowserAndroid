package com.lokal.browser.ui

import androidx.compose.runtime.remember
import androidx.compose.material3.ripple
import androidx.compose.animation.Crossfade
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex

import com.lokal.browser.BrowserApp

// Basic pieces from VideoPlayer_Android ui/Components.kt and ui/VideoDialogs.kt.

@Composable
fun IconBtn(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Lk.text, size: Dp = 22.dp, enabled: Boolean = true) {
    val touch = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(touch, ripple(), enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // Another icon in the same button (refresh and stop) changes softly.
        Crossfade(icon, Modifier.pressScale(touch), Motion.show(), label = "icon") {
            Icon(it, null, Modifier.size(size), tint = if (enabled) tint else Lk.subtle)
        }
    }
}

@Composable
fun PillButton(text: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(touch)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(if (enabled) Lk.accent else Lk.card) else Modifier.border(1.dp, Lk.border2, CircleShape))
            .clickable(touch, ripple(), enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text, style = Lk.sansStyle(14.sp, FontWeight.Medium, if (filled) Lk.onAccent else Lk.text))
    }
}

@Composable
fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Lk.sansStyle(15.sp), modifier = Modifier.weight(1f))
        Switch(
            checked, onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Lk.onAccent, checkedTrackColor = Lk.accent,
                uncheckedThumbColor = Lk.muted, uncheckedTrackColor = Lk.card, uncheckedBorderColor = Lk.border2,
            ),
        )
    }
}

/** Swallows taps so they don't fall through an overlay. */
fun Modifier.blockTouches() = this.clickable(interactionSource = MutableInteractionSource(), indication = null) {}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = Lk.label(), modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
fun Hint(text: String) {
    Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

/** A centred card over a dimmed screen; a tap outside closes it (or "Back"). */
@Composable
fun ConfirmDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().zIndex(5f).appear().clip(RoundedCornerShape(16.dp)).background(Lk.card)
                .border(1.dp, Lk.border, RoundedCornerShape(16.dp)).padding(18.dp),
        ) {
            Text(title, style = Lk.sansStyle(17.sp, FontWeight.SemiBold, Lk.white))
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

fun toast(text: String) = Toast.makeText(BrowserApp.instance, text, Toast.LENGTH_SHORT).show()

/** A button whose stage hasn't come yet. */
fun notReady() = toast("Пока не готово")

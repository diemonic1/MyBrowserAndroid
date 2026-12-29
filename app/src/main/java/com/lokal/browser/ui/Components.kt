package com.lokal.browser.ui

import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.remember
import androidx.compose.material3.ripple
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex

import com.lokal.browser.BrowserApp
import com.lokal.browser.l10n.L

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

/** A [scale]d one keeps its text on one line: letters that don't fit get smaller. */
@Composable
fun PillButton(text: String, filled: Boolean = false, enabled: Boolean = true, scale: Float = 1f, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(touch)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(if (enabled) Lk.accent else Lk.card) else Modifier.border(1.dp, Lk.border2, CircleShape))
            .clickable(touch, ripple(), enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp * scale, vertical = 8.dp * scale),
    ) {
        val style = Lk.sansStyle(14.sp * scale, FontWeight.Medium, if (!enabled) Lk.subtle else if (filled) Lk.onAccent else Lk.text)
        if (scale == 1f) Text(text, style = style)
        else BasicText(text, style = style, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize))
    }
}

/** The height of a row of text: grows with big letters chosen in the phone's settings. */
@Composable
internal fun Dp.forText(): Dp = this * LocalDensity.current.fontScale.coerceAtLeast(1f)

@Composable
fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = Lk.sansStyle(15.sp), modifier = Modifier.weight(1f))
        LkSwitch(checked, onChange)
    }
}

@Composable
fun LkSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = Switch(
    checked, onChange, modifier,
    colors = SwitchDefaults.colors(
        checkedThumbColor = Lk.onAccent, checkedTrackColor = Lk.accent,
        uncheckedThumbColor = Lk.muted, uncheckedTrackColor = Lk.card, uncheckedBorderColor = Lk.border2,
    ),
)

/** A choice among a few: the chosen one in the accent colour with a check. [icon] — before the text. */
@Composable
fun ChoiceRow(text: String, selected: Boolean, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val color by animateColorAsState(if (selected) Lk.accent else Lk.text, Motion.show(), label = "chosen")
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp).height(20.dp.forText()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Box(Modifier.padding(end = 14.dp)) { icon() }
        Text(text, style = Lk.sansStyle(15.sp, color = color), modifier = Modifier.weight(1f))
        AnimatedVisibility(selected, enter = fadeIn(Motion.show()) + scaleIn(Motion.show()), exit = fadeOut(Motion.hide())) { Icon(Lucide.Check, null, Modifier.size(18.dp), tint = Lk.accent) }
    }
}

/** Swallows taps so they don't fall through an overlay. */
fun Modifier.blockTouches() = this.clickable(interactionSource = MutableInteractionSource(), indication = null) {}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(L.locale), style = Lk.label(), modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
fun Hint(text: String) {
    Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

@Composable
fun LkTextField(
    value: TextFieldValue, onChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier, placeholder: String = "",
    type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Done, onAction: () -> Unit = {},
) {
    BasicTextField(
        value, onChange, modifier, singleLine = true,
        textStyle = Lk.sansStyle(15.sp, color = Lk.white), cursorBrush = SolidColor(Lk.accent),
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = action), keyboardActions = if (action == ImeAction.Next) KeyboardActions.Default else KeyboardActions { onAction() },
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Lk.bg)
                    .border(1.dp, Lk.border2, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                if (value.text.isEmpty()) Text(placeholder, style = Lk.sansStyle(15.sp, color = Lk.subtle), maxLines = 1)
                inner()
            }
        },
    )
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
fun notReady() = toast(L.t("common.not_ready"))

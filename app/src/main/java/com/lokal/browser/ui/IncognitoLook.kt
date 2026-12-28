package com.lokal.browser.ui

import android.view.inputmethod.EditorInfo
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.l10n.L

// How incognito looks everywhere (docs/agents/INCOGNITO.md): the mask and the purple of the PC.

object IncognitoLook {
    /** The same on the PC: `TabContext.IncognitoColor`. */
    val color = Color(0xFFA93DE8)
    /** For small letters and lines on the dark. */
    val light = Color(0xFFCF93F5)
    val bg = Color(0xFF1A141F)
    val panel = Color(0xFF2E2336)
    val home = Brush.verticalGradient(listOf(Color(0xFF2B1D36), Color(0xFF140F18)))
}

/** In place of the picture of a profile. */
@Composable
internal fun MaskBadge(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(IncognitoLook.color, CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.VenetianMask, null, Modifier.size(size * 0.72f), tint = Lk.white) }
}

/** On the main screen; [on] — it is in incognito now. */
@Composable
internal fun MaskButton(on: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (on) IncognitoLook.color else IncognitoLook.color.copy(alpha = 0f), Motion.fade(), label = "mask")
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(touch, ripple(), onClick = onClick).label(if (on) L.t("incognito.turn_off") else L.t("incognito.turn_on")),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.pressScale(touch).size(38.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.VenetianMask, null, Modifier.size(25.dp), tint = Lk.white) }
    }
}

/** What the dark main screen says. */
@Composable
internal fun IncognitoIntro(modifier: Modifier) {
    BoxWithConstraints(modifier.padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
        // A phone on its side.
        val low = maxHeight < 300.dp
        @Composable fun Words(align: TextAlign) {
            Text(L.t("incognito.home_title"), style = Lk.sansStyle(22.sp, FontWeight.SemiBold, Lk.white), textAlign = align)
            Spacer(Modifier.height(8.dp))
            Text(L.t("incognito.home_text"), Modifier.widthIn(max = 420.dp), style = Lk.sansStyle(15.sp, color = Color(0xFFBCAAC7)).copy(lineHeight = 21.sp), textAlign = align)
        }
        if (low) Row(Modifier, Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            MaskBadge(64.dp)
            Column(Modifier.weight(1f, fill = false)) { Words(TextAlign.Start) }
        } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MaskBadge(88.dp)
            Spacer(Modifier.height(22.dp))
            Words(TextAlign.Center)
        }
    }
}

internal val INCOGNITO_BUTTON = 44.dp

/** Over the buttons of the tabs screen. */
@Composable
internal fun CloseIncognitoButton(onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Row(
        Modifier.padding(horizontal = 14.dp).padding(bottom = 6.dp).pressScale(touch, 0.96f).clip(CircleShape).background(IncognitoLook.panel).clickable(touch, ripple(), onClick = onClick)
            .height(INCOGNITO_BUTTON.forText()).padding(start = 8.dp, end = 18.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        MaskBadge(28.dp)
        Text(L.t("incognito.close_all"), Modifier.weight(1f, fill = false), style = Lk.sansStyle(15.sp, FontWeight.Medium, Lk.white), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The keyboard learns nothing from what is typed into our own fields while [Ui.incognito]; pages do the same by themselves (web/BrowserWebView). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SecretInput(content: @Composable () -> Unit) {
    val secret = remember {
        PlatformTextInputInterceptor { request, next ->
            next.startInputMethod(
                if (!Ui.incognito) request else object : PlatformTextInputMethodRequest {
                    override fun createInputConnection(outAttributes: EditorInfo) = request.createInputConnection(outAttributes).also {
                        outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    }
                },
            )
        }
    }
    InterceptPlatformTextInput(secret, content)
}

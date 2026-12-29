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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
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

// How incognito looks everywhere (docs/agents/INCOGNITO.md). The mask and the colours were chosen by the user on a stand:
// ../MyBrowserWindows/development materials/incognito-color.html.

object IncognitoLook {
    /** The button and the big mask of the main screen. */
    val color = Color(0xFF352F78)
    /** The mask on the panel of a page. */
    val page = Color(0xFF472EA5)
    /** On the tabs screen: the frame of a card and the masks. */
    val card = Color(0xFF3B2B7B)
    val cardMask = Color(0xFF3B2D71)
    /** For small letters and lines on the dark. */
    val light = Color(0xFFACA9DF)
    val text = Color(0xFFB1B0C1)
    val bg = Color(0xFF17171C)
    val panel = Color(0xFF26252A)
    val home = Brush.verticalGradient(listOf(Color(0xFF232330), Color(0xFF111116)))

    /** The same on the PC: `IncognitoMask`. */
    val Mask: ImageVector by lazy {
        ImageVector.Builder("IncognitoMask", 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(
                "M20.57,10.95 L20.57,11.92 C20.57,16.66 17.23,19.55 13.33,21.03 C12.48,21.23 12.19,21.2 12,21.2 C11.81,21.2 11.52,21.23 10.67,21.03 C6.77,19.55 3.43,16.66 3.43,11.92 L3.43,6.19 C3.43,3.87 3.56,2.53 6.05,2.86 C7.45,3 10.71,3.69 12,3.69 C13.29,3.69 16.55,3 17.95,2.86 C20.44,2.53 20.57,3.87 20.57,6.19 L20.57,7.16 " +
                    "M6.77,9.06 C7.4,7.79 9.95,7.79 10.58,9.06 M13.42,9.06 C14.05,7.79 16.6,7.79 17.23,9.06 " +
                    "M8.66,13.82 C10.22,15.09 13.78,15.09 15.34,13.82",
            ),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.43f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
}

/** The white mask in a circle of [size]. It narrows to the bottom and seems raised when exactly in the middle, so it is a little lower. */
@Composable
private fun MaskInCircle(size: Dp) = Icon(IncognitoLook.Mask, null, Modifier.offset(y = size * 0.035f).size(size * 0.72f), tint = Lk.white)

/** In place of the picture of a profile. */
@Composable
internal fun MaskBadge(size: Dp, modifier: Modifier = Modifier, color: Color = IncognitoLook.color) {
    Box(modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) { MaskInCircle(size) }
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
        Box(Modifier.pressScale(touch).size(38.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) { MaskInCircle(38.dp) }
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
            Text(L.t("incognito.home_text"), Modifier.widthIn(max = 420.dp), style = Lk.sansStyle(15.sp, color = IncognitoLook.text).copy(lineHeight = 21.sp), textAlign = align)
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
        MaskBadge(28.dp, color = IncognitoLook.cardMask)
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

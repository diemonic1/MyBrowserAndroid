package com.lokal.browser.ui

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData

internal val FieldIcon = Color(0xFF6A6A6A)
internal val FieldHint = Color(0xFFB4B4B4)
internal val FieldText = Color(0xFF202020)

/**
 * The panel of the main screen and of a page (docs/PLAN.md, 1.3 and 1.4): the search field and four buttons.
 * [address] — what the field shows; null — the hint.
 */
@Composable
fun BottomPanel(address: String?, leftIcon: ImageVector, leftLabel: String, onLeft: () -> Unit, onField: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().blockTouches().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(Color.White).clickable(onClick = onField).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(leftIcon, onLeft, Modifier.label(leftLabel), tint = FieldIcon)
            Text(
                address ?: "Найти или открыть",
                Modifier.weight(1f),
                style = Lk.sansStyle(16.sp, color = if (address == null) FieldHint else FieldText),
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconBtn(Lucide.Mic, ::notReady, Modifier.label("Голосовой ввод"), tint = FieldIcon)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.User, ::notReady, Modifier.label("Профиль"), tint = Lk.white, size = 25.dp)
            IconBtn(Lucide.SquarePlus, { Ui.open(Screen.Home) }, Modifier.label("Новая вкладка"), tint = Lk.white, size = 25.dp)
            TabCount(AppData.tabs.items.size)
            IconBtn(Lucide.Menu, ::openMainMenu, Modifier.label("Меню"), tint = Lk.white, size = 25.dp)
        }
    }
}

@Composable
private fun TabCount(count: Int) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable { Ui.open(Screen.Tabs) }.label("Вкладки: $count"),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(22.dp).border(2.dp, Lk.white, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
            // The new number comes from the side it grows to.
            AnimatedContent(
                count,
                transitionSpec = {
                    val from = if (targetState > initialState) 1 else -1
                    (fadeIn(Motion.show()) + slideInVertically(Motion.show()) { it * from }) togetherWith
                        (fadeOut(Motion.hide()) + slideOutVertically(Motion.hide()) { -it * from }) using SizeTransform(clip = false)
                }, label = "count",
            ) { n -> Text(if (n > 99) "∞" else "$n", style = Lk.sansStyle(if (n > 9) 10.sp else 12.sp, FontWeight.Bold, Lk.white)) }
        }
    }
}

internal fun Modifier.label(text: String) = semantics { contentDescription = text }

/** The menu "☰": the rest of its items comes with their stages. */
private fun openMainMenu() {
    Ui.menu = MenuSpec("Меню", null, listOf(
        MenuAction(Lucide.Download, "Загрузки") { Ui.open(Screen.Downloads) },
        MenuAction(Lucide.Settings, "Настройки") { Ui.open(Screen.Settings) },
    ))
}

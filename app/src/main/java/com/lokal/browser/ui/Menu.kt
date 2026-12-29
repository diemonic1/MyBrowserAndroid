package com.lokal.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/** One line of a menu; [divider] draws the line above it, [count] is a number in a circle after the label. */
class MenuAction(val icon: ImageVector, val label: String, val divider: Boolean = false, val count: Int? = null, val tint: @Composable () -> Color = { Lk.text }, val onClick: () -> Unit)

/** A bottom menu: what it's for, then its actions; [extra] — a line of another kind under them, [top] — rows of another kind above
 * them (what is chosen there goes through its argument), [below] — the same after them, [onClosed] — nothing was chosen. */
class MenuSpec(val title: String, val subtitle: String?, val actions: List<MenuAction>, val onClosed: () -> Unit = {}, val extra: (@Composable () -> Unit)? = null, val top: (@Composable ((() -> Unit) -> Unit) -> Unit)? = null, val below: (@Composable () -> Unit)? = null) {
    internal var chosen = false
}

/** The menu as a bottom sheet (VideoPlayer_Android ui/Menu.kt); shown while [Ui.menu] is set. */
@Composable
fun ContextSheet(menu: MenuSpec, sheet: Modifier = Modifier) {
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(3f)
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = null, indication = null) { Ui.menu = null },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            sheet
                .fillMaxWidth()
                .statusBarsPadding()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Lk.card)
                .blockTouches()
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(Lk.border2))
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text(menu.title, style = Lk.sansStyle(16.sp, FontWeight.SemiBold, Lk.white), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (menu.subtitle != null) {
                    Text(menu.subtitle, style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // On a turned phone all of it doesn't fit.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                fun choose(action: () -> Unit) {
                    if (Ui.menu !== menu) return
                    menu.chosen = true
                    Ui.menu = null
                    action()
                }
                menu.top?.invoke(::choose)
                for (a in menu.actions) {
                    if (a.divider) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(1.dp).background(Color.White.copy(alpha = 0.15f)))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = Ui.menu === menu) { choose(a.onClick) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(a.icon, null, Modifier.size(20.dp), tint = a.tint())
                        Spacer(Modifier.width(16.dp))
                        Text(a.label, Modifier.weight(1f, fill = false), style = Lk.sansStyle(16.sp))
                        if (a.count != null) CountCircle(a.count, Modifier.padding(start = 10.dp))
                    }
                }
                menu.below?.invoke()
            }
            menu.extra?.invoke()
        }
    }
}

/** Grows into a capsule for a long number. */
@Composable
private fun CountCircle(count: Int, modifier: Modifier = Modifier) {
    val size = 24.dp.forText()
    Box(modifier.height(size).widthIn(min = size).border(1.dp, Lk.white, CircleShape).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(count.toString(), style = Lk.sansStyle(12.sp, FontWeight.Medium, Lk.white), maxLines = 1)
    }
}

package com.lokal.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.web.shortAddress

/** Open tabs. The grid of cards, search and closing by a swipe are stage 4. */
@Composable
fun TabsScreen() {
    val tabs = AppData.tabs.items
    Box(Modifier.fillMaxSize().background(Color.Black).blockTouches().systemBarsPadding()) {
        if (tabs.isEmpty()) {
            Column(Modifier.align(Alignment.Center).appear().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Нет открытых вкладок", style = Lk.sansStyle(22.sp, FontWeight.Medium, Lk.white))
                Spacer(Modifier.height(10.dp))
                Text("Здесь будут открытые вами сайты", style = Lk.sansStyle(15.sp, color = Lk.muted), textAlign = TextAlign.Center)
                Spacer(Modifier.height(28.dp))
                PillButton("Новая вкладка") { Ui.open(Screen.Home) }
            }
        } else {
            LazyColumn(
                Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = 84.dp),
                reverseLayout = true, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // The newest is at the bottom.
                items(tabs.asReversed(), key = { it.id }) { tab ->
                    Row(
                        Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide()).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Lk.card).border(1.dp, if (tab.id == AppData.tabs.activeId) Lk.accent else Lk.border, RoundedCornerShape(14.dp))
                            .clickable { showTab(tab.id) }.padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tab.title.ifEmpty { shortAddress(tab.url) }, style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(shortAddress(tab.url), style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1)
                        }
                        IconBtn(Lucide.X, { closeTab(tab.id) })
                    }
                }
            }
        }
        IconBtn(
            Lucide.SquarePlus, { Ui.open(Screen.Home) },
            Modifier.align(Alignment.BottomEnd).padding(14.dp).clip(CircleShape).background(Color(0xFFEAEAEA)), tint = Color.Black,
        )
    }
}

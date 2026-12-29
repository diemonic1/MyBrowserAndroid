package com.lokal.browser.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.sync.DeviceTabs
import com.lokal.browser.sync.JournalEntry
import com.lokal.browser.sync.SharedTab
import com.lokal.browser.sync.SyncKind
import com.lokal.browser.sync.SyncReport

private val SITES = listOf("Почта", "Очень длинное название сайта", "Карты", "Новости", "Видео", "Погода", "Музыка", "Книги", "Работа", "Магазин")
private val COLOURS = listOf(0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF29A9EB, 0xFF111111, 0xFF7D3CFF)

/** For TestViewsActivity. */
@Composable
fun TestViews(view: String) {
    when (view) {
        "home" -> Box(Modifier.fillMaxSize().background(Lk.bg)) {
            val glass = rememberGlass()
            val scroll = rememberScrollState()
            Box(Modifier.fillMaxSize().then(glass.behind())) {
                Backgrounds.current?.let { Image(it.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Column(Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().padding(top = 60.dp)) {
                    for (i in 0 until 24 step 2) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), Arrangement.SpaceEvenly) {
                        for (n in i..i + 1) {
                            val c = COLOURS[n % COLOURS.size]
                            val calm = Color(IconColors.calm(IntArray(9) { c.toInt() }))
                            Capsule(SITES[n % SITES.size], null, Modifier.width(165.dp).height(58.dp), IconColors.Look(calm, IconColors.None.circle)) { Box(Modifier.size(it).clip(CircleShape).background(Color(c))) }
                        }
                    }
                }
            }
            Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).then(glass.pane({ 0.2f + 0.35f * (Backgrounds.current?.bottomLight ?: 0f) }) { scroll.value }))
        }
        "weather" -> Row(Modifier.fillMaxSize()) {
            for ((back, ink) in listOf(Color(0xFFF2F2F2) to Color(0xFF1C1E21), Color(0xFF3A4A44) to Color.White, Color.Black to Color.White)) Column(Modifier.weight(1f).background(back).statusBarsPadding()) {
                val all = com.lokal.browser.web.Sky.entries.map { it to true } + listOf(com.lokal.browser.web.Sky.Clear to false, com.lokal.browser.web.Sky.PartlyCloudy to false)
                for ((sky, day) in all) Row(Modifier.padding(9.dp), Arrangement.spacedBy(12.dp)) { for (colored in listOf(true, false)) WeatherIcon(sky, day, colored, ink, 46.dp) }
            }
        }
        "shot" -> PageShotView(remember {
            val bands = List(6) { n -> android.graphics.Bitmap.createBitmap(1080, 1024, android.graphics.Bitmap.Config.ARGB_8888).also { it.eraseColor(COLOURS[n % COLOURS.size].toInt()) } }
            com.lokal.browser.web.PageShot(bands, 1080, 1024 * bands.size, cut = true)
        }) { }
        "colors" -> Column(Modifier.fillMaxSize().background(Lk.bg).statusBarsPadding()) {
            val given = ProfileColor.PALETTE.take(6) + listOf("#FFFFFF", "#FFFF00", "#C0C0C0", "#A93DE8", "#000000", null)
            var all by remember { mutableStateOf(given.mapIndexed { i, c -> ProfileInfo("view-$i", SITES[i % SITES.size], color = c) }) }
            var asked by remember { mutableStateOf<ProfileInfo?>(null) }
            for (p in all) ProfileRow(p, onOpen = {}, onMore = { all = all.map { if (it.id == p.id) it.copy(color = null) else it } }, onColor = { asked = p })
            asked?.let { p -> ColorDialog(p, { asked = null }) { c -> asked = null; all = all.map { if (it.id == p.id) it.copy(color = c) else it } } }
        }
        "address" -> AddressEditor("https://site.example/page?a=1", active = true)
        "stats" -> Column(Modifier.fillMaxSize().background(Lk.card).statusBarsPadding()) {
            fun of(vararg counts: Pair<String, Long>) = com.lokal.browser.sync.RequestCounts("2026-12", counts.toMap())
            SyncStatistics(
                listOf(
                    com.lokal.browser.sync.DeviceRequests("Телефон", of("GET" to 1840L, "PUT" to 212L, "DELETE" to 9L)),
                    com.lokal.browser.sync.DeviceRequests("ПК", of("GET" to 15320L, "PUT" to 604L, "PATCH" to 1L)),
                    com.lokal.browser.sync.DeviceRequests("Ноутбук", of()),
                ), openAtFirst = true,
            )
        }
        "journal" -> Column(Modifier.fillMaxSize().background(Lk.card).statusBarsPadding()) {
            val now = System.currentTimeMillis()
            SyncJournalList(
                listOf(
                    JournalEntry(now, SyncReport(mapOf(SyncKind.Bookmarks to 2, SyncKind.Settings to 1))),
                    JournalEntry(now - 300_000, SyncReport(got = mapOf("ПК" to mapOf(SyncKind.Tabs to 12, SyncKind.History to 40)), closed = 1)),
                    JournalEntry(now - 900_000, SyncReport(error = "Нет связи с хранилищем.")),
                ), openAtFirst = true,
            )
        }
        else -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            val devices = listOf("pc" to DeviceTabs("ПК", "", List(7) { SharedTab("t$it", "https://site$it.example", "") }), "work" to DeviceTabs("Рабочий компьютер с очень длинным названием", "", List(128) { SharedTab("t$it", "https://site$it.example", "") })).toMap()
            var tabs by remember { mutableStateOf(SITES.mapIndexed { i, n -> SharedTab(if (i == 8) null else "t$i", "https://site$i.example/page", n) }) }
            OtherCards(tabs.asReversed(), 76.dp, onOpen = {}, onClose = { tabs = tabs - it })
            Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp)) { DeviceCapsule("ПК") { openDeviceMenu(devices, "pc") {} } }
            Ui.menu?.let { ContextSheet(it, Modifier.align(Alignment.BottomCenter)) }
        }
    }
}

package com.lokal.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.l10n.L
import com.lokal.browser.sync.DeviceTabs
import com.lokal.browser.sync.SharedTab
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.Snapshots
import com.lokal.browser.web.shortAddress

// Tabs of other devices on the tabs screen (SYNC.md, 5.4).

/** Devices to choose from besides this one; none, while the sync is off. */
internal fun otherDevices(): Map<String, DeviceTabs> = if (SyncHub.isEnabled) AppData.otherTabs.shown() else emptyMap()

internal fun ownDeviceName(): String = SyncHub.settings?.deviceName?.ifBlank { null } ?: L.t("common.this_phone")

/** Whose tabs are shown. */
@Composable
internal fun DeviceCapsule(name: String, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(touch, 0.96f).clip(CircleShape).background(TabsRound).clickable(touch, null, onClick = onClick).height(44.dp.forText()).padding(start = 18.dp, end = 12.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        AnimatedContent(name, transitionSpec = { fadeIn(Motion.show()) togetherWith fadeOut(Motion.hide()) }, label = "device") {
            Text(it, Modifier.widthIn(max = 220.dp), style = Lk.sansStyle(16.sp, FontWeight.Medium, Lk.white), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Lucide.ChevronDown, null, Modifier.size(20.dp), tint = Lk.muted)
    }
}

/** [chosen] and the argument of [onChoose] — null is this phone. */
internal fun openDeviceMenu(devices: Map<String, DeviceTabs>, chosen: String?, onChoose: (String?) -> Unit) {
    Ui.menu = MenuSpec(L.t("tabs.device_menu"), null, buildList {
        add(MenuAction(if (chosen == null) Lucide.Check else Lucide.Smartphone, ownDeviceName()) { onChoose(null) })
        for ((id, d) in devices) add(MenuAction(if (chosen == id) Lucide.Check else Lucide.Monitor, "${d.name} — ${d.tabs.size}") { onChoose(id) })
    })
}

/** There is no picture of the page: only what the device tells and the icon, if this phone has it. */
@Composable
internal fun OtherCard(tab: SharedTab, onOpen: () -> Unit, onClose: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    LaunchedEffect(tab.url) { BookmarkIcons.request(tab.url, fetch = false) }
    val name = tab.title.ifEmpty { shortAddress(tab.url) }
    Column(Modifier.clickable(touch, null, onClick = onOpen)) {
        Box(Modifier.pressScale(touch, 0.96f).padding(7.5.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1 / Snapshots.RATIO).clip(RoundedCornerShape(17.dp)).background(Lk.card).border(1.dp, Lk.border2, RoundedCornerShape(17.dp))) {
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 40.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    SiteIcon(tab.url, name, 48.dp)
                    Text(shortAddress(tab.url), style = Lk.sansStyle(13.sp, color = Lk.muted), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                // An old version there doesn't tell which tab it is.
                if (tab.id != null) CardCross(onClose, Modifier.align(Alignment.TopEnd))
            }
        }
        CardName(tab.url, name)
    }
}

@Composable
internal fun CardCross(onClose: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(modifier.size(48.dp).clickable(remember { MutableInteractionSource() }, null, enabled, onClick = onClose).label(L.t("tabs.close_tab")), contentAlignment = Alignment.Center) {
        Box(Modifier.size(28.dp).background(Color(0xD9A6A6A6), CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.X, null, Modifier.size(18.dp), tint = Lk.white) }
    }
}

@Composable
internal fun CardName(url: String, name: String, icon: ImageBitmap? = BookmarkIcons.of(url)) {
    Row(Modifier.fillMaxWidth().height(44.dp.forText()).padding(start = 6.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SiteIcon(url, name, 22.dp, icon)
        Text(name, Modifier.padding(start = 10.dp), style = Lk.sansStyle(13.sp).copy(lineHeight = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

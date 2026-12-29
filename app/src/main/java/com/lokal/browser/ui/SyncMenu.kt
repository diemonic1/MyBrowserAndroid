package com.lokal.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.l10n.L
import com.lokal.browser.sync.DeviceRequests
import com.lokal.browser.sync.JournalEntry
import com.lokal.browser.sync.OtherDevice
import com.lokal.browser.sync.RequestStats
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.sync.SyncPhase
import com.lokal.browser.sync.SyncQuestion
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The state of the sync: its colour, the menu under the profiles, the journal (SYNC.md, 7). Settings of the sync — SyncScreen.

private val clock get() = L.time(seconds = true)
private val date get() = L.date("dates.numeric_and_time")
private val entryDate get() = L.date("dates.numeric_short_and_time")
private fun Instant.text(f: DateTimeFormatter) = atZone(ZoneId.systemDefault()).format(f)

private fun isWaitingForUser() = SyncHub.phase == SyncPhase.Synced && SyncHub.questions.isNotEmpty()

internal fun syncText() = if (isWaitingForUser()) L.t("sync.state.waits_for_answer") else when (SyncHub.phase) {
    SyncPhase.Off -> L.t("sync.state.off")
    SyncPhase.Edited -> L.t("sync.state.edited")
    SyncPhase.Working -> L.t("sync.state.working")
    SyncPhase.Synced -> L.t("sync.state.synced")
    SyncPhase.Error -> L.t("sync.state.error")
}

/** Green — everything but the history and tabs is in the cloud, white — not yet or a pass the user waits for, red — an error. */
internal fun syncColor(phase: SyncPhase): Color = when (phase) {
    SyncPhase.Off -> Lk.subtle
    SyncPhase.Synced -> Color(0xFF5BC46A)
    SyncPhase.Error -> Lk.red
    SyncPhase.Edited, SyncPhase.Working -> Lk.white
}

@Composable
internal fun syncTint(): Color = animateColorAsState(syncColor(SyncHub.phase), Motion.show(), label = "sync").value

/** From the list of profiles. The pass begins at once, so there is no button for it. */
fun openSyncMenu() {
    SyncHub.callOthers()
    Ui.menu = MenuSpec(L.t("sync.title"), null, listOf(MenuAction(Lucide.Settings, L.t("sync.settings_title"), divider = true) { Ui.open(Screen.Sync) }), top = {
        DisposableEffect(Unit) { onDispose { SyncHub.stopWatching() } }
        SyncState()
    })
}

/** What is going on, the devices and the journal: the same in the menu and in the settings, where the devices are [folded]. */
@Composable
internal fun SyncState(folded: (@Composable () -> Unit)? = null) {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(syncTint()))
        Text(syncText(), style = Lk.sansStyle(16.sp, FontWeight.Medium))
    }
    Column(Modifier.animateContentSize(Motion.move())) {
        SyncHub.error?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp).appear(1f), style = Lk.sansStyle(14.sp, color = Lk.red)) }
        SyncHub.lastAt?.let { Note(L.t("sync.last_check", "time" to (Instant.ofEpochMilli(it).text(clock)))) }
        for (q in SyncHub.questions) key(q.key) {
            Note(when (q) {
                is SyncQuestion.MassDelete -> L.t("sync.waiting.mass_delete", "name" to q.profile.name)
                is SyncQuestion.DeletedElsewhere -> L.t("sync.waiting.deleted_elsewhere", "name" to q.profile.name)
                is SyncQuestion.LostPassword -> L.t("sync.waiting.password_only_here", "name" to q.profile.name)
            } + " " + L.t("sync.waiting.not_synced"))
            SyncButtons { PillButton(L.t("sync.answer"), filled = true) { SyncHub.askNow(q) } }
        }
        for ((id, why) in SyncHub.skipped) if (SyncHub.questions.none { it.profile.id == id }) key(id) {
            Note(why)
            AppData.profiles.of(id)?.takeIf { !it.hasPassword }?.let { p -> SyncButtons { PillButton(L.t("profiles.set_password")) { askNewPassword(p) } } }
        }
        if (folded == null) {
            SyncHub.settings?.let { SyncDevice(it.deviceName, L.t("common.this_phone")) }
            for (d in SyncHub.devices) SyncDevice(d.name, sentText(d))
        }
    }
    folded?.invoke()
    SyncJournalList(SyncHub.journal)
    SyncStatistics(SyncHub.requests)
}

/** When the device last sent something. */
internal fun sentText(d: OtherDevice): String =
    runCatching { Instant.parse(d.utc).text(date) }.getOrNull()?.let { L.t("sync.device_sent", "date" to it) } ?: L.t("sync.device_sent_long_ago")

@Composable
internal fun Note(text: String) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))

@Composable
internal fun SyncDevice(title: String, text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (action == null) 20.dp else 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Lk.sansStyle(15.sp))
            Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted))
        }
        action?.invoke()
    }
}

@Composable
internal fun SyncButtons(content: @Composable () -> Unit) = FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { content() }

/** Folded until it is asked for. */
@Composable
internal fun Folded(title: String, openAtFirst: Boolean = false, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(openAtFirst) }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.show(), label = "turn")
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = Lk.sansStyle(15.sp))
        Icon(Lucide.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn }, tint = Lk.muted)
    }
    AnimatedVisibility(open, enter = expandVertically(Motion.move()) + fadeIn(Motion.show()), exit = shrinkVertically(Motion.show()) + fadeOut(Motion.hide())) {
        Column(Modifier.padding(bottom = 6.dp)) { content() }
    }
}

@Composable
internal fun SyncJournalList(entries: List<JournalEntry>, openAtFirst: Boolean = false) = Folded(L.t("sync.journal.title"), openAtFirst) {
    if (entries.isEmpty()) Note(L.t("sync.journal.empty"))
    for (e in entries) Column(Modifier.padding(horizontal = 20.dp, vertical = 5.dp)) {
        Text(Instant.ofEpochMilli(e.at).text(entryDate), style = Lk.sansStyle(12.sp, color = Lk.muted))
        for (line in e.report.lines()) Text(line, style = Lk.sansStyle(14.sp))
    }
}

/** Requests to the storage since the first day of the month: of all devices together, then of each. */
@Composable
internal fun SyncStatistics(devices: List<DeviceRequests>, openAtFirst: Boolean = false) = Folded(L.t("sync.statistics.title"), openAtFirst) {
    Note(L.t("sync.statistics.hint"))
    for ((kind, n) in RequestStats.byKind(devices.map { it.requests })) CountRow(kind, n)
    CountRow(L.t("sync.statistics.total"), devices.sumOf { it.requests.total }, strong = true)
    Spacer(Modifier.height(10.dp))
    for (d in devices) {
        CountRow(d.name, d.requests.total)
        val kinds = RequestStats.byKind(listOf(d.requests)).filter { it.second > 0 }
        Text(
            if (kinds.isEmpty()) L.t("sync.statistics.none") else kinds.joinToString(", ") { (kind, n) -> "$kind — ${numbers.format(n)}" },
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 5.dp), style = Lk.sansStyle(13.sp, color = Lk.muted),
        )
    }
    Note(L.t("sync.statistics.others_hint"))
}

private val numbers: NumberFormat get() = NumberFormat.getIntegerInstance(L.locale)

@Composable
private fun CountRow(title: String, n: Long, strong: Boolean = false) {
    val style = Lk.sansStyle(15.sp, if (strong) FontWeight.SemiBold else FontWeight.Normal)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)) {
        Text(title, Modifier.weight(1f), style = style)
        Text(numbers.format(n), style = style)
    }
}

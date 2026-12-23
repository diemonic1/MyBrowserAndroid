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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.lokal.browser.sync.JournalEntry
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.sync.SyncPhase
import com.lokal.browser.sync.SyncQuestion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The state of the sync: its colour, the menu under the profiles, the journal (SYNC.md, 7). Settings of the sync — SyncScreen.

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")
private val date = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
private val entryDate = DateTimeFormatter.ofPattern("dd.MM, HH:mm")
private fun Instant.text(f: DateTimeFormatter) = atZone(ZoneId.systemDefault()).format(f)

private fun isWaitingForUser() = SyncHub.phase == SyncPhase.Synced && SyncHub.questions.isNotEmpty()

internal fun syncText() = if (isWaitingForUser()) "Нужен ваш ответ" else when (SyncHub.phase) {
    SyncPhase.Off -> "Выключена"
    SyncPhase.Edited -> "Есть неотправленные правки"
    SyncPhase.Working -> "Идёт синхронизация…"
    SyncPhase.Synced -> "Всё синхронизировано"
    SyncPhase.Error -> "Не получилось"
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
    SyncHub.syncNow()
    Ui.menu = MenuSpec("Синхронизация", null, listOf(MenuAction(Lucide.Settings, "Настройки синхронизации", divider = true) { Ui.open(Screen.Sync) }), top = { SyncState() })
}

/** What is going on, the devices and the journal: the same in the menu and in the settings. */
@Composable
internal fun SyncState() {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(syncTint()))
        Text(syncText(), style = Lk.sansStyle(16.sp, FontWeight.Medium))
    }
    Column(Modifier.animateContentSize(Motion.move())) {
        SyncHub.error?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp).appear(1f), style = Lk.sansStyle(14.sp, color = Lk.red)) }
        SyncHub.lastAt?.let { Note("Последняя проверка: ${Instant.ofEpochMilli(it).text(clock)}") }
        for (q in SyncHub.questions) key(q.key) {
            Note(if (q is SyncQuestion.MassDelete) "В профиле «${q.profile.name}» пропало много закладок. Он не синхронизируется, пока вы не ответите." else "Профиль «${q.profile.name}» удалён на другом устройстве. Он не синхронизируется, пока вы не ответите.")
            SyncButtons { PillButton("Ответить", filled = true) { SyncHub.askNow(q) } }
        }
        for ((id, why) in SyncHub.skipped) if (SyncHub.questions.none { it.profile.id == id }) key(id) {
            Note(why)
            AppData.profiles.of(id)?.takeIf { !it.hasPassword }?.let { p -> SyncButtons { PillButton("Задать пароль") { askNewPassword(p) } } }
        }
        SyncHub.settings?.let { SyncDevice(it.deviceName, "Этот телефон") }
        for (d in SyncHub.devices) SyncDevice(d.name, "Отправляло данные " + (runCatching { Instant.parse(d.utc).text(date) }.getOrNull() ?: "давно"))
    }
    SyncJournalList(SyncHub.journal)
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))

@Composable
internal fun SyncDevice(title: String, text: String) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(title, style = Lk.sansStyle(15.sp))
        Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted))
    }
}

@Composable
internal fun SyncButtons(content: @Composable () -> Unit) = FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { content() }

/** Folded until it is asked for. */
@Composable
internal fun SyncJournalList(entries: List<JournalEntry>, openAtFirst: Boolean = false) {
    var open by remember { mutableStateOf(openAtFirst) }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.show(), label = "turn")
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Журнал синхронизации", Modifier.weight(1f), style = Lk.sansStyle(15.sp))
        Icon(Lucide.ChevronDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn }, tint = Lk.muted)
    }
    AnimatedVisibility(open, enter = expandVertically(Motion.move()) + fadeIn(Motion.show()), exit = shrinkVertically(Motion.show()) + fadeOut(Motion.hide())) {
        Column(Modifier.padding(bottom = 6.dp)) {
            if (entries.isEmpty()) Note("Здесь появится, что и когда отправлено и получено")
            for (e in entries) Column(Modifier.padding(horizontal = 20.dp, vertical = 5.dp)) {
                Text(Instant.ofEpochMilli(e.at).text(entryDate), style = Lk.sansStyle(12.sp, color = Lk.muted))
                for (line in e.report.lines()) Text(line, style = Lk.sansStyle(14.sp))
            }
        }
    }
}

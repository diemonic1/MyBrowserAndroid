package com.lokal.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.l10n.L
import com.lokal.browser.updates.AppRelease
import com.lokal.browser.updates.Updates
import com.lokal.browser.updates.Updates.State
import java.time.Instant
import java.time.ZoneId

/** "A new version is out" and the answers to a check by hand (updates/Updates.kt). */
@Composable
fun UpdateDialog() {
    when (val state = Updates.state) {
        State.Idle -> Unit
        State.Checking -> Message(L.t("updates.check_title"), L.t("updates.checking"), L.t("common.cancel"))
        State.UpToDate -> Message(L.t("updates.up_to_date_title"), L.t("updates.up_to_date_text", "version" to Updates.version), L.t("common.ok"))
        State.CheckFailed -> Message(L.t("updates.check_failed_title"), L.t("updates.check_failed_text"), L.t("common.ok"))
        // The question about error reports is the first one a new user sees.
        is State.Available -> if (AppData.settings.errorReports != null) Offer(state.release, state.error)
        is State.Downloading -> ConfirmDialog(L.t("updates.downloading_title", "version" to state.release.version), onDismiss = {}) {
            Text(L.t("updates.downloading", "percent" to Updates.percent), style = Lk.sansStyle(14.sp))
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator({ Updates.percent / 100f }, Modifier.fillMaxWidth(), color = Lk.accent, trackColor = Lk.border)
            Spacer(Modifier.height(16.dp))
            PillButton(L.t("common.cancel")) { Updates.close() }
        }
    }
}

@Composable
private fun Message(title: String, text: String, button: String) = ConfirmDialog(title, onDismiss = Updates::close) {
    Text(text, style = Lk.sansStyle(14.sp))
    Spacer(Modifier.height(16.dp))
    PillButton(button, filled = true) { Updates.close() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Offer(release: AppRelease, error: String?) = ConfirmDialog(L.t("updates.available_title", "version" to release.version), onDismiss = Updates::close) {
    val now = Updates.version
    Text(
        if (release.publishedAt != null) L.t("updates.available_text", "current" to now, "date" to L.date("dates.day_other_year").format(Instant.ofEpochMilli(release.publishedAt).atZone(ZoneId.systemDefault()))) else L.t("updates.available_text_no_date", "current" to now),
        style = Lk.sansStyle(13.sp, color = Lk.muted),
    )
    if (release.notes.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 320.dp).clip(RoundedCornerShape(10.dp)).background(Lk.bg).verticalScroll(rememberScrollState()).padding(12.dp)) {
            Text(release.notes.lines().joinToString("\n") { if (it.startsWith("- ")) "•  " + it.drop(2) else it }, style = Lk.sansStyle(14.sp))
        }
    }
    Spacer(Modifier.height(12.dp))
    Text(error ?: L.t("updates.install_note"), style = Lk.sansStyle(13.sp, color = if (error != null) Lk.red else Lk.muted))
    Spacer(Modifier.height(16.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(L.t("updates.install"), filled = true) { Updates.install(release) }
        PillButton(L.t("updates.later")) { Updates.close() }
    }
}

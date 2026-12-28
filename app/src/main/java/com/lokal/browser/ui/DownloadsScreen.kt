package com.lokal.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.Download
import com.lokal.browser.data.Download.State
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.downloads.Downloads.OpenResult
import com.lokal.browser.downloads.progressText
import com.lokal.browser.downloads.sizeText
import com.lokal.browser.l10n.L
import com.lokal.browser.web.shortAddress

/** Downloaded files and those on their way (docs/PLAN.md, 1.7). */
@Composable
fun DownloadsScreen() {
    val own = Downloads.incognito
    val all = own + AppData.downloads
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label(L.t("common.back")))
            Text(L.t("downloads.title"), Modifier.weight(1f), style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
            AnimatedVisibility(all.any { !it.active }, enter = fadeIn(Motion.show()), exit = fadeOut(Motion.hide())) {
                IconBtn(Lucide.Trash2, Downloads::forgetAll, Modifier.label(L.t("downloads.clear_list")), size = 20.dp)
            }
        }
        Crossfade(all.isEmpty(), animationSpec = Motion.show(), label = "empty") { empty ->
            if (empty) Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(L.t("downloads.empty"), style = Lk.sansStyle(20.sp, FontWeight.Medium, Lk.white))
                Spacer(Modifier.height(10.dp))
                Text(L.t("downloads.empty_hint"), style = Lk.sansStyle(15.sp, color = Lk.muted), textAlign = TextAlign.Center)
            } else LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
                items(all, key = { it.id }) { Box(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) { DownloadRow(it, it in own) } }
            }
        }
    }
}

@Composable
private fun DownloadRow(d: Download, incognito: Boolean) {
    val progress = Downloads.progress[d.id]
    Row(
        Modifier.fillMaxWidth().clickable(enabled = d.state == State.Done) { openDownload(d) }.padding(start = 16.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)).background(Lk.card), contentAlignment = Alignment.Center) {
            Crossfade(if (d.active) Lucide.Download else if (d.state == State.Failed) Lucide.CircleAlert else Lucide.File, animationSpec = Motion.show(), label = "state") {
                Icon(it, null, Modifier.size(20.dp), tint = if (d.state == State.Failed) Lk.red else if (d.active) Lk.accent else Lk.muted)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            if (incognito) Row(Modifier.padding(bottom = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                Icon(Lucide.VenetianMask, null, Modifier.size(14.dp), tint = IncognitoLook.light)
                Text(L.t("incognito.title"), style = Lk.sansStyle(12.sp, color = IncognitoLook.light), maxLines = 1)
            }
            Text(d.name, style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val state = when (d.state) {
                State.Waiting -> L.t("downloads.waiting")
                State.Running -> progress?.let(::progressText) ?: L.t("downloads.connecting")
                State.Done -> listOfNotNull(d.size?.let(::sizeText), shortAddress(d.page).takeIf { it.isNotEmpty() }).joinToString(" · ")
                State.Failed -> d.error.orEmpty()
                State.Cancelled -> L.t("downloads.cancelled")
            }
            Text(state, style = Lk.sansStyle(13.sp, color = if (d.state == State.Failed) Lk.red else Lk.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
            AnimatedVisibility(d.active) {
                val part by animateFloatAsState(progress?.size?.takeIf { it > 0 }?.let { progress.got.toFloat() / it } ?: 0f, Motion.move(), label = "part")
                Box(Modifier.padding(top = 7.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Lk.border2)) {
                    Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).height(3.dp).background(Lk.accent))
                }
            }
        }
        if (d.canRetry) IconBtn(Lucide.RotateCcw, { Downloads.retry(d.id) }, Modifier.label(L.t("common.retry")), size = 20.dp)
        if (d.active) IconBtn(Lucide.X, { Downloads.cancel(d.id) }, Modifier.label(L.t("downloads.cancel")), size = 20.dp)
        else IconBtn(Lucide.X, { Downloads.forget(d.id) }, Modifier.label(L.t("downloads.remove_from_list")), tint = Lk.muted, size = 20.dp)
    }
}

private fun openDownload(d: Download) {
    when (Downloads.open(d)) {
        OpenResult.Opened -> Unit
        OpenResult.Gone -> toast(L.t("downloads.file_gone"))
        OpenResult.NoApp -> toast(L.t("downloads.no_app"))
        OpenResult.Program -> toast(L.t("downloads.install_from_files"))
    }
}

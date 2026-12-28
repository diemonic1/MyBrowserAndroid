package com.lokal.browser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.ext.Extensions
import com.lokal.browser.ext.WebStore
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.Incognito
import com.lokal.browser.sync.SyncHub

/** Extensions of this phone, on or off for the open profile, and those of other devices that can be installed (docs/agents/EXTENSIONS.md). */
@Composable
fun ExtensionsScreen() {
    LaunchedEffect(AppData.session) { Extensions.refresh() }
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label(L.t("common.back")))
            Text(L.t("extensions.title"), Modifier.weight(1f), style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
            if (Extensions.installed.isNotEmpty()) IconBtn(Lucide.RefreshCw, { Extensions.update(asked = true) }, Modifier.label(L.t("extensions.check_updates")), size = 20.dp)
            IconBtn(Lucide.Plus, { Ui.addingExtension = true }, Modifier.label(L.t("extensions.add")))
        }
        if (!Extensions.loaded) return@Column
        val mine = Extensions.installed
        val others = Extensions.offered
        if (mine.isEmpty() && others.isEmpty()) return@Column EmptyList(
            L.t("extensions.empty"), if (SyncHub.isEnabled) L.t("extensions.empty_hint") else L.t("extensions.empty_hint_no_sync"),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            items(mine, key = { it.id }) { e -> Box(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) { InstalledRow(e) } }
            if (mine.isNotEmpty()) item(key = "hint") { Column(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) { Hint(L.t("extensions.enabled_hint")); Hint(L.t("extensions.incognito.hint")) } }
            if (others.isNotEmpty()) item(key = "others") { SectionLabel(L.t("extensions.from_other_devices"), Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide()).padding(top = 8.dp)) }
            items(others, key = { it.id }) { e -> Box(Modifier.animateItem(Motion.show(), Motion.move(), Motion.hide())) { OfferedRow(e) } }
        }
    }
}

@Composable
private fun InstalledRow(e: Extensions.View) {
    val busy = Extensions.busy[e.id]
    Row(Modifier.fillMaxWidth().clickable { openExtensionMenu(e) }.heightIn(min = 64.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ExtensionIcon(e.icon)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.Center) {
            Text(e.name, style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(busy ?: L.t("extensions.version", "version" to e.version), Modifier.weight(1f, fill = false), style = Lk.sansStyle(13.sp, color = if (busy != null) Lk.accent else Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedVisibility(e.incognito, enter = fadeIn(Motion.show()) + scaleIn(Motion.show()), exit = fadeOut(Motion.hide())) {
                    Icon(Lucide.VenetianMask, L.t("extensions.incognito.allowed_label"), Modifier.padding(start = 8.dp).size(14.dp), tint = IncognitoLook.light)
                }
            }
        }
        LkSwitch(e.enabled, { Extensions.setEnabled(e.id, it) }, Modifier.label(if (e.enabled) L.t("extensions.disable_label", "name" to e.name) else L.t("extensions.enable_label", "name" to e.name)))
    }
}

@Composable
private fun OfferedRow(e: Extensions.Offered) {
    val busy = Extensions.busy[e.id]
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ExtensionIcon(e.icon)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.Center) {
            Text(e.name, style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(busy ?: if (e.possible) L.t("extensions.not_installed_here") else L.t("extensions.impossible_here"), style = Lk.sansStyle(13.sp, color = if (busy != null) Lk.accent else Lk.muted), maxLines = 1)
        }
        if (e.possible) PillButton(L.t("extensions.install"), enabled = busy == null) { Extensions.install(e.id) }
    }
}

@Composable
private fun ExtensionIcon(icon: android.graphics.Bitmap?) = Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
    if (icon != null) Image(remember(icon) { icon.asImageBitmap() }, null, Modifier.size(32.dp).clip(RoundedCornerShape(6.dp))) else Icon(Lucide.Puzzle, null, Modifier.size(26.dp), tint = Lk.muted)
}

private fun openExtensionMenu(e: Extensions.View) {
    Ui.menu = MenuSpec(e.name, e.description.ifEmpty { null }, buildList {
        if (e.enabled && e.hasWindow) add(MenuAction(Lucide.Puzzle, L.t("common.open")) { Extensions.press(e.id, Ui.incognito) })
        if (e.enabled && e.hasOptions) add(MenuAction(Lucide.Settings, L.t("extensions.menu_settings")) { Extensions.openOptions(e.id) })
        if (e.fromStore) add(MenuAction(Lucide.ExternalLink, L.t("extensions.store_page")) { openInNewTab(WebStore.pageOf(e.id)) })
        add(MenuAction(Lucide.Trash2, L.t("common.delete"), divider = size > 0) { Ui.deletingExtension = e })
    }, below = { IncognitoRow(e.id) })
}

/** The permission for incognito, and honestly what comes with it. The menu stays open: the user sees that it is on. */
@Composable
private fun IncognitoRow(id: String) {
    val e = Extensions.installed.firstOrNull { it.id == id } ?: return
    fun set(on: Boolean) = Extensions.setIncognito(id, on)
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(1.dp).background(Color.White.copy(alpha = 0.15f)))
    Row(
        Modifier.fillMaxWidth().toggleable(e.incognito, enabled = e.mayIncognito, role = Role.Switch, onValueChange = ::set).padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.VenetianMask, null, Modifier.size(20.dp), tint = if (e.mayIncognito) Lk.text else Lk.muted)
        Text(L.t("extensions.incognito.allow"), Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp), style = Lk.sansStyle(16.sp, color = if (e.mayIncognito) Lk.text else Lk.muted))
        if (e.mayIncognito) LkSwitch(e.incognito, ::set, Modifier.clearAndSetSemantics { })
    }
    val about = if (e.mayIncognito) L.t("extensions.incognito.about") else L.t("extensions.incognito.forbidden_by_author")
    Text(about, Modifier.padding(start = 56.dp, end = 20.dp, bottom = 8.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))
    // What the user has to know now that it is on.
    @Composable fun Now(shown: Boolean, text: String) = AnimatedVisibility(shown, enter = fadeIn(Motion.show()) + expandVertically(Motion.show()), exit = fadeOut(Motion.hide()) + shrinkVertically(Motion.hide())) {
        Text(text, Modifier.padding(start = 56.dp, end = 20.dp, bottom = 8.dp), style = Lk.sansStyle(13.sp, color = IncognitoLook.light))
    }
    Now(e.incognito && !e.enabled, L.t("extensions.incognito.off_now"))
    Now(e.incognito && e.enabled && Incognito.session != null, L.t("extensions.incognito.reload_pages"))
}

/** What has to be asked about extensions, on any screen. */
@Composable
fun ExtensionQuestions() {
    when (val q = Extensions.question) {
        null -> {}
        is Extensions.Question.Install -> ConfirmDialog(L.t("extensions.install_title", "name" to q.name), { q.answer(false) }) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(L.t("extensions.version", "version" to q.version), style = Lk.sansStyle(13.sp, color = Lk.muted))
                Spacer(Modifier.height(10.dp))
                Text(if (q.abilities.isEmpty()) L.t("extensions.no_abilities") else L.t("extensions.abilities"), style = Lk.sansStyle(15.sp))
                for (a in q.abilities) Text("• $a", Modifier.padding(top = 4.dp), style = Lk.sansStyle(15.sp))
                Spacer(Modifier.height(10.dp))
                Text(L.t("extensions.stays_disabled"), style = Lk.sansStyle(13.sp, color = Lk.muted))
            }
            DialogButtons { PillButton(L.t("common.cancel")) { q.answer(false) }; PillButton(L.t("extensions.install"), filled = true) { q.answer(true) } }
        }
        is Extensions.Question.WithoutData -> ConfirmDialog(L.t("extensions.without_settings_title", "name" to q.name), { Extensions.answerWithoutData(q, false) }) {
            Text(L.t("extensions.without_settings_text", "reason" to q.why), style = Lk.sansStyle(15.sp))
            DialogButtons { PillButton(L.t("common.cancel")) { Extensions.answerWithoutData(q, false) }; PillButton(L.t("extensions.enable"), filled = true) { Extensions.answerWithoutData(q, true) } }
        }
    }
    Ui.deletingExtension?.let { e ->
        fun close() { Ui.deletingExtension = null }
        ConfirmDialog(L.t("extensions.delete_title", "name" to e.name), ::close) {
            Text(L.t("extensions.delete_text") + if (SyncHub.isEnabled) " " + L.t("extensions.delete_everywhere_hint") else "", style = Lk.sansStyle(15.sp))
            DialogButtons {
                PillButton(L.t("common.cancel"), onClick = ::close)
                if (SyncHub.isEnabled) PillButton(L.t("extensions.delete_everywhere")) { close(); Extensions.uninstall(e.id, everywhere = true) }
                PillButton(if (SyncHub.isEnabled) L.t("extensions.delete_here") else L.t("common.delete"), filled = true) { close(); Extensions.uninstall(e.id, everywhere = !SyncHub.isEnabled) }
            }
        }
    }
    if (Ui.addingExtension) AddDialog { Ui.addingExtension = false }
}

@Composable
private fun AddDialog(close: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue()) }
    val id = WebStore.idIn(text.text)
    val focus = remember { FocusRequester() }
    fun add() {
        if (id == null) return
        close()
        if (Extensions.installed.any { it.id == id }) toast(L.t("extensions.already_installed")) else { toast(L.t("extensions.downloading")); Extensions.install(id) }
    }
    ConfirmDialog(L.t("extensions.add"), close) {
        Text(L.t("extensions.add_text"), style = Lk.sansStyle(15.sp))
        Spacer(Modifier.height(12.dp))
        LaunchedEffect(Unit) { focus.requestFocus() }
        LkTextField(text, { text = it }, Modifier.focusRequester(focus), "https://chromewebstore.google.com/detail/…", KeyboardType.Uri) { add() }
        DialogButtons {
            PillButton(L.t("extensions.open_store")) { close(); openInNewTab("https://chromewebstore.google.com/") }
            PillButton(L.t("common.cancel"), onClick = close)
            PillButton(L.t("common.add"), filled = true, enabled = id != null) { add() }
        }
    }
}

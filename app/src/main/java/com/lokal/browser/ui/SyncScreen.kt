package com.lokal.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.l10n.L
import com.lokal.browser.sync.OtherDevice
import com.lokal.browser.sync.SyncException
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.sync.SyncQuestion
import com.lokal.browser.sync.SyncSettings
import com.lokal.browser.sync.SyncTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.io.IOException

// Settings → "Sync" (docs/SPEC.md, 9; PC SettingsPage.Sync.cs). What it does — sync/SyncHub.

/** What is asked on the way to turning the sync on or off. */
private sealed interface Ask {
    class WorkFolder(val folder: String) : Ask
    data object Repeat : Ask
    class Consent(val text: String) : Ask
    data object Disconnect : Ask
    class Remove(val device: OtherDevice) : Ask
}

/** It outlives the screen: what has begun ends even if the user has gone back. */
private object SyncActions {
    private val scope = MainScope()
    var busy by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
        private set
    var ask by mutableStateOf<Ask?>(null)
    /** The id of the device being removed. */
    var removing by mutableStateOf<String?>(null)
    /** Typed and not sealed yet; never saved as they are. */
    var secret by mutableStateOf(TextFieldValue())
    var password by mutableStateOf(TextFieldValue())

    fun run(what: String, action: suspend () -> Unit) {
        if (busy != null) return
        busy = what
        result = null
        failed = false
        scope.launch {
            try {
                keep()
                action()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failed = true
                result = if (e is SyncException) e.message else L.t("sync.error.on_phone")
                if (e !is SyncException) ErrorReports.report(e, unhandled = false)
            } finally {
                busy = null
            }
        }
    }

    /** Leaving the screen. */
    fun save() {
        if (busy == null && SyncHub.settings != null) scope.launch {
            try { keep() } catch (e: IOException) { ErrorReports.report(e, unhandled = false); toast(L.t("sync.error.settings_not_saved")) }
        }
    }

    private suspend fun keep() {
        val (s, p) = secret.text.trim() to password.text
        if (s.isNotEmpty()) SyncHub.seal(s).let { sealed -> SyncHub.edit { it.copy(secret = sealed) } }
        if (p.isNotEmpty()) SyncHub.seal(p).let { sealed -> SyncHub.edit { it.copy(password = sealed) } }
        SyncHub.save()
        if (secret.text.trim() == s) secret = TextFieldValue()
        if (password.text == p) password = TextFieldValue()
    }

    fun connect(workFolderAgreed: Boolean = false, repeated: Boolean = false) = run(L.t("sync.busy.checking")) {
        val s = SyncHub.settings ?: return@run
        if (!s.isTestFolder && !workFolderAgreed) { ask = Ask.WorkFolder(s.folder.trim().trim('/')); return@run }
        val others = SyncHub.test()
        // The first device: there is nothing to check the password against, and a slip would close the copy in the cloud for good.
        if (others.isEmpty() && !repeated) { ask = Ask.Repeat; return@run }
        busy = L.t("sync.busy.measuring")
        ask = Ask.Consent(
            SyncTexts.connected(others) + "\n\n" + L.t("sync.consent.to_send", "size" to SyncHub.measure()) + "\n\n" +
                if (others.isEmpty()) L.t("sync.consent.first_device")
                else L.t("sync.consent.joins"),
        )
    }
}

@Composable
fun SyncScreen() {
    // As in the menu: opened — checked.
    LaunchedEffect(Unit) { SyncHub.load(); SyncHub.syncNow() }
    DisposableEffect(Unit) { onDispose { SyncActions.save(); SyncActions.result = null } }
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding().imePadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label(L.t("common.back")))
            Text(L.t("sync.title"), style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
        }
        SyncHub.loadError?.let { Hint(it) }
        val s = SyncHub.settings ?: return@Column
        AnimatedContent(s.enabled, transitionSpec = { fadeIn(Motion.show()) togetherWith fadeOut(Motion.hide()) }, label = "sync") { on ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                if (on) Connected(s) else Connecting(s)
                WhatIsSynced()
            }
        }
    }
    Questions()
}

// ───────────────────────────── connected ─────────────────────────────

@Composable
private fun Connected(s: SyncSettings) {
    SyncState(folded = { Devices(s) })

    SectionLabel(L.t("sync.setup.storage"), Modifier.padding(top = 12.dp))
    Connection(s)
    if (s.isTestFolder) Hint(L.t("sync.setup.connected_test_hint"))
    SyncButtons { PillButton(SyncActions.busy.takeIf { SyncActions.removing == null } ?: L.t("sync.disconnect.start"), enabled = SyncActions.busy == null) { SyncActions.ask = Ask.Disconnect } }
    Result()
}

@Composable
private fun Devices(s: SyncSettings) = Folded(L.t("sync.devices.title", "count" to SyncHub.devices.size + 1)) {
    SyncDevice(s.deviceName, L.t("common.this_phone"))
    for (d in SyncHub.devices.sortedByDescending { it.utc }) key(d.id) {
        SyncDevice(d.name, if (SyncActions.removing == d.id) L.t("sync.devices.removing") else sentText(d)) {
            IconBtn(Lucide.Trash2, { SyncActions.ask = Ask.Remove(d) }, Modifier.label(L.t("sync.devices.remove")), tint = Lk.muted, size = 20.dp, enabled = SyncActions.busy == null)
        }
    }
}

/** Where the phone is connected to and as whom; the secrets are not shown. */
@Composable
private fun Connection(s: SyncSettings) = Folded(L.t("sync.connection.title")) {
    val values = listOf(
        L.t("sync.setup.address") to s.endpoint, L.t("sync.setup.region") to s.region, "Tenant ID" to s.tenantId,
        L.t("sync.setup.bucket") to s.bucket, L.t("sync.setup.folder") to s.folder, "Key ID" to s.keyId,
    )
    for ((title, value) in values) value.trim().takeIf { it.isNotEmpty() }?.let { text ->
        SyncDevice(title, text) { IconBtn(Lucide.Copy, { copy(text, incognito = false) }, Modifier.label(L.t("sync.connection.copy", "name" to title)), tint = Lk.muted, size = 20.dp) }
    }
    Note(L.t("sync.connection.hint"))
}

// ───────────────────────────── connecting ─────────────────────────────

@Composable
private fun Connecting(s: SyncSettings) {
    val enabled = SyncActions.busy == null
    SectionLabel(L.t("sync.setup.storage"))
    Field(L.t("sync.setup.address"), L.t("sync.setup.address_hint"), s.endpoint, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(endpoint = v) } }
    Field(L.t("sync.setup.region"), L.t("sync.setup.region_hint"), s.region, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(region = v) } }
    Field("Tenant ID", L.t("sync.setup.tenant_hint"), s.tenantId, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(tenantId = v) } }
    Field(L.t("sync.setup.bucket"), L.t("sync.setup.bucket_hint"), s.bucket, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(bucket = v) } }
    Field(
        L.t("sync.setup.folder"), if (s.isTestFolder) L.t("sync.setup.folder_test_hint", "folder" to SyncSettings.WORK_FOLDER)
        else L.t("sync.setup.folder_hint", "folder" to SyncSettings.TEST_FOLDER),
        s.folder, enabled, KeyboardType.Uri,
    ) { v -> SyncHub.edit { it.copy(folder = v) } }
    Field("Key ID", L.t("sync.setup.key_id_hint"), s.keyId, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(keyId = v) } }
    Secret("Key Secret", L.t("sync.setup.key_secret_hint"), s.secret != null, SyncActions.secret, enabled) { SyncActions.secret = it }

    SectionLabel(L.t("common.this_phone"), Modifier.padding(top = 12.dp))
    Field(L.t("sync.setup.device_name"), L.t("sync.setup.device_name_hint"), s.deviceName, enabled) { v -> SyncHub.edit { it.copy(deviceName = v) } }
    Secret(
        L.t("sync.setup.password"), L.t("sync.setup.password_hint"),
        s.password != null, SyncActions.password, enabled, last = true,
    ) { SyncActions.password = it }

    Column(Modifier.padding(top = 8.dp).animateContentSize(Motion.move())) {
        val focus = LocalFocusManager.current
        SyncButtons {
            PillButton(L.t("sync.setup.enable_start"), filled = true, enabled = enabled) { focus.clearFocus(); SyncActions.connect() }
            PillButton(L.t("sync.setup.check"), enabled = enabled) { focus.clearFocus(); SyncActions.run(L.t("sync.busy.checking")) { SyncActions.result = SyncTexts.connected(SyncHub.test()) } }
            PillButton(L.t("sync.setup.measure"), enabled = enabled) { focus.clearFocus(); SyncActions.run(L.t("sync.busy.measuring")) { SyncActions.result = SyncHub.measure() } }
        }
        SyncActions.busy?.let { Hint(it) }
        Result()
        Hint(L.t("sync.setup.check_hint"))
    }
}

@Composable
private fun Result() {
    SyncActions.result?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp).appear(1f), style = Lk.sansStyle(14.sp, color = if (SyncActions.failed) Lk.red else Lk.text)) }
}

@Composable
private fun Field(title: String, hint: String, value: String, enabled: Boolean, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    FieldBox(title, hint) { LkTextField(field, { if (enabled) { field = it; onChange(it.text) } }, Modifier.label(title), type = type, action = ImeAction.Next) }
}

@Composable
private fun Secret(title: String, hint: String, saved: Boolean, value: TextFieldValue, enabled: Boolean, last: Boolean = false, onChange: (TextFieldValue) -> Unit) {
    FieldBox(title, hint) {
        LkTextField(value, { if (enabled) onChange(it) }, Modifier.label(title), if (saved) L.t("sync.setup.secret_saved") else "", KeyboardType.Password, if (last) ImeAction.Done else ImeAction.Next)
    }
}

@Composable
private fun FieldBox(title: String, hint: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), Arrangement.spacedBy(5.dp)) {
        Text(title, style = Lk.sansStyle(14.sp, FontWeight.Medium))
        content()
        Text(hint, style = Lk.sansStyle(12.sp, color = Lk.muted))
    }
}

@Composable
private fun WhatIsSynced() {
    SectionLabel(L.t("sync.about.title"), Modifier.padding(top = 16.dp))
    Hint(L.t("sync.about.what"))
    Hint(L.t("sync.about.not_synced"))
    Hint(L.t("sync.about.password"))
    Hint(L.t("sync.about.when"))
}

// ───────────────────────────── windows ─────────────────────────────

@Composable
private fun Questions() {
    fun close() { SyncActions.ask = null }
    when (val q = SyncActions.ask) {
        null -> Unit
        is Ask.WorkFolder -> ConfirmDialog(L.t("sync.work_folder.title"), ::close) {
            val folder = q.folder.ifEmpty { L.t("sync.work_folder.unnamed") }
            Paragraph(
                L.t("sync.work_folder.text", "folder" to folder, "test_folder" to SyncSettings.TEST_FOLDER),
            )
            DialogButtons(L.t("sync.work_folder.connect"), onCancel = ::close) { close(); SyncActions.connect(workFolderAgreed = true) }
        }
        Ask.Repeat -> RepeatPassword(::close)
        is Ask.Consent -> ConfirmDialog(L.t("sync.enable.title"), ::close) {
            Paragraph(q.text)
            DialogButtons(L.t("sync.enable.button"), onCancel = ::close) { close(); SyncActions.run(L.t("sync.busy.enabling")) { SyncHub.enable() } }
        }
        is Ask.Remove -> ConfirmDialog(L.t("sync.devices.remove_title", "name" to q.device.name), ::close) {
            Paragraph(sentText(q.device) + ".\n\n" + L.t("sync.devices.remove_text"))
            DialogButtons(L.t("sync.devices.remove_confirm"), onCancel = ::close) { close(); remove(q.device) }
        }
        Ask.Disconnect -> ConfirmDialog(L.t("sync.disconnect.title"), ::close) {
            Paragraph(L.t("sync.disconnect.text"))
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                PillButton(L.t("sync.disconnect.button"), filled = true) { close(); disconnect(false) }
                PillButton(L.t("sync.disconnect.button_delete")) { close(); disconnect(true) }
                PillButton(L.t("common.cancel"), onClick = ::close)
            }
        }
    }
}

private fun remove(d: OtherDevice) = SyncActions.run(L.t("sync.devices.removing")) {
    SyncActions.removing = d.id
    try {
        SyncHub.removeDevice(d.id)
        toast(L.t("sync.devices.removed"))
    } catch (e: SyncException) {
        toast(L.t("sync.devices.not_removed_toast"))
        throw SyncException(L.t("sync.devices.not_removed", "name" to d.name, "error" to e.message))
    } finally {
        SyncActions.removing = null
    }
}

private fun disconnect(deleteCopy: Boolean) = SyncActions.run(L.t("sync.busy.disconnecting")) {
    try {
        SyncHub.disable(deleteCopy)
        toast(if (deleteCopy) L.t("sync.disconnect.done_deleted") else L.t("sync.disconnect.done"))
    } catch (e: SyncException) {
        toast(L.t("sync.disconnect.not_deleted_toast"))
        throw SyncException(L.t("sync.disconnect.not_deleted", "error" to e.message))
    }
}

@Composable
private fun RepeatPassword(close: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue()) }
    var wrong by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val scope = rememberCoroutineScope()
    fun check() {
        scope.launch { if (SyncHub.isPassword(text.text)) { close(); SyncActions.connect(workFolderAgreed = true, repeated = true) } else wrong = true }
    }
    ConfirmDialog(L.t("sync.repeat_password.title"), close) {
        Paragraph(L.t("sync.repeat_password.text"))
        LkTextField(text, { text = it; wrong = false }, Modifier.padding(top = 12.dp).focusRequester(focus), L.t("common.password"), KeyboardType.Password) { check() }
        if (wrong) Text(L.t("sync.repeat_password.wrong"), Modifier.padding(top = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))
        DialogButtons(L.t("common.next"), enabled = text.text.isNotEmpty(), onCancel = close) { check() }
    }
}

@Composable
private fun Paragraph(text: String) = Text(text, style = Lk.sansStyle(14.sp))

/** What the sync asks by itself, over any screen. */
@Composable
fun SyncQuestions() {
    val q = SyncHub.questions.firstOrNull { it.key !in SyncHub.putOff } ?: return
    val name = q.profile.name
    val (title, text) = when (q) {
        is SyncQuestion.MassDelete -> L.t("sync.question.mass_delete_title") to
            L.t("sync.question.mass_delete_text", "name" to name, "count" to q.count)
        is SyncQuestion.DeletedElsewhere -> L.t("sync.question.deleted_elsewhere_title", "name" to name) to
            L.t("sync.question.deleted_elsewhere_text")
        is SyncQuestion.LostPassword -> L.t("sync.question.password_only_here_title", "name" to name) to
            L.t("sync.question.password_only_here_text")
    }
    ConfirmDialog(title, onDismiss = { SyncHub.putOff(q) }) {
        Paragraph(text)
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(10.dp, Alignment.End)) {
            if (q is SyncQuestion.LostPassword) PillButton(L.t("common.not_now")) { SyncHub.putOff(q) }
            else PillButton(if (q is SyncQuestion.MassDelete) L.t("sync.question.delete_everywhere") else L.t("common.delete")) { SyncHub.answer(q, delete = true) }
            PillButton(when (q) {
                is SyncQuestion.MassDelete -> L.t("sync.question.restore_bookmarks")
                is SyncQuestion.DeletedElsewhere -> L.t("sync.question.keep_profile")
                is SyncQuestion.LostPassword -> L.t("sync.question.restore_password")
            }, filled = true) { SyncHub.answer(q, delete = false) }
        }
    }
}

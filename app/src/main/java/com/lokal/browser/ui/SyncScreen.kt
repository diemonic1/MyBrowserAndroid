package com.lokal.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorReports
import com.lokal.browser.sync.SyncException
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.sync.SyncPhase
import com.lokal.browser.sync.SyncQuestion
import com.lokal.browser.sync.SyncSettings
import com.lokal.browser.sync.SyncTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Settings → "Синхронизация" (docs/PLAN.md, 1.9; PC SettingsPage.Sync.cs). What it does — sync/SyncHub.

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")
private val date = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
private fun Instant.text(f: DateTimeFormatter) = atZone(ZoneId.systemDefault()).format(f)

private fun isWaitingForUser() = SyncHub.phase == SyncPhase.Synced && SyncHub.questions.isNotEmpty()

private fun statusText() = if (isWaitingForUser()) "Нужен ваш ответ" else when (SyncHub.phase) {
    SyncPhase.Off -> "Выключена"
    SyncPhase.Edited -> "Есть неотправленные правки"
    SyncPhase.Working -> "Идёт синхронизация…"
    SyncPhase.Synced -> "Всё синхронизировано"
    SyncPhase.Error -> "Не получилось"
}

/** Green — everything but the history and tabs is in the cloud, white — not yet or a pass the user waits for, red — an error (SYNC.md, 7). */
internal fun syncColor(phase: SyncPhase = SyncHub.phase): Color = when (phase) {
    SyncPhase.Off -> Lk.subtle
    SyncPhase.Synced -> Color(0xFF5BC46A)
    SyncPhase.Error -> Lk.red
    SyncPhase.Edited, SyncPhase.Working -> Lk.white
}

@Composable
private fun StatusDot() {
    val color by animateColorAsState(syncColor(), Motion.show(), label = "status")
    Box(Modifier.size(9.dp).clip(CircleShape).background(color))
}

/** The first section of the settings. */
@Composable
fun SyncRow() {
    SectionLabel("Синхронизация")
    Row(Modifier.fillMaxWidth().clickable { Ui.open(Screen.Sync) }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        StatusDot()
        Column(Modifier.weight(1f)) {
            Text(statusText(), style = Lk.sansStyle(15.sp))
            Text(
                SyncHub.error ?: "Закладки, история и профили на всех ваших устройствах",
                style = Lk.sansStyle(13.sp, color = Lk.muted),
            )
        }
        Icon(Lucide.ChevronRight, null, Modifier.size(20.dp), tint = Lk.muted)
    }
}

/** What is asked on the way to turning the sync on or off. */
private sealed interface Ask {
    class WorkFolder(val folder: String) : Ask
    data object Repeat : Ask
    class Consent(val text: String) : Ask
    data object Disconnect : Ask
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
                result = if (e is SyncException) e.message else "Не получилось: ошибка на телефоне. Проверьте, есть ли свободное место."
                if (e !is SyncException) ErrorReports.report(e, unhandled = false)
            } finally {
                busy = null
            }
        }
    }

    /** Leaving the screen. */
    fun save() {
        if (busy == null && SyncHub.settings != null) scope.launch {
            try { keep() } catch (e: IOException) { ErrorReports.report(e, unhandled = false); toast("Настройки синхронизации не записались") }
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

    fun connect(workFolderAgreed: Boolean = false, repeated: Boolean = false) = run("Проверяем связь…") {
        val s = SyncHub.settings ?: return@run
        if (!s.isTestFolder && !workFolderAgreed) { ask = Ask.WorkFolder(s.folder.trim().trim('/')); return@run }
        val others = SyncHub.test()
        // The first device: there is nothing to check the password against, and a slip would close the copy in the cloud for good.
        if (others.isEmpty() && !repeated) { ask = Ask.Repeat; return@run }
        busy = "Считаем размер…"
        ask = Ask.Consent(
            SyncTexts.connected(others) + "\n\nК отправке. " + SyncHub.measure() + "\n\n" +
                if (others.isEmpty()) "Это первое устройство: в облако уйдёт копия его данных."
                else "Данные этого телефона объединятся с облачными: одинаковые закладки не удвоятся, а настройки возьмутся из облака.",
        )
    }
}

@Composable
fun SyncScreen() {
    LaunchedEffect(Unit) { SyncHub.load() }
    DisposableEffect(Unit) { onDispose { SyncActions.save(); SyncActions.result = null } }
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding().imePadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label("Назад"))
            Text("Синхронизация", style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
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
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        StatusDot()
        Text(statusText(), style = Lk.sansStyle(16.sp, FontWeight.Medium))
    }
    Column(Modifier.animateContentSize(Motion.move())) {
        SyncHub.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp).appear(1f), style = Lk.sansStyle(14.sp, color = Lk.red)) }
        SyncHub.lastAt?.let { Hint("Последняя проверка: ${Instant.ofEpochMilli(it).text(clock)}") }
        for (q in SyncHub.questions) key(q.key) {
            Hint(if (q is SyncQuestion.MassDelete) "В профиле «${q.profile.name}» пропало много закладок. Он не синхронизируется, пока вы не ответите." else "Профиль «${q.profile.name}» удалён на другом устройстве. Он не синхронизируется, пока вы не ответите.")
            Buttons { PillButton("Ответить", filled = true) { SyncHub.askNow(q) } }
        }
        for ((id, why) in SyncHub.skipped) if (SyncHub.questions.none { it.profile.id == id }) key(id) {
            Hint(why)
            AppData.profiles.of(id)?.takeIf { !it.hasPassword }?.let { p -> Buttons { PillButton("Задать пароль") { askNewPassword(p) } } }
        }
    }
    Buttons { PillButton("Синхронизировать сейчас", enabled = SyncHub.phase != SyncPhase.Working) { SyncHub.syncNow() } }

    SectionLabel("Устройства", Modifier.padding(top = 12.dp))
    Device(s.deviceName, "Этот телефон")
    Column(Modifier.animateContentSize(Motion.move())) { for (d in SyncHub.devices) Device(d.name, "Отправляло данные " + (runCatching { Instant.parse(d.utc).text(date) }.getOrNull() ?: "давно")) }

    SectionLabel("Хранилище", Modifier.padding(top = 12.dp))
    Device("${s.bucket.trim()}/${s.folder.trim().trim('/')}", s.endpoint.trim() + ". Чтобы изменить подключение, отключите синхронизацию.")
    if (s.isTestFolder) Hint("Это тестовая папка: проверьте обмен, потом отключите синхронизацию и подключите рабочую папку.")
    Buttons { PillButton(SyncActions.busy ?: "Отключить…", enabled = SyncActions.busy == null) { SyncActions.ask = Ask.Disconnect } }
    Result()
}

@Composable
private fun Device(title: String, text: String) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, style = Lk.sansStyle(15.sp))
        Text(text, style = Lk.sansStyle(13.sp, color = Lk.muted))
    }
}

@Composable
private fun Buttons(content: @Composable () -> Unit) = FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { content() }

// ───────────────────────────── connecting ─────────────────────────────

@Composable
private fun Connecting(s: SyncSettings) {
    val enabled = SyncActions.busy == null
    SectionLabel("Хранилище")
    Field("Адрес", "Сервер S3. У Cloud.ru — https://s3.cloud.ru", s.endpoint, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(endpoint = v) } }
    Field("Регион", "У Cloud.ru — ru-central-1", s.region, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(region = v) } }
    Field("Tenant ID", "Есть только у Cloud.ru. Для другого S3 оставьте пустым", s.tenantId, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(tenantId = v) } }
    Field("Бакет", "Название бакета. Он должен быть приватным", s.bucket, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(bucket = v) } }
    Field(
        "Папка", if (s.isTestFolder) "Папка внутри бакета. Сейчас — тестовая: ваших данных с ПК в ней нет. Рабочая обычно называется ${SyncSettings.WORK_FOLDER}"
        else "Папка внутри бакета. Это не тестовая папка ${SyncSettings.TEST_FOLDER}: здесь могут быть ваши настоящие данные",
        s.folder, enabled, KeyboardType.Uri,
    ) { v -> SyncHub.edit { it.copy(folder = v) } }
    Field("Key ID", "Ключ доступа. У других S3 называется Access Key", s.keyId, enabled, KeyboardType.Uri) { v -> SyncHub.edit { it.copy(keyId = v) } }
    Secret("Key Secret", "Секретный ключ. Хранится на телефоне зашифрованным", s.secret != null, SyncActions.secret, enabled) { SyncActions.secret = it }

    SectionLabel("Этот телефон", Modifier.padding(top = 12.dp))
    Field("Название", "Под этим именем его увидят другие устройства", s.deviceName, enabled) { v -> SyncHub.edit { it.copy(deviceName = v) } }
    Secret(
        "Пароль синхронизации", "Тот же, что на других устройствах; если их нет — придумайте, не короче 8 символов. Им шифруются данные до отправки. Забудете — копию в облаке не открыть, данные на устройствах останутся",
        s.password != null, SyncActions.password, enabled, last = true,
    ) { SyncActions.password = it }

    Column(Modifier.padding(top = 8.dp).animateContentSize(Motion.move())) {
        val focus = LocalFocusManager.current
        Buttons {
            PillButton("Включить…", filled = true, enabled = enabled) { focus.clearFocus(); SyncActions.connect() }
            PillButton("Проверить связь", enabled = enabled) { focus.clearFocus(); SyncActions.run("Проверяем связь…") { SyncActions.result = SyncTexts.connected(SyncHub.test()) } }
            PillButton("Посчитать размер", enabled = enabled) { focus.clearFocus(); SyncActions.run("Считаем размер…") { SyncActions.result = SyncHub.measure() } }
        }
        SyncActions.busy?.let { Hint(it) }
        Result()
        Hint("Проверка записывает в вашу папку маленький пробный файл, читает его и удаляет. Данные отправляются только после вашего согласия.")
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
        LkTextField(value, { if (enabled) onChange(it) }, Modifier.label(title), if (saved) "сохранён" else "", KeyboardType.Password, if (last) ImeAction.Done else ImeAction.Next)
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
    SectionLabel("Что синхронизируется", Modifier.padding(top = 16.dp))
    Hint("Профили и аватарки, закладки, история, значки сайтов, поисковик и поиск по картинке. Вкладки телефона видны на ПК. Приложения и остальные настройки ПК телефон хранит и передаёт дальше, но не показывает.")
    Hint("Не переносятся: входы на сайты, загрузки, кнопки и фон главного экрана.")
    Hint("Профиль с паролем сверяется, только пока он открыт, и в облаке закрыт ещё и своим паролем.")
    Hint("Синхронизация идёт, пока браузер на экране, и один раз, когда вы из него выходите.")
}

// ───────────────────────────── windows ─────────────────────────────

@Composable
private fun Questions() {
    fun close() { SyncActions.ask = null }
    when (val q = SyncActions.ask) {
        null -> Unit
        is Ask.WorkFolder -> ConfirmDialog("Подключить рабочую папку?", ::close) {
            Paragraph(
                "Папка «${q.folder.ifEmpty { "без названия" }}» — не тестовая. Если в ней синхронизируется ПК, закладки, история и профили телефона объединятся с настоящими, " +
                    "а удалённое на телефоне удалится и там.\n\nСначала проверьте обмен в папке ${SyncSettings.TEST_FOLDER}.",
            )
            DialogButtons("Подключить рабочую", onCancel = ::close) { close(); SyncActions.connect(workFolderAgreed = true) }
        }
        Ask.Repeat -> RepeatPassword(::close)
        is Ask.Consent -> ConfirmDialog("Включить синхронизацию?", ::close) {
            Paragraph(q.text)
            DialogButtons("Включить", onCancel = ::close) { close(); SyncActions.run("Включаем…") { SyncHub.enable() } }
        }
        Ask.Disconnect -> ConfirmDialog("Отключить синхронизацию?", ::close) {
            Paragraph("Данные на телефоне останутся. Копию этого телефона в облаке можно оставить или удалить; копии других устройств не изменятся.")
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                PillButton("Отключить", filled = true) { close(); disconnect(false) }
                PillButton("Отключить и удалить копию") { close(); disconnect(true) }
                PillButton("Отмена", onClick = ::close)
            }
        }
    }
}

private fun disconnect(deleteCopy: Boolean) = SyncActions.run("Отключаем…") {
    try {
        SyncHub.disable(deleteCopy)
        toast(if (deleteCopy) "Синхронизация отключена, копия в облаке удалена" else "Синхронизация отключена")
    } catch (e: SyncException) {
        toast("Отключена, но копия в облаке не удалилась")
        throw SyncException("Синхронизация отключена, но копия в облаке не удалилась: ${e.message}")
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
    ConfirmDialog("Повторите пароль синхронизации", close) {
        Paragraph("Других устройств в облаке пока нет, сверить пароль пока не с чем.")
        LkTextField(text, { text = it; wrong = false }, Modifier.padding(top = 12.dp).focusRequester(focus), "Пароль", KeyboardType.Password) { check() }
        if (wrong) Text("Не совпадает с введённым", Modifier.padding(top = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))
        DialogButtons("Дальше", enabled = text.text.isNotEmpty(), onCancel = close) { check() }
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
        is SyncQuestion.MassDelete -> "Пропало много закладок" to
            "В профиле «$name» с прошлой синхронизации пропало закладок: ${q.count}. Если вы удалили их сами, они удалятся и на других устройствах. Если нет — вернутся из облака."
        is SyncQuestion.DeletedElsewhere -> "Профиль «$name» удалён на другом устройстве" to
            "Удалить его и здесь — со всеми вкладками, входами на сайты, закладками и историей? Вернуть их нельзя. Если оставить, профиль вернётся и на другие устройства."
    }
    ConfirmDialog(title, onDismiss = { SyncHub.putOff(q) }) {
        Paragraph(text)
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(10.dp, Alignment.End)) {
            PillButton(if (q is SyncQuestion.MassDelete) "Удалить везде" else "Удалить") { SyncHub.answer(q, delete = true) }
            PillButton(if (q is SyncQuestion.MassDelete) "Вернуть" else "Оставить", filled = true) { SyncHub.answer(q, delete = false) }
        }
    }
}

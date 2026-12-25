package com.lokal.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.downloads.sizeText
import com.lokal.browser.web.Answer
import com.lokal.browser.web.Browser
import com.lokal.browser.web.DefaultBrowser
import com.lokal.browser.web.Question
import com.lokal.browser.web.Question.Kind
import com.lokal.browser.web.Question.ScriptType
import com.lokal.browser.web.Questions
import com.lokal.browser.web.shortAddress

/** What the page on the screen asks, one question at a time. */
@Composable
fun PageQuestions() {
    val question = Questions.current ?: return
    fun answer(a: Answer?) = Questions.answer(question, a)
    key(question) {
        when (val kind = question.kind) {
            is Kind.Script -> ScriptQuestion(kind, ::answer)
            Kind.Leave -> Ask("Покинуть страницу?", "Внесённые изменения могут не сохраниться.", ::answer) {
                PillButton("Остаться") { answer(null) }
                PillButton("Покинуть", filled = true) { answer(Answer()) }
            }
            is Kind.Login -> LoginQuestion(kind, ::answer)
            is Kind.Access -> Ask(accessTitle(kind), accessText(kind), ::answer) {
                PillButton("Запретить") { answer(Answer(other = true)) }
                PillButton("Разрешить", filled = true) { answer(Answer()) }
            }
            is Kind.OpenApp -> Ask(kind.title, kind.text, ::answer) {
                PillButton("Отмена") { answer(null) }
                PillButton(kind.button, filled = true) { answer(Answer()) }
            }
        }
    }
}

private fun accessTitle(q: Kind.Access): String = "Разрешить ${q.site} " + when {
    SiteAccess.Location in q.wanted -> "узнать, где вы находитесь?"
    q.wanted == setOf(SiteAccess.ProtectedVideo) -> "показывать защищённое видео?"
    else -> listOfNotNull(
        "камеру".takeIf { SiteAccess.Camera in q.wanted },
        "микрофон".takeIf { SiteAccess.Microphone in q.wanted },
        "защищённое видео".takeIf { SiteAccess.ProtectedVideo in q.wanted },
    ).joinToString(" и ") + "?"
}

private fun accessText(q: Kind.Access): String = listOfNotNull(
    "Для этого сайт сможет узнать идентификатор телефона.".takeIf { SiteAccess.ProtectedVideo in q.wanted },
    if (q.inside != null) "Он открыт внутри страницы ${q.inside}." else "Ответ запомнится для этого сайта, изменить его можно в настройках.",
).joinToString(" ")

@Composable
private fun Ask(title: String, text: String, answer: (Answer?) -> Unit, buttons: @Composable () -> Unit) = ConfirmDialog(title, { answer(null) }) {
    Body(text)
    DialogButtons(buttons)
}

/** A text of a site can be of any length. */
@Composable
private fun ColumnScope.Body(text: String) {
    if (text.isEmpty()) return
    SelectionContainer(Modifier.weight(1f, fill = false)) { Text(text, Modifier.verticalScroll(rememberScrollState()), style = Lk.sansStyle(15.sp)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DialogButtons(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(10.dp, Alignment.End), Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun ScriptQuestion(kind: Kind.Script, answer: (Answer?) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(kind.default, TextRange(0, kind.default.length))) }
    ConfirmDialog((if (kind.type == ScriptType.Alert) "Сообщение от " else "Вопрос от ") + kind.site, onDismiss = { answer(null) }) {
        Body(kind.text)
        if (kind.type == ScriptType.Prompt) {
            Spacer(Modifier.height(12.dp))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            LkTextField(text, { text = it }, Modifier.focusRequester(focus)) { answer(Answer(text.text)) }
        }
        DialogButtons {
            if (kind.canMute) PillButton("Больше не показывать") { answer(Answer(other = true)) }
            if (kind.type != ScriptType.Alert) PillButton("Отмена") { answer(null) }
            PillButton("ОК", filled = true) { answer(Answer(text.text)) }
        }
    }
}

@Composable
private fun LoginQuestion(kind: Kind.Login, answer: (Answer?) -> Unit) {
    var login by remember { mutableStateOf(TextFieldValue()) }
    var password by remember { mutableStateOf(TextFieldValue()) }
    val focus = remember { FocusRequester() }
    val next = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ConfirmDialog("Вход на ${kind.site}", onDismiss = { answer(null) }) {
        if (kind.again) Text("Неверный логин или пароль", Modifier.padding(bottom = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))
        if (!kind.secure) Text("Соединение не защищено: пароль могут увидеть другие в этой сети.", Modifier.padding(bottom = 6.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))
        LkTextField(login, { login = it }, Modifier.focusRequester(focus), "Логин", action = ImeAction.Next) { next.requestFocus() }
        Spacer(Modifier.height(10.dp))
        LkTextField(password, { password = it }, Modifier.focusRequester(next), "Пароль", KeyboardType.Password) { answer(Answer(login.text, password.text)) }
        DialogButtons {
            PillButton("Отмена") { answer(null) }
            PillButton("Войти", filled = true, enabled = login.text.isNotEmpty()) { answer(Answer(login.text, password.text)) }
        }
    }
}

/** Files a page wants to give: several at once — one question. */
@Composable
fun DownloadQuestion() {
    val offers = Downloads.offers
    if (offers.isEmpty()) return
    ConfirmDialog(if (offers.size == 1) "Скачать файл?" else "Скачать файлы: ${offers.size}?", onDismiss = Browser::refuseOffers) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (o in offers) Column {
                Text(o.name ?: shortAddress(o.url), style = Lk.sansStyle(15.sp, color = Lk.white))
                Text(listOfNotNull(o.size?.let(::sizeText), shortAddress(o.page).takeIf { it.isNotEmpty() }).joinToString(" · "), style = Lk.sansStyle(13.sp, color = Lk.muted))
            }
            if (offers.any { it.name?.endsWith(".apk", true) == true }) {
                Text("Это программа для Android. Ставьте её, только если доверяете сайту.", style = Lk.sansStyle(13.sp, color = Lk.red))
            }
        }
        DialogButtons {
            PillButton("Отмена", onClick = Browser::refuseOffers)
            PillButton("Скачать", filled = true) { Downloads.answerOffers(true); toast("Загрузка началась") }
        }
    }
}

/** Offered once, when the browser is already in use; later — in the settings. */
@Composable
fun DefaultBrowserQuestion() {
    var show by rememberSaveable {
        mutableStateOf(!AppData.settings.defaultBrowserOffered && AppData.settings.errorReports != null && AppData.history.size >= 10 && !DefaultBrowser.isOurs())
    }
    // Not over a link opened from another app.
    if (!show || Ui.nav.current != Screen.Home) return
    fun close() {
        show = false
        AppData.change { it.copy(defaultBrowserOffered = true) }
    }
    ConfirmDialog("Сделать MyBrowser браузером по умолчанию?", onDismiss = ::close) {
        Body("Ссылки из мессенджеров и других программ будут открываться здесь. Изменить это можно в настройках.")
        DialogButtons {
            PillButton("Не сейчас", onClick = ::close)
            PillButton("Сделать", filled = true) { close(); DefaultBrowser.ask() }
        }
    }
}

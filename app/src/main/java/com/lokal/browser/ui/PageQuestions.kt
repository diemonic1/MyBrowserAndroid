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
import com.lokal.browser.l10n.L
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
            Kind.Leave -> Ask(L.t("site_question.leave_title"), L.t("site_question.leave_text"), ::answer) {
                PillButton(L.t("site_question.stay")) { answer(null) }
                PillButton(L.t("site_question.leave"), filled = true) { answer(Answer()) }
            }
            is Kind.Login -> LoginQuestion(kind, ::answer)
            is Kind.Access -> Ask(accessTitle(kind), accessText(kind), ::answer) {
                PillButton(L.t("site_question.forbid")) { answer(Answer(other = true)) }
                PillButton(L.t("site_question.allow"), filled = true) { answer(Answer()) }
            }
            is Kind.OpenApp -> Ask(kind.title, kind.text, ::answer) {
                PillButton(L.t("common.cancel")) { answer(null) }
                PillButton(kind.button, filled = true) { answer(Answer()) }
            }
        }
    }
}

private fun accessTitle(q: Kind.Access): String {
    val site = q.site
    val camera = SiteAccess.Camera in q.wanted
    val microphone = SiteAccess.Microphone in q.wanted
    val video = SiteAccess.ProtectedVideo in q.wanted
    return when {
        SiteAccess.Location in q.wanted -> L.t("site_question.allow_location", "site" to site)
        camera && microphone && video -> L.t("site_question.allow_camera_microphone_video", "site" to site)
        camera && microphone -> L.t("site_question.allow_camera_microphone", "site" to site)
        camera && video -> L.t("site_question.allow_camera_video", "site" to site)
        microphone && video -> L.t("site_question.allow_microphone_video", "site" to site)
        camera -> L.t("site_question.allow_camera", "site" to site)
        microphone -> L.t("site_question.allow_microphone", "site" to site)
        else -> L.t("site_question.allow_video", "site" to site)
    }
}

private fun accessText(q: Kind.Access): String = listOfNotNull(
    L.t("site_question.video_hint").takeIf { SiteAccess.ProtectedVideo in q.wanted },
    if (q.inside != null) L.t("site_question.inside_page", "site" to q.inside) else L.t("site_question.answer_kept"),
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
    ConfirmDialog(if (kind.type == ScriptType.Alert) L.t("site_question.message_from", "site" to kind.site) else L.t("site_question.question_from", "site" to kind.site), onDismiss = { answer(null) }) {
        Body(kind.text)
        if (kind.type == ScriptType.Prompt) {
            Spacer(Modifier.height(12.dp))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            LkTextField(text, { text = it }, Modifier.focusRequester(focus)) { answer(Answer(text.text)) }
        }
        DialogButtons {
            if (kind.canMute) PillButton(L.t("site_question.mute")) { answer(Answer(other = true)) }
            if (kind.type != ScriptType.Alert) PillButton(L.t("common.cancel")) { answer(null) }
            PillButton(L.t("common.ok"), filled = true) { answer(Answer(text.text)) }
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
    ConfirmDialog(L.t("site_question.login_title", "site" to kind.site), onDismiss = { answer(null) }) {
        if (kind.again) Text(L.t("site_question.login_wrong"), Modifier.padding(bottom = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))
        if (!kind.secure) Text(L.t("site_question.login_not_secure"), Modifier.padding(bottom = 6.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))
        LkTextField(login, { login = it }, Modifier.focusRequester(focus), L.t("site_question.login_field"), action = ImeAction.Next) { next.requestFocus() }
        Spacer(Modifier.height(10.dp))
        LkTextField(password, { password = it }, Modifier.focusRequester(next), L.t("common.password"), KeyboardType.Password) { answer(Answer(login.text, password.text)) }
        DialogButtons {
            PillButton(L.t("common.cancel")) { answer(null) }
            PillButton(L.t("site_question.login_button"), filled = true, enabled = login.text.isNotEmpty()) { answer(Answer(login.text, password.text)) }
        }
    }
}

/** Files a page wants to give: several at once — one question. */
@Composable
fun DownloadQuestion() {
    val offers = Downloads.offers
    if (offers.isEmpty()) return
    ConfirmDialog(if (offers.size == 1) L.t("downloads.offer.title_file") else L.t("downloads.offer.title_count", "count" to offers.size), onDismiss = Browser::refuseOffers) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (o in offers) Column {
                Text(o.name ?: shortAddress(o.url), style = Lk.sansStyle(15.sp, color = Lk.white))
                Text(listOfNotNull(o.size?.let(::sizeText), shortAddress(o.page).takeIf { it.isNotEmpty() }).joinToString(" · "), style = Lk.sansStyle(13.sp, color = Lk.muted))
            }
            if (offers.any { it.name?.endsWith(".apk", true) == true }) {
                Text(L.t("downloads.offer.apk_warning"), style = Lk.sansStyle(13.sp, color = Lk.red))
            }
        }
        DialogButtons {
            PillButton(L.t("common.cancel"), onClick = Browser::refuseOffers)
            PillButton(L.t("downloads.offer.download"), filled = true) { Downloads.answerOffers(true); toast(L.t("downloads.started")) }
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
    ConfirmDialog(L.t("default_browser.question_title"), onDismiss = ::close) {
        Body(L.t("default_browser.question_text"))
        DialogButtons {
            PillButton(L.t("common.not_now"), onClick = ::close)
            PillButton(L.t("default_browser.question_button"), filled = true) { close(); DefaultBrowser.ask() }
        }
    }
}

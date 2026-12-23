package com.lokal.browser.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lokal.browser.data.SiteAccess

/** What the user answered; no answer (closed) is null. */
class Answer(val text: String = "", val password: String = "", /** Another button than the main one. */ val other: Boolean = false)

/** A question of a page to the user; the page waits, so [onAnswer] is called exactly once whatever happens. */
class Question(val page: Page, val kind: Kind, val onAnswer: (Answer?) -> Unit) {
    sealed interface Kind {
        /** alert, confirm, prompt; [canMute] — not the first one in a row, offer to stop them. */
        data class Script(val site: String, val text: String, val type: ScriptType, val default: String, val canMute: Boolean) : Kind
        data object Leave : Kind
        /** The server asks for a login; [again] — the previous one was wrong. */
        data class Login(val site: String, val secure: Boolean, val again: Boolean) : Kind
        /** [inside] — the site the asking one is a frame of. */
        data class Access(val site: String, val inside: String?, val wanted: Set<SiteAccess>) : Kind
        data class OpenApp(val title: String, val text: String, val button: String) : Kind
    }

    enum class ScriptType { Alert, Confirm, Prompt }
}

/** Questions waiting for the user, one at a time. Only the page on the screen may ask. Main thread only. */
object Questions {
    private var list by mutableStateOf(emptyList<Question>())
    val current: Question? get() = list.firstOrNull()

    fun ask(question: Question) {
        if (Browser.isShown(question.page)) list = list + question else question.onAnswer(null)
    }

    fun answer(question: Question, answer: Answer?) {
        if (question !in list) return
        list = list - question
        question.onAnswer(answer)
    }

    /** The page leaves the screen or no longer needs the answer. */
    fun drop(page: Page, which: (Question.Kind) -> Boolean = { true }) {
        for (q in list.filter { it.page === page && which(it.kind) }) answer(q, null)
    }
}

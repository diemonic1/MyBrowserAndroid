package com.lokal.browser.errors

import com.lokal.browser.l10n.L

/** Texts of the consent (PC ErrorConsent.cs). Adding a field to a report — check it against [WHAT]. */
object ErrorConsentText {
    val WHAT: String get() = L.t("error_reports.what_is_sent")
    val TITLE: String get() = L.t("error_reports.title")
    val QUESTION: String get() = L.t("error_reports.question", "what" to WHAT)
    val AGREE: String get() = L.t("error_reports.agree")
    val REFUSE: String get() = L.t("error_reports.refuse")
    val SURE_TITLE: String get() = L.t("error_reports.sure_title")
    val SURE: String get() = L.t("error_reports.sure")
    val BACK: String get() = L.t("error_reports.back")
    val REFUSE_ANYWAY: String get() = L.t("error_reports.refuse_anyway")
}

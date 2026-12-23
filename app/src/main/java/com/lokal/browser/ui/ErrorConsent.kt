package com.lokal.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.errors.ErrorConsentText
import com.lokal.browser.errors.ErrorReports

/** The question at the first start (PC ErrorConsent.cs). Closed without an answer — asked again at the next start. */
@Composable
fun ErrorConsent() {
    var closed by rememberSaveable { mutableStateOf(false) }
    var refusing by rememberSaveable { mutableStateOf(false) }
    if (closed || AppData.settings.errorReports != null) return
    val title = if (refusing) ErrorConsentText.SURE_TITLE else ErrorConsentText.TITLE
    ConfirmDialog(title, onDismiss = { closed = true }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text(if (refusing) ErrorConsentText.SURE else ErrorConsentText.QUESTION, style = Lk.sansStyle(14.sp))
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (refusing) {
                PillButton(ErrorConsentText.BACK, filled = true) { refusing = false }
                PillButton(ErrorConsentText.REFUSE_ANYWAY) { setErrorReports(false) }
            } else {
                PillButton(ErrorConsentText.AGREE, filled = true) { setErrorReports(true) }
                PillButton(ErrorConsentText.REFUSE) { refusing = true }
            }
        }
    }
}

fun setErrorReports(send: Boolean) {
    AppData.change { it.copy(errorReports = send) }
    if (send) ErrorReports.allow() else ErrorReports.forbid()
}

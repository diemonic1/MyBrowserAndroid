package com.lokal.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.l10n.L

/** What is being looked for in a list; null — the search is closed. */
class ListSearch {
    var text by mutableStateOf<String?>(null)
    val open get() = text != null
    val query get() = text.orEmpty().trim()
}

/** The top of a long list: "back", the title, the search, which takes the title's place, and other [buttons]. */
@Composable
fun ListHeader(title: String, search: ListSearch, hint: String, canSearch: Boolean, onBack: () -> Unit, buttons: @Composable RowScope.() -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Lucide.ArrowLeft, onBack, Modifier.label(L.t("common.back")))
        AnimatedContent(
            search.open, Modifier.weight(1f),
            transitionSpec = {
                if (targetState) fadeIn(Motion.show()) + slideInHorizontally(Motion.show()) { it / 6 } togetherWith fadeOut(Motion.hide())
                else fadeIn(Motion.show()) togetherWith fadeOut(Motion.hide()) + slideOutHorizontally(Motion.hide()) { it / 6 }
            }, label = "search",
        ) { open ->
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                if (open) {
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (search.text.isNullOrEmpty()) Text(hint, style = Lk.sansStyle(16.sp, color = Lk.muted), maxLines = 1)
                        BasicTextField(
                            search.text.orEmpty(), { if (search.open) search.text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                            textStyle = Lk.sansStyle(16.sp, color = Lk.white), cursorBrush = SolidColor(Lk.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard.clearFocus() },
                        )
                    }
                    IconBtn(Lucide.X, { search.text = null }, Modifier.label(L.t("common.close_search")), tint = Lk.muted, size = 20.dp)
                } else {
                    Crossfade(title, Modifier.weight(1f), Motion.show(), label = "title") {
                        Text(it, style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (canSearch) IconBtn(Lucide.Search, { search.text = "" }, Modifier.label(L.t("common.search")), size = 20.dp)
                    buttons()
                }
            }
        }
    }
}

@Composable
fun EmptyList(title: String, text: String?, button: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().imePadding().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(title, style = Lk.sansStyle(20.sp, FontWeight.Medium, Lk.white), textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(10.dp))
            Text(text, style = Lk.sansStyle(15.sp, color = Lk.muted), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        button()
    }
}

package com.lokal.browser.ui

import androidx.compose.ui.platform.LocalFocusManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokal.browser.data.AppData
import com.lokal.browser.web.BrowserIdentity
import com.lokal.browser.web.Suggest
import com.lokal.browser.web.Suggestion
import com.lokal.browser.web.shortAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

/** Typing an address or a search: the field over the keyboard, suggestions above it, the best ones nearest to the finger. */
@Composable
fun AddressEditor(start: String, active: Boolean) {
    var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    var own by remember { mutableStateOf(emptyList<Suggestion>()) }
    var fromEngine by remember { mutableStateOf(emptyList<Suggestion>()) }
    val focus = remember { FocusRequester() }
    val typed = field.text.trim()

    val keyboard = LocalFocusManager.current
    BackHandler(enabled = active) { Ui.editing = null }
    // Closing: the keyboard leaves together with the field.
    LaunchedEffect(active) { if (!active) keyboard.clearFocus() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(typed) {
        if (typed.isEmpty() || typed == start) {
            own = emptyList()
            fromEngine = emptyList()
            return@LaunchedEffect
        }
        val bookmarks = AppData.bookmarks.items.values
        val history = AppData.history
        own = withContext(Dispatchers.Default) { Suggest.own(typed, bookmarks, history) }
        if (!Suggest.isForEngine(typed)) {
            fromEngine = emptyList()
            return@LaunchedEffect
        }
        // The previous ones stay until the new come, so that the list doesn't blink.
        delay(120)
        val engine = AppData.settings.searchEngine
        fromEngine = withContext(Dispatchers.IO) {
            try {
                Suggest.fetch(engine, typed, BrowserIdentity.userAgent)
            } catch (_: IOException) {
                emptyList()
            } catch (_: JSONException) {
                emptyList()
            }
        }
    }

    fun go(text: String) {
        if (text.isBlank() || !active) return
        Ui.editing = null
        openInput(text)
    }

    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().safeDrawingPadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true) {
            items((own + fromEngine).distinctBy { it.key }, key = { it.key }) { s ->
                Box(Modifier.animateItem(fadeInSpec = Motion.show(), placementSpec = null, fadeOutSpec = null)) { SuggestionRow(s) { go(s.url ?: s.text) } }
            }
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().height(50.dp).clip(CircleShape).background(Color.White).padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) Text("Найти или открыть", style = Lk.sansStyle(16.sp, color = FieldHint))
                BasicTextField(
                    field, { field = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = Lk.sansStyle(16.sp, color = FieldText), singleLine = true, cursorBrush = SolidColor(FieldText),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Uri, ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go(field.text) }),
                )
            }
            if (field.text.isNotEmpty()) IconBtn(Lucide.X, { field = TextFieldValue("") }, Modifier.label("Стереть"), tint = FieldIcon)
        }
    }
}

private val Suggestion.key get() = "$kind ${url ?: text}"

@Composable
private fun SuggestionRow(s: Suggestion, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = when (s.kind) {
            Suggestion.Kind.Bookmark -> Lucide.Bookmark
            Suggestion.Kind.History -> Lucide.Clock
            Suggestion.Kind.Search -> Lucide.Search
        }
        Icon(icon, null, Modifier.size(18.dp), tint = Lk.muted)
        Column(Modifier.padding(start = 16.dp)) {
            Text(s.text, style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            s.url?.let { Text(shortAddress(it), style = Lk.sansStyle(12.sp, color = Lk.muted), maxLines = 1) }
        }
    }
}

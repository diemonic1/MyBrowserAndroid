package com.lokal.browser.ui

import androidx.compose.ui.platform.LocalFocusManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import com.lokal.browser.l10n.L
import com.lokal.browser.web.ServiceIcons
import com.lokal.browser.web.Services
import com.lokal.browser.web.BookmarkIcons
import kotlinx.coroutines.launch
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
    var services by remember { mutableStateOf(emptyList<Suggestion>()) }
    var fromEngine by remember { mutableStateOf(emptyList<Suggestion>()) }
    val focus = remember { FocusRequester() }
    val typed = field.text.trim()
    // Stays while the field goes away.
    val incognito = remember { Ui.incognito }
    val colors = if (incognito) PanelColors.Incognito else PanelColors.Home

    val keyboard = LocalFocusManager.current
    BackHandler(enabled = active) { Ui.editing = null }
    // Closing: the keyboard leaves together with the field.
    LaunchedEffect(active) { if (!active) keyboard.clearFocus() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(typed) {
        if (typed.isEmpty() || typed == start) {
            own = emptyList()
            services = emptyList()
            fromEngine = emptyList()
            return@LaunchedEffect
        }
        val bookmarks = if (AppData.settings.suggestBookmarks) AppData.bookmarks.items.values else emptyList()
        // Of incognito nothing gets into the history, and what is there isn't shown over the shoulder.
        val history = if (incognito) emptyList() else AppData.history
        own = withContext(Dispatchers.Default) { Suggest.own(typed, bookmarks, history) }
        if (!Suggest.isForEngine(typed)) {
            services = emptyList()
            fromEngine = emptyList()
            return@LaunchedEffect
        }
        // The previous ones stay until the new come, so that the list doesn't blink.
        delay(120)
        launch { services = Services.find(typed, BrowserIdentity.userAgent) }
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

    Column(Modifier.fillMaxSize().background(if (incognito) IncognitoLook.bg else Lk.bg).blockTouches().safeDrawingPadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true) {
            items(Suggest.join(own, services, fromEngine), key = { it.key }) { s ->
                Box(Modifier.animateItem(fadeInSpec = Motion.show(), placementSpec = null, fadeOutSpec = null)) { SuggestionRow(s) { go(s.url ?: s.text) } }
            }
        }
        // While the address of the page stands there untouched.
        AnimatedVisibility(start.isNotEmpty() && field.text == start, enter = fadeIn(Motion.show()) + expandVertically(Motion.move()), exit = fadeOut(Motion.hide()) + shrinkVertically(Motion.move())) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp), Arrangement.spacedBy(10.dp)) {
                AddressButton(Lucide.X, L.t("address.clear"), Modifier.weight(1f)) { field = TextFieldValue("") }
                AddressButton(Lucide.Copy, L.t("address.copy"), Modifier.weight(1f)) { copy(start, incognito) }
            }
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().height(50.dp).clip(CircleShape).background(colors.field).padding(start = if (incognito) 14.dp else 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (incognito) Icon(Lucide.VenetianMask, L.t("incognito.title"), Modifier.padding(end = 10.dp).size(20.dp), tint = colors.icon)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) Text(L.t("address.hint"), style = Lk.sansStyle(16.sp, color = colors.hint), maxLines = 1)
                CopyBuffer.Fields(incognito) { BasicTextField(
                    field, { field = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = Lk.sansStyle(16.sp, color = colors.text), singleLine = true, cursorBrush = SolidColor(colors.text),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Uri, ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go(field.text) }),
                ) }
            }
            if (field.text.isNotEmpty()) IconBtn(Lucide.X, { field = TextFieldValue("") }, Modifier.label(L.t("address.erase")), tint = colors.icon)
        }
    }
}

@Composable
private fun AddressButton(icon: ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Row(
        modifier.pressScale(touch).height(44.dp.forText()).clip(CircleShape).background(Lk.card).clickable(touch, ripple(), onClick = onClick),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = Lk.text)
        Text(text, style = Lk.sansStyle(15.sp), maxLines = 1)
    }
}

private val Suggestion.key get() = "$kind ${url ?: text}"

@Composable
private fun SuggestionRow(s: Suggestion, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = when (s.kind) {
            Suggestion.Kind.Bookmark -> Lucide.Bookmark
            Suggestion.Kind.Service -> Lucide.Globe
            Suggestion.Kind.History -> Lucide.Clock
            Suggestion.Kind.Search -> Lucide.Search
        }
        LaunchedEffect(s) {
            if (s.kind == Suggestion.Kind.Service) ServiceIcons.request(s)
            // Only the saved one: the site has not been opened yet.
            else if (s.kind == Suggestion.Kind.Bookmark) BookmarkIcons.request(s.url!!, fetch = false)
        }
        val picture = when (s.kind) {
            Suggestion.Kind.Service -> ServiceIcons.of(s)
            Suggestion.Kind.Bookmark -> BookmarkIcons.of(s.url!!)
            else -> null
        }
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (picture != null) Image(picture, null, Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
            else Icon(icon, null, Modifier.size(18.dp), tint = Lk.muted)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(s.text, style = Lk.sansStyle(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            s.url?.let { Text(if (s.kind == Suggestion.Kind.Service) Services.address(it) else shortAddress(it), style = Lk.sansStyle(12.sp, color = Lk.muted), maxLines = 1) }
        }
        if (s.kind == Suggestion.Kind.Bookmark && picture != null) Icon(Lucide.Bookmark, L.t("address.bookmark_label"), Modifier.padding(start = 12.dp).size(15.dp), tint = Lk.muted)
    }
}

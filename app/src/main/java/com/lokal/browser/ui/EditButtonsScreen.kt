package com.lokal.browser.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lokal.browser.data.AppData
import com.lokal.browser.data.HomeButton
import com.lokal.browser.data.moved
import com.lokal.browser.web.BookmarkIcons
import com.lokal.browser.web.shortAddress
import com.lokal.browser.web.siteAddress
import kotlinx.coroutines.launch
import java.util.UUID

private val RowHeight = 64.dp

/** "Изменить кнопки": the list of the main screen's buttons, the first is the lower left one. */
@Composable
fun EditButtonsScreen() {
    val buttons = AppData.home
    val rowHeight = RowHeight.forText().let { with(LocalDensity.current) { it.toPx() } }
    val scroll = rememberScrollState()
    var dragged by remember { mutableStateOf<String?>(null) }
    /** The top of the dragged row, in the list. */
    var top by remember { mutableFloatStateOf(0f) }
    var order by remember { mutableStateOf<List<String>?>(null) }
    var viewport by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(buttons) { for (b in buttons) BookmarkIcons.request(b.url, fetch = true) }

    fun reorder() {
        val now = order ?: return
        val from = now.indexOf(dragged)
        val at = ((top + rowHeight / 2) / rowHeight).toInt().coerceIn(0, now.lastIndex)
        if (from >= 0 && at != from) order = now.moved(from, at)
    }
    // Near an edge the list follows the row.
    LaunchedEffect(dragged) {
        if (dragged == null) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = rowHeight * 8 * (now - before) / 1e9f
            before = now
            val seen = top - scroll.value
            val by = if (seen < 0) -step else if (seen + rowHeight > viewport) step else continue
            top += scroll.dispatchRawDelta(by)
            reorder()
        }
    }

    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label("Назад"))
            Text("Кнопки главного экрана", Modifier.weight(1f), style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
            IconBtn(Lucide.Plus, { Ui.button = HomeButton("", "", "") }, Modifier.label("Добавить"))
        }
        if (buttons.isEmpty()) {
            Column(Modifier.fillMaxSize().appear().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Кнопок пока нет", style = Lk.sansStyle(20.sp, FontWeight.Medium, Lk.white))
                Spacer(Modifier.height(10.dp))
                Text("Добавьте сайты, которые открываете чаще всего", style = Lk.sansStyle(15.sp, color = Lk.muted), textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                PillButton("Добавить", filled = true) { Ui.button = HomeButton("", "", "") }
            }
            return@Column
        }
        Column(Modifier.weight(1f).graphicsLayer { viewport = size.height }.verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().height(RowHeight.forText() * buttons.size)) {
                for ((place, b) in buttons.withIndex()) {
                    key(b.id) {
                        val index = order?.indexOf(b.id)?.takeIf { it >= 0 } ?: place
                        val isDragged = dragged == b.id
                        val at = remember { Animatable(index * rowHeight) }
                        LaunchedEffect(index, isDragged) { if (!isDragged) at.animateTo(index * rowHeight, Motion.move()) }
                        val lift by animateFloatAsState(if (isDragged) 1f else 0f, Motion.show(), label = "lift")
                        val scope = rememberCoroutineScope()

                        fun drop() {
                            val new = order
                            scope.launch { at.snapTo(top) }
                            dragged = null
                            if (new != null) AppData.changeHome { all -> all.sortedBy { new.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } } }
                            order = null
                        }
                        ButtonRow(
                            b,
                            Modifier.zIndex(if (isDragged) 1f else 0f).graphicsLayer { translationY = if (dragged == b.id) top else at.value }
                                .background(Lk.card.copy(alpha = lift)),
                            Modifier.pointerInput(b.id) {
                                detectDragGestures(
                                    onDragStart = { top = at.value; order = AppData.home.map { it.id }; dragged = b.id },
                                    onDragEnd = { drop() }, onDragCancel = { drop() },
                                ) { change, move -> change.consume(); top += move.y; reorder() }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ButtonRow(b: HomeButton, modifier: Modifier, grip: Modifier) {
    Row(
        modifier.fillMaxWidth().height(RowHeight.forText()).appear(1f).clickable { Ui.button = b }.padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(grip.size(44.dp).label("Переставить"), contentAlignment = Alignment.Center) { Icon(Lucide.GripVertical, null, Modifier.size(20.dp), tint = Lk.muted) }
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(Lk.border), contentAlignment = Alignment.Center) { SiteIcon(b.url, b.name, 30.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(b.name.ifEmpty { shortAddress(b.url) }, style = Lk.sansStyle(15.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(b.url.substringAfter("://"), style = Lk.sansStyle(13.sp, color = Lk.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconBtn(Lucide.Trash2, { AppData.changeHome { all -> all.filter { it.id != b.id } } }, Modifier.label("Удалить"), size = 20.dp)
    }
}

/** Adding a button (an empty id) or changing one. */
@Composable
fun ButtonDialog(b: HomeButton) {
    val new = b.id.isEmpty()
    var url by remember(b) { mutableStateOf(TextFieldValue(b.url, TextRange(b.url.length))) }
    var name by remember(b) { mutableStateOf(TextFieldValue(b.name, TextRange(b.name.length))) }
    var wrong by remember(b) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun save() {
        val address = siteAddress(url.text)
        if (address == null) { wrong = true; return }
        val done = HomeButton(b.id.ifEmpty { UUID.randomUUID().toString() }, address, name.text.trim())
        AppData.changeHome { all -> if (new) all + done else all.map { if (it.id == b.id) done else it } }
        Ui.button = null
    }
    ConfirmDialog(if (new) "Новая кнопка" else "Изменить кнопку", onDismiss = { Ui.button = null }) {
        FieldName("Адрес сайта")
        LkTextField(url, { url = it; wrong = false }, Modifier.focusRequester(focus), "ya.ru", KeyboardType.Uri, ImeAction.Next) { nameFocus.requestFocus() }
        if (wrong) Text("Это не похоже на адрес сайта", Modifier.padding(top = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))
        FieldName("Подпись")
        val hint = siteAddress(url.text)?.let(::shortAddress) ?: "Название"
        LkTextField(name, { name = it }, Modifier.focusRequester(nameFocus), hint) { save() }
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(10.dp, Alignment.End)) {
            PillButton("Отмена") { Ui.button = null }
            PillButton(if (new) "Добавить" else "Сохранить", filled = true, enabled = url.text.isNotBlank()) { save() }
        }
    }
}

@Composable
internal fun FieldName(text: String) = Text(text, Modifier.padding(top = 10.dp, bottom = 6.dp), style = Lk.sansStyle(13.sp, color = Lk.muted))

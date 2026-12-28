package com.lokal.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lokal.browser.data.AppData
import com.lokal.browser.data.ProfileColor
import com.lokal.browser.data.ProfileInfo
import com.lokal.browser.l10n.L
import com.lokal.browser.profiles.ProfileManager
import com.lokal.browser.profiles.ProfileVault
import com.lokal.browser.sync.SyncHub
import com.lokal.browser.web.FileChooser
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

// Profiles on the screen (docs/PLAN.md, 1.8); what is done with them — profiles/ProfileManager.

/** What a window about a profile asks. */
sealed interface ProfileQuestion {
    /** Null — a new one. */
    data class Name(val profile: ProfileInfo?) : ProfileQuestion
    /** [then] gets the private key and is to wipe it or to give it to who does. */
    class Unlock(val profile: ProfileInfo, val title: String, val hint: String?, val button: String, val then: (ByteArray) -> Unit) : ProfileQuestion
    /** [key] — of the present password; null — there was none. */
    class NewPassword(val profile: ProfileInfo, val key: ByteArray?) : ProfileQuestion
    data class Delete(val profile: ProfileInfo) : ProfileQuestion
    data class Color(val profile: ProfileInfo) : ProfileQuestion
}

/** The first button of the panel. */
fun openProfiles() {
    val sync = if (SyncHub.isEnabled) listOf(MenuAction(Lucide.RefreshCw, L.t("sync.title"), divider = true, tint = { syncTint() }, onClick = ::openSyncMenu)) else emptyList()
    Ui.menu = MenuSpec(L.t("profiles.title"), null, sync, top = { choose ->
        for (p in AppData.profiles.items) ProfileRow(p, onOpen = { choose { openProfile(p) } }, onMore = { choose { openProfileMenu(p) } })
    })
}

/** Settings → "Профили": the same list and a new one, which is made only here. */
@Composable
fun ProfilesSettings() = SettingsPage(L.t("profiles.title")) {
    Hint(L.t("profiles.hint"))
    for (p in AppData.profiles.items) key(p.id) { ProfileRow(p, onOpen = { openProfile(p) }, onMore = { openProfileMenu(p) }, onColor = { Ui.profile = ProfileQuestion.Color(p) }) }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { PillButton(L.t("profiles.new")) { if (ProfileManager.canOpenOthers()) Ui.profile = ProfileQuestion.Name(null) } }
}

/** [onColor] — the cell of the colour, only in the settings. */
@Composable
internal fun ProfileRow(p: ProfileInfo, onOpen: () -> Unit, onMore: () -> Unit, onColor: (() -> Unit)? = null) {
    val current = p.id == AppData.profile.id
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileBadge(p, 34.dp)
        Text(p.name, Modifier.weight(1f).padding(horizontal = 14.dp), style = Lk.sansStyle(16.sp, if (current) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.hasPassword) Icon(Lucide.Lock, null, Modifier.size(17.dp).label(L.t("profiles.has_password")), tint = Lk.muted)
        if (current) Icon(Lucide.Check, null, Modifier.padding(start = 12.dp).size(19.dp).label(L.t("profiles.open_now")), tint = Lk.accent)
        if (onColor != null) ColorCell(ProfileColor.of(p), onColor, Modifier.padding(start = 4.dp).label(L.t("profiles.color_label", "name" to p.name)))
        IconBtn(Lucide.EllipsisVertical, onMore, Modifier.label(L.t("profiles.actions_label", "name" to p.name)), tint = Lk.muted, size = 20.dp)
    }
}

private fun openProfile(p: ProfileInfo) {
    if (p.id == AppData.profile.id) return
    if (!p.hasPassword) return ProfileManager.switchTo(p.id)
    if (ProfileManager.canOpenOthers()) Ui.profile = ProfileQuestion.Unlock(p, L.t("profiles.unlock_title", "name" to p.name), null, L.t("common.open")) { ProfileManager.switchTo(p.id, it) }
}

private val scope = MainScope()

/** If the profile got a password on another device, it has to be the same one. */
fun askNewPassword(p: ProfileInfo) {
    scope.launch {
        val shared = SyncHub.sharedPassword(p.id)
        Ui.profile = if (shared == null) ProfileQuestion.NewPassword(p, null) else ProfileQuestion.Unlock(
            p.copy(crypto = shared), L.t("profiles.password_for", "name" to p.name), L.t("profiles.take_password_hint"), L.t("profiles.set_password_button"),
        ) { ProfileManager.takePassword(p.id, ProfileVault.Keys(shared, it)) }
    }
}

private fun openProfileMenu(p: ProfileInfo) {
    Ui.menu = MenuSpec(p.name, if (p.isDefault) L.t("profiles.default_hint") else null, buildList {
        add(MenuAction(Lucide.Pencil, L.t("profiles.rename")) { Ui.profile = ProfileQuestion.Name(p) })
        add(MenuAction(Lucide.Image, L.t("profiles.change_avatar")) { FileChooser.picture { if (it != null) Avatars.choose(p.id, it) } })
        if (Avatars.of(p.id) != null) add(MenuAction(Lucide.ImageOff, L.t("profiles.remove_avatar")) { Avatars.remove(p.id) })
        if (p.color != null) add(MenuAction(Lucide.RotateCcw, L.t("profiles.reset_color")) { ProfileManager.recolor(p.id, null) })
        if (p.isDefault) return@buildList
        if (!p.hasPassword) add(MenuAction(Lucide.Lock, L.t("profiles.set_password")) { askNewPassword(p) }) else {
            add(MenuAction(Lucide.KeyRound, L.t("profiles.change_password")) {
                Ui.profile = ProfileQuestion.Unlock(p, L.t("profiles.change_password"), L.t("profiles.change_password_hint"), L.t("common.next")) { Ui.profile = ProfileQuestion.NewPassword(p, it) }
            })
            add(MenuAction(Lucide.LockOpen, L.t("profiles.remove_password")) {
                Ui.profile = ProfileQuestion.Unlock(p, L.t("profiles.remove_password"), L.t("profiles.remove_password_hint"), L.t("profiles.remove_password_button")) { ProfileManager.removePassword(p.id, it) }
            })
        }
        add(MenuAction(Lucide.Trash2, L.t("profiles.delete"), divider = true) {
            if (!p.hasPassword) Ui.profile = ProfileQuestion.Delete(p) else {
                Ui.profile = ProfileQuestion.Unlock(p, L.t("profiles.delete"), L.t("profiles.delete_password_hint"), L.t("common.next")) { it.fill(0); Ui.profile = ProfileQuestion.Delete(p) }
            }
        })
    })
}

@Composable
fun ProfileDialogs() {
    when (val q = Ui.profile) {
        null -> Unit
        is ProfileQuestion.Name -> NameDialog(q.profile)
        is ProfileQuestion.Unlock -> UnlockDialog(q)
        is ProfileQuestion.NewPassword -> NewPasswordDialog(q)
        is ProfileQuestion.Color -> ColorDialog(q.profile, ::close) { close(); ProfileManager.recolor(q.profile.id, it) }
        is ProfileQuestion.Delete -> ConfirmDialog(L.t("profiles.delete_title", "name" to q.profile.name), ::close) {
            Text(L.t("profiles.delete_text"), style = Lk.sansStyle(15.sp))
            DialogButtons(L.t("common.delete"), onCancel = ::close) { close(); ProfileManager.delete(q.profile.id) }
        }
    }
}

private fun close() { Ui.profile = null }

@Composable
private fun NameDialog(p: ProfileInfo?) {
    val first = p?.name ?: L.t("profiles.new_name", "number" to (AppData.profiles.items.size + 1))
    var name by remember { mutableStateOf(TextFieldValue(first, TextRange(0, first.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun save() {
        val text = name.text.trim().take(60)
        if (text.isEmpty()) return
        close()
        if (p == null) ProfileManager.create(text) else ProfileManager.rename(p.id, text)
    }
    ConfirmDialog(if (p == null) L.t("profiles.new") else L.t("profiles.rename_title"), ::close) {
        if (p == null) {
            Text(L.t("profiles.new_hint"), Modifier.padding(bottom = 12.dp), style = Lk.sansStyle(14.sp, color = Lk.muted))
        }
        LkTextField(name, { name = it }, Modifier.focusRequester(focus), L.t("profiles.name_field")) { save() }
        DialogButtons(if (p == null) L.t("profiles.create") else L.t("common.save"), enabled = name.text.isNotBlank(), onCancel = ::close, onDone = ::save)
    }
}

/** The typed password stays only in this window: nothing of it is saved anywhere. */
@Composable
private fun UnlockDialog(q: ProfileQuestion.Unlock) {
    var password by remember(q) { mutableStateOf(TextFieldValue()) }
    var checking by remember(q) { mutableStateOf(false) }
    var wrong by remember(q) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(q) { focus.requestFocus() }
    fun check() {
        if (checking || password.text.isEmpty()) return
        checking = true
        scope.launch {
            val key = ProfileManager.unlock(q.profile, password.text)
            checking = false
            when {
                // Another window or another profile came meanwhile.
                Ui.profile !== q -> key?.fill(0)
                key == null -> { wrong = true; password = password.copy(selection = TextRange(0, password.text.length)) }
                else -> { close(); q.then(key) }
            }
        }
    }
    ConfirmDialog(q.title, onDismiss = { if (!checking) close() }) {
        q.hint?.let { Text(it, Modifier.padding(bottom = 12.dp), style = Lk.sansStyle(14.sp, color = Lk.muted)) }
        LkTextField(password, { if (!checking) { password = it; wrong = false } }, Modifier.focusRequester(focus), L.t("common.password"), KeyboardType.Password) { check() }
        if (wrong) Mistake(L.t("profiles.wrong_password"))
        DialogButtons(if (checking) L.t("profiles.checking_password") else q.button, enabled = !checking && password.text.isNotEmpty(), onCancel = { if (!checking) close() }, onDone = ::check)
    }
}

@Composable
private fun NewPasswordDialog(q: ProfileQuestion.NewPassword) {
    var one by remember(q) { mutableStateOf(TextFieldValue()) }
    var two by remember(q) { mutableStateOf(TextFieldValue()) }
    var mistake by remember(q) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val next = remember { FocusRequester() }
    LaunchedEffect(q) { focus.requestFocus() }
    fun cancel() { q.key?.fill(0); close() }
    fun save() {
        mistake = when {
            one.text.length < 4 -> L.t("profiles.password_too_short")
            one.text != two.text -> L.t("profiles.passwords_differ")
            else -> null
        }
        if (mistake != null) return
        close()
        if (q.key == null) ProfileManager.setPassword(q.profile.id, one.text) else ProfileManager.changePassword(q.profile.id, q.key, one.text)
    }
    ConfirmDialog(if (q.key == null) L.t("profiles.password_for", "name" to q.profile.name) else L.t("profiles.new_password"), ::cancel) {
        // The keyboard takes half of the screen.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (q.key == null) {
                Text(
                    L.t("profiles.password_encrypts"),
                    style = Lk.sansStyle(14.sp),
                )
                Text(
                    L.t("profiles.password_leaves_open"),
                    Modifier.padding(top = 8.dp, bottom = 12.dp), style = Lk.sansStyle(14.sp, color = Lk.muted),
                )
            }
            LkTextField(one, { one = it; mistake = null }, Modifier.focusRequester(focus), L.t("common.password"), KeyboardType.Password, ImeAction.Next) { next.requestFocus() }
            Spacer(Modifier.height(10.dp))
            LkTextField(two, { two = it; mistake = null }, Modifier.focusRequester(next), L.t("profiles.password_again"), KeyboardType.Password) { save() }
            mistake?.let { Mistake(it) }
        }
        DialogButtons(L.t("common.save"), enabled = one.text.isNotEmpty() && two.text.isNotEmpty(), onCancel = ::cancel, onDone = ::save)
    }
}

@Composable
private fun Mistake(text: String) = Text(text, Modifier.padding(top = 6.dp).appear(1f), style = Lk.sansStyle(13.sp, color = Lk.red))

/** Lies over everything while one profile gives way to another: the change itself isn't seen. */
@Composable
fun ProfileCover() {
    // What was shown stays while it goes away.
    var last by remember { mutableStateOf<ProfileManager.Busy?>(null) }
    ProfileManager.busy?.let { last = it }
    BackHandler(enabled = ProfileManager.busy != null) { }
    AnimatedVisibility(ProfileManager.busy != null, Modifier.zIndex(10f), enter = fadeIn(Motion.hide()), exit = fadeOut(Motion.show())) {
        Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches(), Arrangement.Center, Alignment.CenterHorizontally) {
            val shown = last ?: return@Column
            ProfileBadge(shown.profile, 72.dp, Modifier.appear(0.8f))
            Text(shown.profile.name, Modifier.padding(horizontal = 32.dp, vertical = 16.dp), style = Lk.sansStyle(19.sp, FontWeight.SemiBold, Lk.white), maxLines = 1, overflow = TextOverflow.Ellipsis)
            shown.text?.let { Text(it, style = Lk.sansStyle(14.sp, color = Lk.muted)) }
        }
    }
}

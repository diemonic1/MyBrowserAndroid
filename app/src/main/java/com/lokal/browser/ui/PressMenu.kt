package com.lokal.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.data.PageStore
import com.lokal.browser.downloads.DataUrl
import com.lokal.browser.downloads.Downloads
import com.lokal.browser.l10n.L
import com.lokal.browser.web.AppLinks
import com.lokal.browser.web.Browser
import com.lokal.browser.web.FileChooser.Source
import com.lokal.browser.web.Page
import com.lokal.browser.web.imageSearchUrl
import com.lokal.browser.web.isWebUrl

/** A long press on a link or a picture of a page. */
fun openPressMenu(target: Page.PressTarget) {
    val link = target.link
    val image = target.image
    val page = Browser.current ?: return
    val from = page.url
    val store = page.store
    val actions = buildList {
        if (isWebUrl(link)) {
            add(MenuAction(Lucide.SquarePlus, L.t("press_menu.open_in_new_tab")) { openFromPage(link!!) })
            // From a page of incognito the line above does the same.
            if (!page.incognito) add(MenuAction(Lucide.VenetianMask, L.t("press_menu.open_in_incognito")) { openFromPage(link!!, incognito = true) })
            add(MenuAction(Lucide.Copy, L.t("press_menu.copy_link")) { copy(link!!) })
            add(MenuAction(Lucide.Share2, L.t("press_menu.share_link")) { share(link!!) })
            add(MenuAction(Lucide.Download, L.t("press_menu.download_link")) { download(link!!, from, store) })
        } else if (link != null) add(MenuAction(Lucide.Copy, L.t("press_menu.copy")) { copy(Uri.decode(link.substringAfter(':'))) })
        if (image != null) {
            val line = isNotEmpty()
            if (isWebUrl(image)) {
                add(MenuAction(Lucide.Image, L.t("press_menu.open_image"), divider = line) { openFromPage(image) })
                add(MenuAction(Lucide.Search, L.t("press_menu.find_image")) { openFromPage(imageSearchUrl(AppData.settings.imageSearchEngine, image)) })
                add(MenuAction(Lucide.ImageDown, L.t("press_menu.download_image")) { download(image, from, store) })
                add(MenuAction(Lucide.Copy, L.t("press_menu.copy_image_address")) { copy(image) })
                add(MenuAction(Lucide.Share2, L.t("press_menu.share_image")) { share(image) })
            } else if (image.startsWith("data:", true)) add(MenuAction(Lucide.ImageDown, L.t("press_menu.download_image"), divider = line) { download(image, from, store) })
        }
    }
    if (actions.isEmpty()) return
    val address = link ?: image!!
    val shown = if (address.startsWith("data:", true)) L.t("press_menu.image") else Uri.decode(address.removePrefix("https://").removePrefix("http://").removePrefix("mailto:").removePrefix("tel:")).take(300)
    Ui.menu = MenuSpec(target.text.ifEmpty { shown }, shown.takeIf { target.text.isNotEmpty() }, actions)
}

private fun download(url: String, from: String, store: PageStore) {
    val data = if (url.startsWith("data:", true)) DataUrl.parse(url) ?: return toast(L.t("press_menu.image_not_downloaded")) else null
    val source = if (data != null) Downloads.Source.Bytes(data.bytes) else Downloads.Source.Web
    Downloads.start(listOf(Downloads.Offer(url, from, null, data?.mime.orEmpty(), data?.bytes?.size?.toLong(), source, store)))
    toast(L.t("downloads.started"))
}

fun copy(text: String) {
    BrowserApp.instance.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
    // Newer Android says it itself.
    if (Build.VERSION.SDK_INT < 33) toast(L.t("common.copied"))
}

fun share(address: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
    AppLinks.open(BrowserApp.instance, Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Where to take a file for a site from. */
fun openFileSourceMenu(sources: List<Source>, done: (Source?) -> Unit) {
    Ui.menu = MenuSpec(L.t("file_source.title"), null, sources.map {
        when (it) {
            Source.Photo -> MenuAction(Lucide.Camera, L.t("file_source.take_photo")) { done(it) }
            Source.Video -> MenuAction(Lucide.Video, L.t("file_source.take_video")) { done(it) }
            Source.Gallery -> MenuAction(Lucide.Image, L.t("file_source.gallery")) { done(it) }
            Source.Files -> MenuAction(Lucide.Folder, L.t("file_source.file")) { done(it) }
        }
    }, onClosed = { done(null) })
}

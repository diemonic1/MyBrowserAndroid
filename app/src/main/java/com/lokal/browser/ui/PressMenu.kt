package com.lokal.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.AppData
import com.lokal.browser.downloads.DataUrl
import com.lokal.browser.downloads.Downloads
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
    val from = Browser.current?.url.orEmpty()
    val actions = buildList {
        if (isWebUrl(link)) {
            add(MenuAction(Lucide.SquarePlus, "Открыть в новой вкладке") { openFromPage(link!!) })
            add(MenuAction(Lucide.Copy, "Скопировать ссылку") { copy(link!!) })
            add(MenuAction(Lucide.Share2, "Поделиться ссылкой") { share(link!!) })
            add(MenuAction(Lucide.Download, "Скачать по ссылке") { download(link!!, from) })
        } else if (link != null) add(MenuAction(Lucide.Copy, "Скопировать") { copy(Uri.decode(link.substringAfter(':'))) })
        if (image != null) {
            val line = isNotEmpty()
            if (isWebUrl(image)) {
                add(MenuAction(Lucide.Image, "Открыть картинку", divider = line) { openFromPage(image) })
                add(MenuAction(Lucide.Search, "Найти картинку") { openFromPage(imageSearchUrl(AppData.settings.imageSearchEngine, image)) })
                add(MenuAction(Lucide.ImageDown, "Скачать картинку") { download(image, from) })
                add(MenuAction(Lucide.Copy, "Скопировать адрес картинки") { copy(image) })
                add(MenuAction(Lucide.Share2, "Поделиться картинкой") { share(image) })
            } else if (image.startsWith("data:", true)) add(MenuAction(Lucide.ImageDown, "Скачать картинку", divider = line) { download(image, from) })
        }
    }
    if (actions.isEmpty()) return
    val address = link ?: image!!
    val shown = if (address.startsWith("data:", true)) "Картинка" else Uri.decode(address.removePrefix("https://").removePrefix("http://").removePrefix("mailto:").removePrefix("tel:")).take(300)
    Ui.menu = MenuSpec(target.text.ifEmpty { shown }, shown.takeIf { target.text.isNotEmpty() }, actions)
}

private fun download(url: String, from: String) {
    val data = if (url.startsWith("data:", true)) DataUrl.parse(url) ?: return toast("Не получилось скачать картинку") else null
    val source = if (data != null) Downloads.Source.Bytes(data.bytes) else Downloads.Source.Web
    Downloads.start(listOf(Downloads.Offer(url, from, null, data?.mime.orEmpty(), data?.bytes?.size?.toLong(), source)))
    toast("Загрузка началась")
}

fun copy(text: String) {
    BrowserApp.instance.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
    // Newer Android says it itself.
    if (Build.VERSION.SDK_INT < 33) toast("Скопировано")
}

fun share(address: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address)
    AppLinks.open(BrowserApp.instance, Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Where to take a file for a site from. */
fun openFileSourceMenu(sources: List<Source>, done: (Source?) -> Unit) {
    Ui.menu = MenuSpec("Файл для сайта", null, sources.map {
        when (it) {
            Source.Photo -> MenuAction(Lucide.Camera, "Сделать фото") { done(it) }
            Source.Video -> MenuAction(Lucide.Video, "Снять видео") { done(it) }
            Source.Gallery -> MenuAction(Lucide.Image, "Выбрать из галереи") { done(it) }
            Source.Files -> MenuAction(Lucide.Folder, "Выбрать файл") { done(it) }
        }
    }, onClosed = { done(null) })
}

package com.lokal.browser.web

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient.FileChooserParams
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.core.content.FileProvider
import com.lokal.browser.BrowserApp
import com.lokal.browser.data.SiteAccess
import com.lokal.browser.profiles.Incognito
import java.io.File

/** What a page's file field takes. Pure, tested in SiteRulesTest. */
data class Accept(val mimes: List<String>) {
    private val any = mimes.isEmpty() || "*/*" in mimes
    val images = any || mimes.any { it.startsWith("image/") }
    val videos = any || mimes.any { it.startsWith("video/") }
    val only: String? = if (any) null else mimes.map { it.substringBefore('/') }.distinct().singleOrNull()

    companion object {
        /** [types] — as in the `accept` attribute: `image/png`, `image/…`, `.jpg`, also several in one string. */
        fun of(types: Array<String>, mimeOf: (extension: String) -> String?): Accept {
            val all = types.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val known = all.mapNotNull { if (it.startsWith(".")) mimeOf(it.drop(1)) else it.takeIf { m -> '/' in m } }
            // An extension Android doesn't know: better to show all files than to hide the right one.
            return Accept(if (known.size < all.size) listOf("*/*") else known.distinct())
        }
    }
}

/** `<input type=file>`: the user picks where from, then the system's own window. */
object FileChooser {
    enum class Source { Photo, Video, Gallery, Files }

    /** Shows the choice; null — closed. */
    var onChoose: (List<Source>, (Source?) -> Unit) -> Unit = { _, done -> done(null) }

    fun open(params: FileChooserParams, incognito: Boolean, done: (Array<Uri>?) -> Unit) {
        val accept = Accept.of(params.acceptTypes ?: emptyArray()) { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
        val many = params.mode == FileChooserParams.MODE_OPEN_MULTIPLE
        val answer = { files: List<Uri> -> done(files.filter(::isForeign).toTypedArray().takeIf { it.isNotEmpty() }) }
        fun go(source: Source?) = when (source) {
            null -> done(null)
            Source.Photo -> capture(false, incognito) { done(it?.let { uri -> arrayOf(uri) }) }
            Source.Video -> capture(true, incognito) { done(it?.let { uri -> arrayOf(uri) }) }
            Source.Gallery -> pickMedia(accept, many, answer)
            Source.Files -> pickFiles(accept, many, answer)
        }
        val sources = buildList {
            if (accept.images) add(Source.Photo)
            if (accept.videos && accept.only != null) add(Source.Video)
            if (accept.images || accept.videos) add(Source.Gallery)
            add(Source.Files)
        }
        when {
            params.isCaptureEnabled && accept.only == "image" -> go(Source.Photo)
            params.isCaptureEnabled && accept.only == "video" -> go(Source.Video)
            sources.size == 1 -> go(sources.single())
            else -> onChoose(sources, ::go)
        }
    }

    /** A photo for the app itself; [forget] it afterwards. */
    fun photo(incognito: Boolean, done: (Uri?) -> Unit) = capture(false, incognito, done)

    /** A picture from the gallery for the app itself. */
    fun picture(done: (Uri?) -> Unit) = pickMedia(Accept(listOf("image/*")), many = false) { done(it.firstOrNull(::isForeign)) }

    /** Our own photo is no longer needed; a picture of the user's is left alone. */
    fun forget(uri: Uri) {
        if (uri.scheme == "content" && !isForeign(uri)) BrowserApp.instance.contentResolver.delete(uri, null, null)
    }

    /** Another app may answer with a path to our own files: a page must not get them. */
    private fun isForeign(uri: Uri) = uri.scheme == "content" && uri.authority?.startsWith(BrowserApp.instance.packageName) != true

    private fun pickMedia(accept: Accept, many: Boolean, done: (List<Uri>) -> Unit) {
        val type = when (accept.only) {
            "image" -> PickVisualMedia.ImageOnly
            "video" -> PickVisualMedia.VideoOnly
            else -> PickVisualMedia.ImageAndVideo
        }
        val intent = PickVisualMedia().createIntent(BrowserApp.instance, PickVisualMediaRequest(type))
        if (many) intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 50).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        SystemAsk.open(intent) { done(files(it?.data)) }
    }

    private fun pickFiles(accept: Accept, many: Boolean, done: (List<Uri>) -> Unit) {
        // For pictures Android answers GET_CONTENT with the gallery, and that is another item of our menu.
        val media = accept.mimes.isNotEmpty() && accept.mimes.all { it.startsWith("image/") || it.startsWith("video/") }
        val intent = Intent(if (media) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(accept.mimes.singleOrNull() ?: "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many)
        if (accept.mimes.size > 1 && "*/*" !in accept.mimes) intent.putExtra(Intent.EXTRA_MIME_TYPES, accept.mimes.toTypedArray())
        SystemAsk.open(intent) { done(files(it?.data)) }
    }

    private fun files(data: Intent?): List<Uri> {
        val clip = data?.clipData
        return if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
    }

    /** [incognito] — the photo goes away with the session. */
    private fun capture(video: Boolean, incognito: Boolean, done: (Uri?) -> Unit) = SystemAsk.permission(Manifest.permission.CAMERA) { given ->
        if (!given) {
            SiteRequests.onBlockedByAndroid(SiteAccess.Camera)
            return@permission done(null)
        }
        val app = BrowserApp.instance
        val folder = File(app.cacheDir, if (incognito) Incognito.PHOTOS else "camera").apply { mkdirs() }
        // The page has long sent the previous ones.
        folder.listFiles()?.filter { it.isFile && System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
        val file = File(folder, "${if (video) "video" else "photo"}_${System.currentTimeMillis()}.${if (video) "mp4" else "jpg"}")
        val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
        val intent = Intent(if (video) MediaStore.ACTION_VIDEO_CAPTURE else MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        SystemAsk.open(intent) { done(uri.takeIf { file.length() > 0 }) }
    }
}

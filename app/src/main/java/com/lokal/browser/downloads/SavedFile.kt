package com.lokal.browser.downloads

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** A file in the phone's common "Downloads" folder; other apps don't see it until [finish]. */
class SavedFile private constructor(private val context: Context, val uri: Uri, private val out: FileOutputStream, private val target: File?) : FileSink {
    override fun reset() = guarded { out.channel.truncate(0); out.channel.position(0) }
    override fun write(bytes: ByteArray, count: Int) = guarded { out.write(bytes, 0, count) }

    /** The name it really got: a file with such a name could already be there. */
    fun finish(): String? {
        guarded { out.fd.sync(); out.close() }
        if (target != null) {
            MediaScannerConnection.scanFile(context, arrayOf(target.path), null, null)
            return target.name
        }
        guarded { context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
        return context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }

    fun discard() {
        runCatching { out.close() }
        delete(context, uri)
    }

    private inline fun guarded(action: () -> Unit) {
        try { action() } catch (e: Exception) { throw SinkError(e) }
    }

    companion object {
        fun create(context: Context, name: String, mime: String): SavedFile = try {
            if (Build.VERSION.SDK_INT >= 29) inStore(context, name, mime) else inFolder(context, name)
        } catch (e: Exception) {
            throw SinkError(e)
        }

        fun mimeOf(name: String): String? = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())

        fun delete(context: Context, uri: Uri) {
            runCatching { context.contentResolver.delete(uri, null, null) }
        }

        fun exists(context: Context, uri: Uri): Boolean = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.close() != null }.getOrDefault(false)

        @RequiresApi(29)
        private fun inStore(context: Context, name: String, mime: String): SavedFile {
            val resolver = context.contentResolver
            fun insert(name: String): Uri? = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                // By the extension: a type that doesn't match would add another one.
                put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name) ?: "application/octet-stream")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })
            // Android gives up after some thirty files with the same name.
            val uri = try { insert(name) } catch (_: IllegalStateException) { insert("${System.currentTimeMillis()}_$name") } ?: throw IOException("No place for the file")
            val file = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("The file doesn't open")
            return SavedFile(context, uri, ParcelFileDescriptor.AutoCloseOutputStream(file), null)
        }

        /** Android 8–9: an ordinary file. */
        private fun inFolder(context: Context, name: String): SavedFile {
            @Suppress("DEPRECATION")
            val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            val file = generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) name else name.take(dot) + " ($it)" + name.drop(dot)) }.first { it.createNewFile() }
            return SavedFile(context, FileProvider.getUriForFile(context, context.packageName + ".files", file), FileOutputStream(file), file)
        }
    }
}

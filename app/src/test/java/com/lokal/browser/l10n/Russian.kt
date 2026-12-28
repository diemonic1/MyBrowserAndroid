package com.lokal.browser.l10n

import org.junit.rules.ExternalResource
import java.io.File
import java.io.IOException

/** Texts of the app in a test: `@get:Rule val russian = Russian()`. The language is chosen, so a file of another one changes nothing. */
class Russian : ExternalResource() {
    override fun before() {
        L.start(FolderTexts(FOLDER), { emptyList() }) { throw AssertionError(it) }
        L.choose("ru")
    }

    companion object {
        val FOLDER = File("src/main/assets/locales")
    }
}

class FolderTexts(private val folder: File) : TextSource {
    override fun codes() = folder.list().orEmpty().filter { it.endsWith(".json") }.map { it.removeSuffix(".json") }
    override fun read(code: String) = File(folder, "$code.json").readText()
}

/** Language files made up by a test. An empty one can't be read. */
class MadeUpTexts(private val files: Map<String, String>) : TextSource {
    val read = ArrayList<String>()
    override fun codes() = files.keys.toList()
    override fun read(code: String): String { read += code; return files.getValue(code).ifEmpty { throw IOException("no file") } }
}

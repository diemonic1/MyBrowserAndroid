package com.lokal.browser.l10n

import android.content.res.AssetManager
import android.content.res.Resources

/** Language files inside the app: whatever lies in the folder is a language. */
class AssetTexts(private val assets: AssetManager) : TextSource {
    private val codes by lazy { assets.list(FOLDER).orEmpty().filter { it.endsWith(EXT) }.map { it.removeSuffix(EXT) } }

    override fun codes(): List<String> = codes
    override fun read(code: String): String = assets.open("$FOLDER/$code$EXT").use { it.readBytes() }.toString(Charsets.UTF_8)

    private companion object {
        const val FOLDER = "locales"
        const val EXT = ".json"
    }
}

/** Languages of the phone in the user's order. Not the app's own configuration: Android puts there first what it thinks the app knows. */
fun systemLanguages(): List<String> = Resources.getSystem().configuration.locales.let { all -> List(all.size()) { all[it].toLanguageTag() } }

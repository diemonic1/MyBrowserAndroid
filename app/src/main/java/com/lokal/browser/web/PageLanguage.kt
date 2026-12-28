package com.lokal.browser.web

import android.os.Build
import androidx.annotation.RequiresApi
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import com.lokal.browser.BrowserApp
import com.lokal.browser.l10n.L

/**
 * The language of a page (PC Core/Translation/PageLanguage.cs). Found out on the phone itself: nothing leaves it until the user asks to
 * translate, and a page in the language of the app ([L]) is not sent at all.
 */
object PageLanguage {
    sealed interface Answer {
        /** There is no text. */
        data object Nothing : Answer
        data object Own : Answer
        /** [lang] "" — not sure, let the translator find out. */
        data class Foreign(val lang: String) : Answer
    }

    /** «en-US» → «en», «iw» → «he», «nb» → «no». */
    fun short(tag: String?): String {
        val s = tag.orEmpty().trim().lowercase().takeWhile { it !in "-_, " }
        return when (s) { "iw" -> "he"; "nb", "nn" -> "no"; "in" -> "id"; else -> s }
    }

    /**
     * By pieces of the page's text (its longest lines): each votes with its length. The page's own `lang` is trusted only in doubt —
     * on many sites it is wrong. The PC only offers to translate and so keeps silent when a page is partly in the user's own language; here the user has
     * asked, so only a page almost entirely in it is refused. Pure, tested in TranslatorTest.
     */
    fun of(chunks: List<String>, declared: String?, own: String = L.base, detect: (String) -> String?): Answer {
        val letters = chunks.sumOf { c -> c.count(Char::isLetter) }
        if (letters == 0) return Answer.Nothing
        if (letters < 40) return Answer.Foreign("")
        val votes = HashMap<String, Int>()
        for (chunk in chunks) {
            val weight = chunk.count(Char::isLetter)
            if (weight < 15) continue
            val lang = detect(chunk) ?: continue
            votes[lang] = (votes[lang] ?: 0) + weight
        }
        if (votes.isNotEmpty() && (votes[own] ?: 0) >= votes.values.sum() * 0.8) return Answer.Own
        val site = short(declared).takeIf { it != own }.orEmpty()
        val best = votes.filterKeys { it != own }.maxByOrNull { it.value }?.key
        if (best == null) {
            val whole = detect(chunks.joinToString(". ")) ?: return Answer.Foreign(site)
            return if (whole == own) Answer.Own else Answer.Foreign(whole)
        }
        // The pieces and the whole text disagree — what the page itself confirms wins.
        return Answer.Foreign(if (best != site && detect(chunks.joinToString(". ")) == site) site else best)
    }

    /** Android's own detector; null — it doesn't know or there is none (before Android 10). Not on the main thread. */
    fun detect(text: String): String? {
        val letters = text.count(Char::isLetter)
        if (letters == 0) return null
        // These are easily taken for Russian, but have letters of their own.
        if (text.count { it in "ўЎ" } * 200 > letters) return "be"
        if (text.count { it in "іїєґІЇЄҐ" } * 50 > letters) return "uk"
        if (Build.VERSION.SDK_INT < 29) return null
        val classifier = BrowserApp.instance.getSystemService(TextClassificationManager::class.java)?.textClassifier ?: return null
        val found = classifier.detectLanguage(TextLanguage.Request.Builder(text.take(classifier.maxTextLength())).build())
        if (found.localeHypothesisCount == 0) return null
        val locale = found.getLocale(0)
        return short(locale.toLanguageTag()).takeIf { it.isNotEmpty() && it != "und" && found.getConfidenceScore(locale) >= 0.4f }
    }

    @RequiresApi(29)
    private fun TextClassifier.maxTextLength() = maxGenerateLinksTextLength.coerceIn(100, 5_000)
}

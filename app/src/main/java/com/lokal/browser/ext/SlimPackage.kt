package com.lokal.browser.ext

import com.lokal.browser.data.objects
import com.lokal.browser.data.strings
import com.lokal.browser.l10n.L
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * What of a package is worth keeping on the phone. AdBlock brings lists for every language there is, 350 MB in all, of which a few are ever used.
 * Only for packages from the store and only after the signature is checked. Pure, tested in ExtRulesTest.
 */
object SlimPackage {
    private const val LISTS = "data/rules/index.json"
    private const val WORTH = 5L shl 20

    /** Files that will never be needed: maps of sources, and lists of languages that are neither the phone's nor the app's nor Russian nor English. */
    fun extra(p: ExtPackage, languages: Set<String>): Set<String> {
        val maps = p.paths.filter { it.endsWith(".js.map") || it.endsWith(".css.map") }
        val index = try { JSONArray(p.text(LISTS) ?: return maps.toSet()) } catch (_: JSONException) { return maps.toSet() }
        val wanted = languages + setOf("ru", "en")
        val on = ExtManifest.parse(p::read).ruleListsOn
        val foreign = index.objects().filter { o -> o.optJSONArray("languages").strings().let { it.isNotEmpty() && it.none(wanted::contains) } }.map { it.optString("id") }.filter { it.isNotEmpty() && it !in on }.toSet()
        return (maps + p.paths.filter { it.startsWith("data/rules/") && it.substringAfterLast('/').substringBefore('.') in foreign }).toSet()
    }

    /** True — [to] has the smaller package; false — it isn't worth it. */
    fun make(from: File, to: File, languages: Set<String> = setOf(Locale.getDefault().language, L.base)): Boolean = ExtPackage(from).use { p ->
        val extra = extra(p, languages)
        if (extra.sumOf(p::packedSize) < WORTH) return false
        ZipOutputStream(to.outputStream().buffered(1 shl 16)).use { zip ->
            for (path in p.paths - extra) {
                zip.putNextEntry(ZipEntry(path))
                p.open(path)!!.use { it.copyTo(zip, 1 shl 16) }
                zip.closeEntry()
            }
        }
        true
    }
}

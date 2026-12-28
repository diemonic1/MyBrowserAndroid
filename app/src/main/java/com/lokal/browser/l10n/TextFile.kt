package com.lokal.browser.l10n

import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/** One language: `assets/locales/<code>.json` (docs/LOCALIZATION.md). [texts] — a string, or strings by the plural categories. */
class TextFile(val code: String, val name: String, val texts: Map<String, Any>) {
    companion object {
        /** Null — not a file of texts at all. What is wrong in it otherwise is told to [problem] and skipped. */
        fun parse(code: String, json: String, problem: (String) -> Unit): TextFile? {
            val o = try { JSONObject(json.removePrefix("\uFEFF")) } catch (e: JSONException) { problem("$code: ${e.message}"); return null }
            val texts = HashMap<String, Any>(o.length() * 2)
            for (key in o.keys()) {
                if (key.startsWith("@")) continue
                val value = o.get(key)
                val text = if (value is JSONObject) forms(value) else value as? String
                if (text == null) problem("$code: $key is not a text") else texts[key] = text
            }
            return TextFile(code, (o.opt("@language") as? String)?.ifBlank { null } ?: ownName(code), texts)
        }

        private fun forms(o: JSONObject): Map<String, String>? =
            o.keys().asSequence().toList().mapNotNull { k -> (o.get(k) as? String)?.takeIf { k in Plurals.CATEGORIES }?.let { k to it } }.toMap().ifEmpty { null }

        private fun ownName(code: String): String = Locale.forLanguageTag(code).let { it.getDisplayName(it) }.ifBlank { code }
    }
}

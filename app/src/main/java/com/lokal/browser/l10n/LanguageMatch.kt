package com.lokal.browser.l10n

/** Which of the language files suits. Codes are BCP 47. Pure. */
object LanguageMatch {
    /** «pt-BR» → «pt»; codes that have changed or mean the same are one. */
    fun base(code: String): String = when (val s = code.substringBefore('-').substringBefore('_').lowercase()) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        "tl" -> "fil"
        "nb", "nn" -> "no"
        else -> s
    }

    /** [preferred] — languages of the phone, the first is the most wanted. Null — there is a file for none of them. */
    fun pick(preferred: List<String>, available: Collection<String>): String? = preferred.firstNotNullOfOrNull { of(it.replace('_', '-'), available) }

    private fun of(wanted: String, available: Collection<String>): String? {
        fun file(code: String) = available.firstOrNull { it.equals(code, ignoreCase = true) }
        // The code itself, then without its last parts: zh-Hant-HK, zh-Hant. The bare language waits: for Chinese the script comes first.
        var code = wanted
        while ('-' in code) {
            file(code)?.let { return it }
            code = code.substringBeforeLast('-')
        }
        if (base(wanted) == "zh") file(chinese(wanted))?.let { return it }
        return file(code) ?: file(base(wanted)) ?: available.filter { base(it) == base(wanted) }.minOrNull()
    }

    /** By the script, and without it by the country. */
    fun chinese(code: String): String {
        val parts = code.lowercase().split('-')
        return if ("hans" !in parts && listOf("hant", "tw", "hk", "mo").any(parts::contains)) "zh-Hant" else "zh-Hans"
    }

    /** As Google and others call it. */
    fun web(code: String): String = if (base(code) == "zh") chrome(code) else base(code)

    /** As Chrome tells it to extensions: Chinese — by the country. */
    fun chrome(code: String): String = if (base(code) != "zh") code else if (chinese(code) == "zh-Hant") "zh-TW" else "zh-CN"

    /** Folders of an extension's `_locales` to read its texts from, the better over the former: English, its own language, then this one. */
    fun extensionFolders(default: String?, code: String): List<String> {
        val same = when (base(code)) {
            "pt" -> listOf("pt_PT", "pt_BR", "pt")
            "he" -> listOf("iw", "he")
            "no" -> listOf("nb", "no")
            else -> listOf(base(code))
        }
        val all = listOf("en", default.orEmpty()) + same + chrome(code).replace('-', '_')
        return all.filter { it.isNotEmpty() }.asReversed().distinct().asReversed()
    }

    /** With a country, for the voice input: the phone's own one, when it speaks the same language. */
    fun regional(code: String, system: List<String>): String {
        if (base(code) == "ru") return "ru-RU"
        return system.firstOrNull { base(it) == base(code) && (base(code) != "zh" || chinese(it) == chinese(code)) }
            ?: chrome(code)
    }
}

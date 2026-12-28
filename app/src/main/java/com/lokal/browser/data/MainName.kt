package com.lokal.browser.data

import com.lokal.browser.l10n.L

/**
 * The name of the main profile. Until the user changes it, every device shows the default one in its own language, while the word the
 * profile was created with stays in the file and goes to the cloud. If the user has typed just such a word, [ProfileInfo.typedName]
 * (the record `pname/default`) says so. A part of the protocol (SYNC.md, 5.1; `mainName` of sync-vectors.json; PC Core/MainName.cs).
 */
object MainName {
    /** Never changes, not even with new languages: another version would have another list. */
    val WORDS = listOf("Основной", "Main")

    fun isUntouched(name: String, typed: String?): Boolean = name in WORDS && name != typed

    /** What to create the main profile with; [byLanguage] — the default name in the language of the app. */
    fun first(byLanguage: String): String = if (byLanguage in WORDS) byLanguage else "Main"

    fun shown(p: ProfileInfo): String = if (p.isDefault && isUntouched(p.storedName, p.typedName)) L.t("profiles.default_name") else p.storedName

    /** The user has typed a name. The one already shown is not an edit: with another language it goes on changing. */
    fun rename(p: ProfileInfo, name: String): ProfileInfo =
        if (name == shown(p)) p else p.copy(storedName = name, typedName = if (p.isDefault && name in WORDS) name else p.typedName)
}
